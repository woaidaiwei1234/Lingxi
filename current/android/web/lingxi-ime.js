/* In-app keyboard backed by the shared offline Android Pinyin decoder. */
(function () {
  'use strict';

  var state = {
    open: false,
    target: null,
    mode: 'zh',       // 'zh' | 'en' | 'sym' | 'num'
    password: false,
    numericOnly: false,
    shift: 0,         // 0=lower, 1=once upper, 2=caps lock
    composing: '',
    display: '',
    context: '',
    available: true,
    candidates: [],
    page: 0,
    enterAction: 'done', // 'send' | 'next' | 'login' | 'connect' | 'done'
    enterLabel: '完成',
    savedScrollTop: null
  };

  var PAGE_SIZE = 7;
  var MAX_PINYIN = 32;
  var MAX_CACHED_QUERIES = 96;
  var pinyinCache = new Map();
  var lookupId = 0;
  var activeLookup = null;
  var lookupTimer = null;
  var commitAfterLookup = false;
  var repeatTimer = null;
  var repeatInterval = null;
  var rootEl = null;
  var composingEl = null;
  var candWrapEl = null;
  var prevBtnEl = null;
  var nextBtnEl = null;
  var rowsEl = null;

  var candidateButtons = [];
  var internalEdit = false;
  var candidateStripScrolled = false;

  function hideNativeSystemIme() {
    try {
      if (window.LingxiAndroid && typeof LingxiAndroid.hideSystemIme === 'function') {
        LingxiAndroid.hideSystemIme();
      }
    } catch (e) {}
  }

  function isTextInput(el) {
    if (!el || el.disabled || el.readOnly && !el.dataset.lxIme) return false;
    var tag = el.tagName;
    if (tag === 'TEXTAREA') return true;
    if (tag !== 'INPUT') return false;
    var t = (el.getAttribute('type') || 'text').toLowerCase();
    return ['text', 'password', 'search', 'url', 'email', 'tel', 'number'].indexOf(t) >= 0;
  }

  function insertText(text) {
    var el = state.target;
    if (!el || !text) return;
    var val = el.value || '';
    var start = typeof el.selectionStart === 'number' ? el.selectionStart : val.length;
    var end = typeof el.selectionEnd === 'number' ? el.selectionEnd : val.length;
    var maxLen = el.maxLength > 0 ? el.maxLength : 100000;
    var nextVal = val.slice(0, start) + text + val.slice(end);
    if (nextVal.length > maxLen) {
      var allow = Math.max(0, maxLen - (val.length - (end - start)));
      text = text.slice(0, allow);
      nextVal = val.slice(0, start) + text + val.slice(end);
    }
    el.value = nextVal;
    var caret = start + text.length;
    try { el.setSelectionRange(caret, caret); } catch (e) {}
    internalEdit = true;
    try { el.dispatchEvent(new Event('input', { bubbles: true })); }
    finally { internalEdit = false; }
  }

  function backspaceOnce() {
    if (state.composing.length > 0) {
      state.composing = state.composing.slice(0, -1);
      state.page = 0;
      updateCandidates();
      return;
    }
    var el = state.target;
    if (!el) return;
    var val = el.value || '';
    var start = typeof el.selectionStart === 'number' ? el.selectionStart : val.length;
    var end = typeof el.selectionEnd === 'number' ? el.selectionEnd : val.length;
    if (start === end) {
      if (start === 0) return;
      // Handle surrogate pairs cleanly
      var delStart = start - 1;
      if (delStart > 0) {
        var code = val.charCodeAt(delStart);
        var prev = val.charCodeAt(delStart - 1);
        if (code >= 0xDC00 && code <= 0xDFFF && prev >= 0xD800 && prev <= 0xDBFF) delStart--;
      }
      el.value = val.slice(0, delStart) + val.slice(end);
      try { el.setSelectionRange(delStart, delStart); } catch (e) {}
    } else {
      el.value = val.slice(0, start) + val.slice(end);
      try { el.setSelectionRange(start, start); } catch (e) {}
    }
    el.dispatchEvent(new Event('input', { bubbles: true }));
  }

  function stopBackspaceRepeat() {
    if (repeatTimer) { clearTimeout(repeatTimer); repeatTimer = null; }
    if (repeatInterval) { clearInterval(repeatInterval); repeatInterval = null; }
  }

  function commitComposingRaw() {
    if (!state.composing) return;
    insertText(state.composing);
    state.composing = '';
    state.context = '';
    state.candidates = [];
    state.page = 0;
    updateCandidates();
  }

  function pickCandidate(cand) {
    if (!cand || !state.target || state.password || state.mode !== 'zh') return;
    insertText(cand.text);
    if (!state.target) return;
    var el = state.target;
    var caret = typeof el.selectionStart === 'number' ? el.selectionStart : el.value.length;
    var han = el.value.slice(Math.max(0, caret - 7), caret).match(/[\u3400-\u9fff]+$/);
    state.context = han ? han[0] : '';
    state.composing = state.composing.slice(cand.consumed);
    updateCandidates();
  }

  function commitFirstCandidate() {
    if (activeLookup) { commitAfterLookup = true; return; }
    if (state.candidates.length) pickCandidate(state.candidates[0]);
    else commitComposingRaw();
  }

  function detectEnterAction(el) {
    var explicit = el.dataset.lxEnter;
    if (explicit) {
      var labels = { send: '发送', next: '下一项', login: '登录', connect: '连接', save: '保存', done: '完成' };
      return { action: explicit, label: labels[explicit] || '完成' };
    }
    if (el.id === 'message') return { action: 'send', label: '发送' };
    var form = el.form;
    if (form) {
      var fields = Array.prototype.filter.call(form.querySelectorAll('input,textarea'), function (f) {
        return isTextInput(f) && !f.hidden && f.offsetParent !== null;
      });
      var idx = fields.indexOf(el);
      if (idx >= 0 && idx < fields.length - 1) return { action: 'next', label: '下一项' };
      if (form.id === 'lx-login-form') return { action: 'login', label: '登录' };
      if (form.id === 'lx-wifi-pass-form') return { action: 'connect', label: '连接' };
      return { action: 'done', label: '确认' };
    }
    return { action: 'done', label: '完成' };
  }

  function triggerEnter() {
    if (state.composing) {
      commitFirstCandidate();
      return;
    }
    var el = state.target;
    if (!el) { closeKeyboard(); return; }
    var act = state.enterAction;

    if (act === 'next' && el.form) {
      var fields = Array.prototype.filter.call(el.form.querySelectorAll('input,textarea'), function (f) {
        return isTextInput(f) && !f.hidden && f.offsetParent !== null;
      });
      var idx = fields.indexOf(el);
      if (idx >= 0 && idx < fields.length - 1) {
        fields[idx + 1].focus();
        openFor(fields[idx + 1]);
        return;
      }
    }

    if (act === 'send' || act === 'login' || act === 'connect' || act === 'save') {
      if (el.form) {
        if (typeof el.form.requestSubmit === 'function') el.form.requestSubmit();
        else el.form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
      } else {
        el.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
      }
      if (act !== 'send') closeKeyboard();
      return;
    }

    el.dispatchEvent(new Event('change', { bubbles: true }));
    closeKeyboard();
  }

  function buildDom() {
    if (rootEl) return;
    rootEl = document.createElement('section');
    rootEl.id = 'lx-ime';
    rootEl.className = 'lx-ime';
    rootEl.setAttribute('aria-label', '灵犀自研输入法');
    rootEl.hidden = true;

    rootEl.innerHTML =
      '<div class="lx-ime-bar">' +
        '<span class="lx-ime-composing" id="lx-ime-composing"></span>' +
        '<div class="lx-ime-cands" id="lx-ime-cands"></div>' +
        '<div class="lx-ime-bar-actions">' +
          '<button type="button" class="lx-ime-mini" id="lx-ime-prev" aria-label="上一页候选">‹</button>' +
          '<button type="button" class="lx-ime-mini" id="lx-ime-next" aria-label="下一页候选">›</button>' +
          '<button type="button" class="lx-ime-mini lx-ime-hide" id="lx-ime-hide" aria-label="收起键盘">⌄</button>' +
        '</div>' +
      '</div>' +
      '<div class="lx-ime-rows" id="lx-ime-rows"></div>';

    document.body.appendChild(rootEl);

    composingEl = document.getElementById('lx-ime-composing');
    candWrapEl = document.getElementById('lx-ime-cands');
    candWrapEl.addEventListener('scroll', function () {
      candidateStripScrolled = candWrapEl.scrollLeft !== 0;
    }, { passive: true });
    prevBtnEl = document.getElementById('lx-ime-prev');
    nextBtnEl = document.getElementById('lx-ime-next');
    rowsEl = document.getElementById('lx-ime-rows');
    for (var i = 0; i < PAGE_SIZE; i++) {
      var button = document.createElement('button');
      button.type = 'button';
      button.className = 'lx-ime-cand';
      button.hidden = true;
      button.dataset.index = String(i);
      candidateButtons.push(button);
      candWrapEl.appendChild(button);
    }
    candWrapEl.addEventListener('click', function (e) {
      var button = e.target.closest('.lx-ime-cand');
      if (!button) return;
      e.preventDefault();
      pickCandidate(state.candidates[state.page * PAGE_SIZE + Number(button.dataset.index)]);
    });

    // Keep focus on the active input without blocking fast pointerdown taps
    rootEl.addEventListener('mousedown', function (e) { if (e.cancelable) e.preventDefault(); });

    prevBtnEl.addEventListener('pointerdown', function (e) {
      e.preventDefault();
      if (state.page > 0) { state.page--; candWrapEl.scrollLeft = 0; renderCandidateStrip(); }
    });
    nextBtnEl.addEventListener('pointerdown', function (e) {
      e.preventDefault();
      var maxPage = Math.max(0, Math.ceil(state.candidates.length / PAGE_SIZE) - 1);
      if (state.page < maxPage) { state.page++; candWrapEl.scrollLeft = 0; renderCandidateStrip(); }
    });
    document.getElementById('lx-ime-hide').addEventListener('pointerdown', function (e) {
      e.preventDefault();
      closeKeyboard();
    });
  }

  function updateCandidates() {
    clearTimeout(lookupTimer);
    activeLookup = null;
    commitAfterLookup = false;
    state.candidates = [];
    state.display = '';
    state.page = 0;
    if (state.open && !state.password && state.mode === 'zh'
        && (state.composing || state.context)) {
      var pinyin = state.composing;
      var result = pinyinCache.get(pinyin);
      if (result) {
        applyCandidates(result);
      } else {
        var id = ++lookupId;
        var bridge = window.LingxiAndroid;
        if (bridge && typeof bridge.requestPinyin === 'function') {
          activeLookup = { id: id, pinyin: pinyin };
          lookupTimer = setTimeout(function () {
            receiveCandidates({ requestId: id, available: false, composing: pinyin, candidates: [] });
          }, 1500);
          try {
            bridge.requestPinyin(id, pinyin, pinyin ? '' : state.context);
          } catch (error) {
            receiveCandidates({ requestId: id, available: false, composing: pinyin, candidates: [] });
          }
        } else {
          state.available = false;
        }
      }
    }
    renderCandidateStrip();
    if (candidateStripScrolled && candWrapEl) {
      candWrapEl.scrollLeft = 0;
      candidateStripScrolled = false;
    }
  }

  function applyCandidates(result) {
    state.available = result.available;
    state.display = result.composing;
    state.candidates = result.candidates;
  }

  function receiveCandidates(result) {
    if (!activeLookup || result.requestId !== activeLookup.id || !state.open) return;
    clearTimeout(lookupTimer);
    var pinyin = activeLookup.pinyin;
    var commit = commitAfterLookup;
    activeLookup = null;
    commitAfterLookup = false;
    if (pinyin && result.available) {
      if (pinyinCache.size >= MAX_CACHED_QUERIES) pinyinCache.delete(pinyinCache.keys().next().value);
      pinyinCache.set(pinyin, result);
    }
    applyCandidates(result);
    if (commit) commitFirstCandidate();
    else renderCandidateStrip();
  }

  window.addEventListener('lingxi-pinyin-result', function (event) {
    if (event.detail) receiveCandidates(event.detail);
  });

  function renderCandidateStrip() {
    if (!rootEl) return;
    var composing = state.composing;
    var start = state.page * PAGE_SIZE;
    for (var i = 0; i < candidateButtons.length; i++) {
      var button = candidateButtons[i];
      var candidate = state.candidates[start + i];
      var label = candidate ? candidate.text : '';
      if (button.textContent !== label) button.textContent = label;
      if (button.hidden === !!candidate) button.hidden = !candidate;
      if (i === 0) button.classList.toggle('is-primary', start === 0 && !!composing);
    }
    composingEl.classList.toggle('is-muted', !composing);
    var label = state.password ? '密码模式'
      : composing ? state.display || composing
      : state.candidates.length ? '联想'
      : state.mode === 'zh' ? (state.available ? '灵犀拼音' : '拼音暂不可用')
      : state.mode === 'en' ? 'English'
      : state.mode === 'num' ? '数字输入' : '数字符号';
    if (composingEl.textContent !== label) composingEl.textContent = label;
    var hasPages = state.candidates.length > PAGE_SIZE;
    prevBtnEl.hidden = !hasPages;
    nextBtnEl.hidden = !hasPages;
    prevBtnEl.disabled = state.page <= 0;
    nextBtnEl.disabled = (state.page + 1) * PAGE_SIZE >= state.candidates.length;
  }

  function renderRows() {
    if (!rowsEl) return;
    rowsEl.innerHTML = '';
    var layout;

    if (state.mode === 'num') {
      layout = [
        [{ k: '1' }, { k: '2' }, { k: '3' }, { k: 'BS', l: '⌫', alt: 1, w: 1.15 }],
        [{ k: '4' }, { k: '5' }, { k: '6' }, { k: '-', alt: 1, w: 1.15 }],
        [{ k: '7' }, { k: '8' }, { k: '9' }, { k: '.', alt: 1, w: 1.15 }],
        [
          state.numericOnly ? { k: 'CLEAR', l: '清空', alt: 1, w: 1.1 } : { k: 'BACK', l: state.password ? 'ABC' : '中/En', alt: 1, w: 1.1 },
          { k: '0' },
          { k: 'SPACE', l: '空格', w: 1 },
          { k: 'ENTER', l: state.enterLabel, primary: 1, w: 1.25 }
        ]
      ];
    } else if (state.mode === 'sym') {
      layout = [
        ['1', '2', '3', '4', '5', '6', '7', '8', '9', '0'].map(function (c) { return { k: c }; }),
        ['@', '#', '$', '%', '&', '*', '-', '+', '(', ')'].map(function (c) { return { k: c }; }),
        ['!', '?', '/', ':', ';', "'", '"', '_', '~'].map(function (c) { return { k: c }; }).concat([{ k: 'BS', l: '⌫', alt: 1, w: 1.3 }]),
        [
          { k: 'BACK', l: state.password ? 'ABC' : '返回', alt: 1, w: 1.4 },
          { k: state.password ? ',' : '，', alt: 1, w: 0.9 },
          { k: state.password ? '.' : '。', alt: 1, w: 0.9 },
          { k: 'SPACE', l: '空 格', w: 2.8 },
          { k: '.', alt: 1, w: 0.9 },
          { k: 'ENTER', l: state.enterLabel, primary: 1, w: 1.7 }
        ]
      ];
    } else {
      var up = state.mode === 'en' && state.shift > 0;
      var mk = function (arr) {
        return arr.map(function (c) {
          var ch = up ? c.toUpperCase() : c;
          return { k: ch, l: ch };
        });
      };
      var row1 = mk(['q', 'w', 'e', 'r', 't', 'y', 'u', 'i', 'o', 'p']);
      var row2 = mk(['a', 's', 'd', 'f', 'g', 'h', 'j', 'k', 'l']);
      var row3 = [{ k: 'SHIFT', l: state.shift === 2 ? '⇪' : '⇧', alt: 1, active: state.shift > 0, w: 1.45 }]
        .concat(mk(['z', 'x', 'c', 'v', 'b', 'n', 'm']))
        .concat([{ k: 'BS', l: '⌫', alt: 1, w: 1.45 }]);

      if (state.password) {
        var digits = ['1', '2', '3', '4', '5', '6', '7', '8', '9', '0'].map(function (c) { return { k: c, compact: 1 }; });
        var row4p = [
          { k: 'SYM', l: '#+=', alt: 1, w: 1.4 },
          { k: 'SPACE', l: 'Space', w: 3.4 },
          { k: '.', alt: 1, w: 0.9 },
          { k: '_', alt: 1, w: 0.9 },
          { k: '-', alt: 1, w: 0.9 },
          { k: 'ENTER', l: state.enterLabel, primary: 1, w: 1.8 }
        ];
        layout = [digits, row1, row2, row3, row4p];
      } else {
        var row4 = [
          { k: 'SYM', l: '123', alt: 1, w: 1.35 },
          { k: 'LANG', l: state.mode === 'zh' ? '中/En' : 'En/中', alt: 1, w: 1.45 },
          { k: state.mode === 'zh' ? '，' : ',', alt: 1, w: 0.9 },
          { k: 'SPACE', l: state.mode === 'zh' ? '空 格' : 'Space', w: 3.0 },
          { k: state.mode === 'zh' ? '。' : '.', alt: 1, w: 0.9 },
          { k: 'ENTER', l: state.enterLabel, primary: 1, w: 1.7 }
        ];
        layout = [row1, row2, row3, row4];
      }
    }

    rootEl.classList.toggle('is-password-rows', state.password && state.mode === 'en');

    for (var r = 0; r < layout.length; r++) {
      var rowDiv = document.createElement('div');
      rowDiv.className = 'lx-ime-row';
      var keys = layout[r];
      for (var i = 0; i < keys.length; i++) {
        (function (spec) {
          var btn = document.createElement('button');
          btn.type = 'button';
          btn.className = 'lx-ime-key' +
            (spec.alt ? ' is-alt' : '') +
            (spec.primary ? ' is-primary' : '') +
            (spec.active ? ' is-active' : '');
          btn.textContent = spec.l || spec.k;
          if (spec.w) btn.style.flexGrow = String(spec.w);

          if (spec.k === 'BS') {
            btn.addEventListener('pointerdown', function (e) {
              e.preventDefault();
              backspaceOnce();
              stopBackspaceRepeat();
              repeatTimer = setTimeout(function () {
                repeatInterval = setInterval(backspaceOnce, 65);
              }, 360);
            });
            btn.addEventListener('pointerup', stopBackspaceRepeat);
            btn.addEventListener('pointerleave', stopBackspaceRepeat);
            btn.addEventListener('pointercancel', stopBackspaceRepeat);
          } else {
            btn.addEventListener('pointerdown', function (e) {
              e.preventDefault();
              handleKey(spec.k);
            });
          }
          rowDiv.appendChild(btn);
        })(keys[i]);
      }
      rowsEl.appendChild(rowDiv);
    }
  }

  function handleKey(k) {
    if (!state.open) return;
    if (k === 'BS') {
      backspaceOnce();
      return;
    }
    if (k === 'SHIFT') {
      if (state.mode === 'zh') {
        commitComposingRaw();
        state.mode = 'en';
        state.shift = 1;
      } else {
        state.shift = (state.shift + 1) % 3;
      }
      state.context = '';
      renderRows();
      updateCandidates();
      return;
    }
    if (k === 'SYM') {
      commitComposingRaw();
      state.mode = 'sym';
      state.context = '';
      renderRows();
      updateCandidates();
      return;
    }
    if (k === 'BACK') {
      state.mode = state.password ? 'en' : 'zh';
      renderRows();
      updateCandidates();
      return;
    }
    if (k === 'LANG') {
      if (state.password) return;
      commitComposingRaw();
      state.mode = state.mode === 'zh' ? 'en' : 'zh';
      state.context = '';
      state.shift = 0;
      renderRows();
      updateCandidates();
      return;
    }
    if (k === 'CLEAR') {
      if (state.target) {
        state.target.value = '';
        state.target.dispatchEvent(new Event('input', { bubbles: true }));
      }
      return;
    }
    if (k === 'SPACE') {
      if (state.mode === 'zh' && !state.password && state.composing) {
        commitFirstCandidate();
      } else {
        state.context = '';
        insertText(' ');
        updateCandidates();
      }
      return;
    }
    if (k === 'ENTER') {
      triggerEnter();
      return;
    }

    // Character key
    if (state.mode === 'zh' && !state.password
        && (/^[a-z]$/.test(k) || (k === "'" && /[a-z]$/.test(state.composing)))) {
      if (state.composing.length < MAX_PINYIN) {
        state.composing += k;
        state.page = 0;
        updateCandidates();
      }
      return;
    }

    if (state.composing) commitComposingRaw();
    state.context = '';
    insertText(k);
    updateCandidates();
    if (state.mode === 'en' && state.shift === 1) {
      state.shift = 0;
      renderRows();
    }
  }

  function openFor(el) {
    if (!isTextInput(el) || (state.open && state.target === el)) return;
    buildDom();
    el.setAttribute('inputmode', 'none');
    hideNativeSystemIme();

    var wasOpen = state.open;
    var messagesEl = document.getElementById('messages');
    if (!wasOpen && messagesEl) {
      state.savedScrollTop = messagesEl.scrollTop;
    }

    state.target = el;
    state.composing = '';
    state.context = '';
    state.candidates = [];
    state.page = 0;
    state.shift = 0;

    var type = (el.getAttribute('type') || 'text').toLowerCase();
    var imeHint = (el.dataset.lxIme || '').toLowerCase();
    state.password = type === 'password' || imeHint === 'password';
    state.numericOnly = imeHint === 'numeric';

    if (state.numericOnly) {
      state.mode = 'num';
      state.password = false;
    } else if (state.password) {
      state.mode = 'en';
    } else if (imeHint === 'en' || type === 'email' || type === 'url') {
      state.mode = 'en';
    } else {
      state.mode = 'zh';
    }

    var enter = detectEnterAction(el);
    state.enterAction = enter.action;
    state.enterLabel = enter.label;

    state.open = true;
    rootEl.hidden = false;
    document.body.classList.add('lx-ime-open');
    renderRows();
    updateCandidates();

    window.dispatchEvent(new CustomEvent('lingxi-ime-change', { detail: { open: true, height: 188, password: state.password } }));
    requestAnimationFrame(function () {
      if (messagesEl && el.id === 'message') {
        messagesEl.scrollTop = messagesEl.scrollHeight;
      } else if (el.scrollIntoView) {
        try { el.scrollIntoView({ block: 'nearest' }); } catch (e) {}
      }
      window.dispatchEvent(new Event('resize'));
    });
  }

  function closeKeyboard() {
    stopBackspaceRepeat();
    clearTimeout(lookupTimer);
    activeLookup = null;
    commitAfterLookup = false;
    if (!state.open) return;
    state.open = false;
    state.composing = '';
    state.context = '';
    state.candidates = [];
    if (rootEl) rootEl.hidden = true;
    document.body.classList.remove('lx-ime-open');
    var target = state.target;
    state.target = null;
    if (target && document.activeElement === target && target.blur) {
      target.blur();
    }
    var messagesEl = document.getElementById('messages');
    if (messagesEl && state.savedScrollTop !== null) {
      var saved = state.savedScrollTop;
      state.savedScrollTop = null;
      requestAnimationFrame(function () {
        messagesEl.scrollTop = Math.min(saved, messagesEl.scrollHeight);
      });
    }
    window.dispatchEvent(new CustomEvent('lingxi-ime-change', { detail: { open: false, height: 0, password: false } }));
    requestAnimationFrame(function () { window.dispatchEvent(new Event('resize')); });
  }

  function disableSystemKeyboardOnInputs(root) {
    var nodes = (root || document).querySelectorAll('input, textarea');
    for (var i = 0; i < nodes.length; i++) {
      if (isTextInput(nodes[i])) nodes[i].setAttribute('inputmode', 'none');
    }
  }

  function init() {
    disableSystemKeyboardOnInputs(document);
    document.addEventListener('input', function (e) {
      if (internalEdit || !state.open || e.target !== state.target || !state.context) return;
      state.context = '';
      updateCandidates();
    }, true);
    document.addEventListener('keydown', function (e) {
      if (!state.open || e.target !== state.target || e.isComposing || e.ctrlKey || e.metaKey || e.altKey) return;
      if (state.mode !== 'zh' || state.password) return;
      var keys = { Backspace: 'BS', Enter: 'ENTER', ' ': 'SPACE' };
      var code = keys[e.key] || e.key;
      if (!keys[e.key] && !/^[a-z']$/.test(code)) return;
      e.preventDefault();
      e.stopPropagation();
      handleKey(code);
    }, true);

    if (window.MutationObserver) {
      new MutationObserver(function (mutations) {
        for (var i = 0; i < mutations.length; i++) {
          var added = mutations[i].addedNodes;
          for (var j = 0; j < added.length; j++) {
            var n = added[j];
            if (n.nodeType !== 1) continue;
            if (isTextInput(n)) n.setAttribute('inputmode', 'none');
            else if (n.querySelectorAll) disableSystemKeyboardOnInputs(n);
          }
        }
      }).observe(document.documentElement, { childList: true, subtree: true });
    }

    document.addEventListener('focusin', function (e) {
      if (isTextInput(e.target)) {
        openFor(e.target);
      }
    }, true);

    document.addEventListener('pointerdown', function (e) {
      var t = e.target;
      if (isTextInput(t)) {
        t.setAttribute('inputmode', 'none');
        if (t === state.target && !state.composing && state.context) {
          state.context = '';
          updateCandidates();
        }
        if (!state.open || state.target !== t) {
          setTimeout(function () {
            if (document.activeElement === t) openFor(t);
          }, 0);
        }
        return;
      }
      if (state.open && rootEl && !rootEl.contains(t)) {
        // Keep keyboard open when clicking chat send or password eye toggle
        if (t.closest && (t.closest('#send') || t.closest('.lx-eye-toggle') || t.closest('#chat-form'))) return;
        closeKeyboard();
      }
    }, true);

    window.addEventListener('lingxi-ui-page', closeKeyboard);
    window.addEventListener('lingxi-auth-changed', closeKeyboard);
    var bridge = window.LingxiAndroid;
    if (bridge && typeof bridge.warmPinyin === 'function') bridge.warmPinyin();
  }

  window.lingxiIme = {
    openFor: openFor,
    close: closeKeyboard,
    isOpen: function () { return state.open; }
  };

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init);
  else init();
})();
