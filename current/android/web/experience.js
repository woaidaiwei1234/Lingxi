(function () {
  'use strict';

  // Unified native error reporter: prefers dedicated 3-arg logErrorEvent(module,message,detail), falls back to legacy 0-arg logError()
  window.lingxiLogError = function (mod, msg, detail) {
    if (!window.LingxiAndroid) return;
    var m = String(mod || 'web').slice(0, 48);
    var s = String(msg || 'unknown error').slice(0, 240);
    var d = String(detail || '').slice(0, 400);
    if (typeof LingxiAndroid.logErrorEvent === 'function') {
      try {
        LingxiAndroid.logErrorEvent(m, s, d);
        return;
      } catch (eventErr) {
        if (typeof console !== 'undefined' && console.warn) console.warn('[lingxi] logErrorEvent failed', eventErr);
      }
    }
    if (typeof LingxiAndroid.logError !== 'function') return;
    try {
      LingxiAndroid.logError();
    } catch (fallbackErr) {
      if (typeof console !== 'undefined' && console.warn) console.warn('[lingxi] logError failed', fallbackErr);
    }
  };

  // Global JS error & unhandled rejection capture -> native privacy-safe error log directory
  window.addEventListener('error', function (e) {
    var msg = (e && e.message) || 'script error';
    var loc = e && e.filename ? (e.filename.split('/').pop() + ':' + (e.lineno || 0)) : '';
    var stackLine = e && e.error && e.error.stack ? String(e.error.stack).split('\n')[0] : '';
    window.lingxiLogError('web', msg, [loc, stackLine].filter(Boolean).join(' | '));
  });
  window.addEventListener('unhandledrejection', function (e) {
    var r = e && e.reason;
    var msg = r && r.message ? r.message : String(r || 'unhandled rejection');
    var stackLine = r && r.stack ? String(r.stack).split('\n')[0] : '';
    window.lingxiLogError('promise', msg, stackLine);
  });

  function init() {
    var $ = function (id) { return document.getElementById(id); };
    if (!window.lingxiUi || !$('lingxi-app') || document.body.classList.contains('lx-clean')) return;
    document.body.classList.add('lx-next', 'lx-clean');
    document.body.dataset.design = 'B';

    var paths = {
      phone: '<path d="M8 3H4a1 1 0 0 0-1 1c0 9.4 7.6 17 17 17a1 1 0 0 0 1-1v-4l-5-2-2 2a13 13 0 0 1-6-6l2-2Z"/>',
      person: '<circle cx="12" cy="8" r="4"/><path d="M4 22v-2a8 8 0 0 1 16 0v2"/>',
      sound: '<path d="m11 5-6 4H2v6h3l6 4Zm4 3a6 6 0 0 1 0 8m3-11a10 10 0 0 1 0 14"/>',
      mic: '<rect x="9" y="2" width="6" height="13" rx="3"/><path d="M5 10v2a7 7 0 0 0 14 0v-2M12 19v3m-4 0h8"/>',
      send: '<path d="m21 3-7 18-4-7-7-4Zm0 0L10 14"/>',
      add: '<path d="M12 5v14M5 12h14"/>',
      close: '<path d="m6 6 12 12M18 6 6 18"/>',
      more: '<circle cx="5" cy="12" r="1"/><circle cx="12" cy="12" r="1"/><circle cx="19" cy="12" r="1"/>',
      hand: '<path d="M4 8V6a2 2 0 0 1 2-2h2M16 4h2a2 2 0 0 1 2 2v2M20 16v2a2 2 0 0 1-2 2h-2M8 20H6a2 2 0 0 1-2-2v-2"/><circle cx="9.5" cy="10.5" r="0.9"/><circle cx="14.5" cy="10.5" r="0.9"/><path d="M9.5 14.5c1.2 1.2 3.8 1.2 5 0"/>',
      face: '<circle cx="12" cy="12" r="9"/><path d="M8 14c2 4 6 4 8 0M8 8h.01M16 8h.01"/>',
      plus: '<path d="M5 12h14M12 5v14"/>',
      minus: '<path d="M5 12h14"/>',
      stop: '<rect x="6" y="6" width="12" height="12" rx="2"/>',
      hangup: '<path d="M3 16v-4c5-6 13-6 18 0v4l-5-1v-4a12 12 0 0 0-8 0v4Z"/>',
      exit: '<path d="M9 4H4v16h5m5-13 5 5-5 5M8 12h13"/>',
      eye: '<path d="M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7-10-7-10-7Z"/><circle cx="12" cy="12" r="3"/>',
      lock: '<rect x="5" y="11" width="14" height="10" rx="2"/><path d="M8 11V7a4 4 0 0 1 8 0v4"/>',
      key: '<circle cx="8.5" cy="15.5" r="4"/><path d="m11.5 12.5 8-8M16 5l3 3M13.5 7.5l2.5 2.5"/>',
      palette: '<circle cx="12" cy="12" r="9"/><circle cx="9" cy="10" r="1"/><circle cx="15" cy="10" r="1"/><circle cx="12" cy="15.5" r="1"/>',
      wifi: '<path d="M5 12.55a11 11 0 0 1 14.08 0"/><path d="M8.53 16.11a6 6 0 0 1 6.95 0"/><circle cx="12" cy="19.5" r="1"/>',
      log: '<path d="M8 6h10M8 12h10M8 18h7M4 6h.01M4 12h.01M4 18h.01"/>',
      spark: '<path d="m12 3 2.3 6.2L20.5 11.5l-6.2 2.3L12 20l-2.3-6.2-6.2-2.3 6.2-2.3Z"/>',
      chevron: '<path d="m9 5 7 7-7 7"/>'
    };

    function svg(name) {
      return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="black" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">' + paths[name] + '</svg>';
    }

    function inlineSvg(name) {
      return '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + paths[name] + '</svg>';
    }

    // Shared safe dialog opener & themed in-app confirmation modal (replaces native confirm())
    var confirmDialog = document.createElement('dialog');
    confirmDialog.id = 'lx-confirm-dialog';
    confirmDialog.className = 'lx-confirm-dialog';
    confirmDialog.innerHTML =
      '<div class="dialog-top"><strong id="lx-confirm-title">确认操作</strong><button type="button" id="lx-confirm-close" class="text-button" aria-label="关闭">✕</button></div>' +
      '<p id="lx-confirm-msg"></p>' +
      '<div class="button-row lx-confirm-actions">' +
        '<button type="button" id="lx-confirm-cancel" class="outline">取消</button>' +
        '<button type="button" id="lx-confirm-ok" class="primary">确认</button>' +
      '</div>';
    document.body.appendChild(confirmDialog);

    var pendingConfirmResolve = null;
    function settleConfirm(value) {
      var resolve = pendingConfirmResolve;
      pendingConfirmResolve = null;
      if (confirmDialog.open) confirmDialog.close();
      if (typeof resolve === 'function') resolve(!!value);
    }
    $('lx-confirm-close').onclick = function () { settleConfirm(false); };
    $('lx-confirm-cancel').onclick = function () { settleConfirm(false); };
    $('lx-confirm-ok').onclick = function () { settleConfirm(true); };
    confirmDialog.addEventListener('cancel', function (e) { e.preventDefault(); settleConfirm(false); });
    confirmDialog.addEventListener('click', function (e) { if (e.target === confirmDialog) settleConfirm(false); });

    function safeOpenDialog(dlg) {
      if (!dlg || dlg.open) return false;
      try { dlg.showModal(); return true; } catch (e) { return false; }
    }

    window.lingxiDialog = {
      open: safeOpenDialog,
      confirm: function (opts) {
        opts = opts || {};
        if (pendingConfirmResolve) settleConfirm(false);
        $('lx-confirm-title').textContent = opts.title || '确认操作';
        $('lx-confirm-msg').textContent = opts.message || '';
        $('lx-confirm-cancel').textContent = opts.cancelText || '取消';
        var okBtn = $('lx-confirm-ok');
        okBtn.textContent = opts.confirmText || '确认';
        okBtn.classList.toggle('is-danger', !!opts.danger);
        return new Promise(function (resolve) {
          pendingConfirmResolve = resolve;
          if (!safeOpenDialog(confirmDialog)) {
            pendingConfirmResolve = null;
            resolve(false);
          }
        });
      }
    };

    function iconButton(button, name, label) {
      if (!button) return;
      button.classList.add('lx-icon-action');
      button.style.setProperty('--lx-icon', 'url("data:image/svg+xml,' + encodeURIComponent(svg(name)) + '")');
      button.setAttribute('aria-label', label);
      button.title = label;
    }

    [
      ['open-call', 'phone', '通话'],
      ['avatar-voice-preview', 'sound', '试听音色'],
      ['new-chat', 'add', '新对话'],
      ['mic', 'mic', '语音输入'],
      ['mic-cancel', 'close', '取消录音'],
      ['send', 'send', '发送'],
      ['stage-expressions', 'face', '表情'],
      ['stage-zoom-in', 'plus', '放大角色'],
      ['stage-zoom-out', 'minus', '缩小角色'],
      ['hand-toggle', 'hand', '面部跟随'],
      ['call-mute', 'mic', '静音'],
      ['call-interrupt', 'stop', '打断'],
      ['call-start', 'phone', '开始通话'],
      ['call-hangup', 'hangup', '结束通话']
    ].forEach(function (item) { iconButton($(item[0]), item[1], item[2]); });
    if ($('hand-toggle')) $('hand-toggle').textContent = '';

    var names = { cyannyan: '灵犀', hiyori: '日和', haru: '春', tororo: '米团', 'deepseek-chan': '大肥鱼', oliya: '奥莉娅' };
    var picker = $('avatar-model');
    function nameOptions() {
      if (picker) {
        Array.prototype.forEach.call(picker.options, function (option) {
          if (names[option.value]) option.textContent = names[option.value];
        });
      }
    }
    nameOptions();
    if (picker && window.MutationObserver) new MutationObserver(nameOptions).observe(picker, { childList: true });

    var nav = document.querySelector('.lx-nav');
    if (nav && !nav.querySelector('.lx-rail-brand')) {
      var mark = document.createElement('span');
      mark.className = 'lx-rail-brand';
      mark.textContent = '灵犀';
      nav.prepend(mark);
    }

    // Chat header actions: new chat + call button at top-right of chat area
    var chatTitleWrap = document.querySelector('.lx-chat-title');
    var chatActions = document.createElement('div');
    chatActions.className = 'lx-chat-actions';
    chatTitleWrap.appendChild(chatActions);
    if ($('new-chat')) chatActions.appendChild($('new-chat'));
    if ($('open-call')) chatActions.appendChild($('open-call'));

    function updateChatHeader() {
      var h2 = document.querySelector('.lx-chat-title h2');
      if (!h2) return;
      var roleName = (window.lingxiCharacter && window.lingxiCharacter.name) || '灵犀';
      h2.textContent = roleName;
    }
    updateChatHeader();
    window.addEventListener('lingxi-avatar-changed', updateChatHeader);

    // Compact role selector dialog
    var choose = document.createElement('button');
    choose.type = 'button';
    choose.className = 'lx-choose-role';
    iconButton(choose, 'person', '切换角色');

    var roles = document.createElement('dialog');
    roles.className = 'lx-role-sheet';
    roles.innerHTML = '<div class="dialog-top"><strong>切换角色与试听</strong><button type="button" class="text-button" aria-label="关闭角色选择">✕</button></div><div class="lx-role-grid"></div><div class="button-row" style="margin-top:12px"><button type="button" id="lx-role-voice-open" class="outline">音色与语速设置</button></div>';
    document.body.appendChild(roles);

    var close = roles.querySelector('.dialog-top button');
    var previewAudio = null;
    var previewBtnActive = null;
    function stopRolePreview() {
      if (previewAudio) {
        try { previewAudio.pause(); previewAudio.currentTime = 0; } catch (ignored) {}
        previewAudio = null;
      }
      if (previewBtnActive) {
        previewBtnActive.classList.remove('is-playing');
        previewBtnActive.setAttribute('aria-pressed', 'false');
        previewBtnActive = null;
      }
    }
    close.onclick = function () { roles.close(); };
    roles.addEventListener('close', stopRolePreview);
    roles.addEventListener('click', function (e) { if (e.target === roles) roles.close(); });
    roles.querySelector('#lx-role-voice-open').onclick = function () {
      roles.close();
      if ($('voice-settings')) $('voice-settings').click();
    };

    Object.keys(names).forEach(function (id) {
      var profile = (window.lingxiCharacters && window.lingxiCharacters[id]) || {};
      var displayName = profile.name || names[id];
      var subTitle = profile.title || '';
      var badge = displayName.slice(0, 1);
      var audioUrl = profile.previewAudio || profile.sampleAudio || '';
      var item = document.createElement('div');
      item.className = 'lx-role-item';

      var button = document.createElement('button');
      button.type = 'button';
      button.className = 'lx-role-pick';
      button.dataset.role = id;
      button.innerHTML = '<span class="lx-role-avatar" aria-hidden="true">' + badge + '</span><span class="lx-role-copy"><strong>' + displayName + '</strong>' + (subTitle ? '<small>' + subTitle + '</small>' : '') + '</span>';
      button.onclick = async function () {
        if (window.lingxiAvatar && window.lingxiAvatar.activeId === id) {
          roles.close();
          return;
        }
        stopRolePreview();
        var allBtns = roles.querySelectorAll('[data-role]');
        allBtns.forEach(function (b) { b.disabled = true; });
        button.classList.add('is-loading');
        try {
          await window.lingxiAvatar.switchModel(id);
          roles.close();
        } catch (error) {
          if (typeof window.toast === 'function') window.toast('角色未能载入，请重试。');
        } finally {
          button.classList.remove('is-loading');
          allBtns.forEach(function (b) { b.disabled = false; });
        }
      };
      item.appendChild(button);

      if (audioUrl) {
        var pBtn = document.createElement('button');
        pBtn.type = 'button';
        pBtn.className = 'lx-role-preview-btn';
        pBtn.dataset.rolePreview = id;
        pBtn.setAttribute('aria-label', '试听 ' + displayName + ' 声音');
        pBtn.setAttribute('aria-pressed', 'false');
        pBtn.title = '试听声音';
        pBtn.innerHTML = inlineSvg('sound');
        pBtn.onclick = function (ev) {
          ev.stopPropagation();
          var wasSame = previewBtnActive === pBtn;
          stopRolePreview();
          if (wasSame) return;
          try {
            if (window.lingxiSpeech && window.lingxiSpeech.stop) window.lingxiSpeech.stop();
            previewAudio = new Audio(audioUrl);
            previewBtnActive = pBtn;
            pBtn.classList.add('is-playing');
            pBtn.setAttribute('aria-pressed', 'true');
            previewAudio.onended = stopRolePreview;
            previewAudio.onerror = function () {
              stopRolePreview();
              if (typeof window.toast === 'function') window.toast('样音加载失败，请重试。');
            };
            var p = previewAudio.play();
            if (p && typeof p.catch === 'function') {
              p.catch(function () {
                stopRolePreview();
                if (typeof window.toast === 'function') window.toast('暂时无法播放样音。');
              });
            }
          } catch (err) {
            stopRolePreview();
            if (typeof window.toast === 'function') window.toast('暂时无法播放样音。');
          }
        };
        item.appendChild(pBtn);
      }

      roles.querySelector('.lx-role-grid').appendChild(item);
    });

    // Stage bottom-right fixed toolbar: hand-toggle + more (role, voice, expressions, zoom)
    var toolbar = document.querySelector('.stage-toolbar'), more, toolsMenu;
    var exprPanel = document.querySelector('.expression-buttons');
    function closeExpressions() {
      document.body.classList.remove('stage-expressions-open');
      if ($('stage-expressions')) $('stage-expressions').setAttribute('aria-expanded', 'false');
    }
    function closeTools() {
      if (!toolbar || !toolsMenu) return;
      toolbar.classList.remove('is-expanded');
      toolsMenu.hidden = true;
      more.setAttribute('aria-expanded', 'false');
    }

    choose.onclick = function () {
      closeTools();
      closeExpressions();
      roles.querySelectorAll('[data-role]').forEach(function (button) {
        button.setAttribute('aria-pressed', String(window.lingxiAvatar && window.lingxiAvatar.activeId === button.dataset.role));
      });
      safeOpenDialog(roles);
    };

    if (toolbar) {
      toolbar.classList.add('lx-next-tools');
      more = document.createElement('button');
      more.type = 'button';
      more.className = 'lx-tools-more';
      iconButton(more, 'more', '更多');
      more.setAttribute('aria-expanded', 'false');
      more.setAttribute('aria-controls', 'lx-tools-menu');
      toolbar.insertBefore(more, toolbar.firstChild);

      toolsMenu = document.createElement('div');
      toolsMenu.id = 'lx-tools-menu';
      toolsMenu.className = 'lx-tools-menu';
      toolsMenu.hidden = true;
      toolsMenu.setAttribute('role', 'group');
      toolsMenu.setAttribute('aria-label', '角色、声音与互动');
      toolbar.appendChild(toolsMenu);
      toolsMenu.appendChild(choose);

      var visionBtn = document.createElement('button');
      visionBtn.type = 'button';
      visionBtn.id = 'lx-vision-open';
      iconButton(visionBtn, 'eye', '识物（YOLOX）');
      visionBtn.addEventListener('click', function () {
        closeTools();
        closeExpressions();
        if (window.lingxiVision && window.lingxiVision.open) window.lingxiVision.open();
      });
      toolsMenu.appendChild(visionBtn);

      var voiceSettings = $('voice-settings');
      if (voiceSettings) {
        iconButton(voiceSettings, 'sound', '声音设置');
        voiceSettings.addEventListener('click', function () { closeTools(); closeExpressions(); });
        toolsMenu.appendChild(voiceSettings);
      }
      ['stage-expressions', 'stage-zoom-out', 'stage-zoom-in'].forEach(function (id) {
        if ($(id)) toolsMenu.appendChild($(id));
      });
      if ($('stage-expressions')) {
        $('stage-expressions').setAttribute('aria-expanded', 'false');
        $('stage-expressions').addEventListener('click', function () {
          closeTools();
          setTimeout(function () {
            $('stage-expressions').setAttribute('aria-expanded', String(document.body.classList.contains('stage-expressions-open')));
          }, 0);
        });
      }

      more.onclick = function () {
        if (toolsMenu.hidden) {
          closeExpressions();
          toolbar.classList.add('is-expanded');
          toolsMenu.hidden = false;
          more.setAttribute('aria-expanded', 'true');
        } else {
          closeTools();
        }
      };
      document.addEventListener('click', function (e) {
        if (!toolbar.contains(e.target)) closeTools();
        if (exprPanel && !exprPanel.contains(e.target) && !toolbar.contains(e.target)) closeExpressions();
      });
      document.addEventListener('keydown', function (e) { if (e.key === 'Escape') { closeTools(); closeExpressions(); } });
      window.addEventListener('lingxi-ui-page', function () { closeTools(); closeExpressions(); });
    }

    // Auto-clear stale idle mic stop notice after 3.5s so it does not clutter the chat footer
    var micStatusEl = $('mic-status');
    var micQuietTimer = 0;
    if (micStatusEl && window.MutationObserver) {
      var checkMicNoise = function () {
        clearTimeout(micQuietTimer);
        var txt = (micStatusEl.textContent || '').trim();
        var st = micStatusEl.dataset.state || '';
        if (!txt || st === 'recording' || st === 'working') return;
        if (/已停止|已取消/.test(txt)) {
          micQuietTimer = setTimeout(function () {
            if ((micStatusEl.dataset.state || '') !== 'recording' && /已停止|已取消/.test(micStatusEl.textContent || '')) {
              micStatusEl.textContent = '';
            }
          }, 3500);
        }
      };
      new MutationObserver(checkMicNoise).observe(micStatusEl, { childList: true, characterData: true, subtree: true, attributes: true });
      checkMicNoise();
    }

    // Composer placeholder & IME enter action
    function shortComposer() {
      var msg = $('message');
      if (msg) {
        msg.placeholder = '输入消息…';
        msg.setAttribute('aria-label', '对话输入');
        msg.setAttribute('enterkeyhint', 'send');
        msg.dataset.lxEnter = 'send';
      }
    }
    shortComposer();
    window.addEventListener('lingxi-avatar-changed', shortComposer);
    window.addEventListener('lingxi-visitor-entered', shortComposer);

    // Clean page headings
    ['settings', 'iot', 'notes'].forEach(function (name) {
      var page = $(name + '-page');
      if (!page) return;
      var heading = page.querySelector('.lx-page-heading h1');
      if (heading) heading.textContent = { settings: '设置', iot: '物联', notes: '小本' }[name];
      page.querySelectorAll('.lx-page-heading p, .lx-page-heading .lx-eyebrow').forEach(function (el) { el.remove(); });
    });

    // Rebuild Settings Page into 5 clear groups: Account, Role & Voice, Call, Network, Device & Diagnostics
    buildFiveGroupSettings(inlineSvg, safeOpenDialog);

    // Build Offline YOLOX-Nano Vision Dialog (Plan A + Plan C extensible hook)
    buildVisionDialog();

    // Kiosk exit dialog using Lingxi self-developed password keyboard (never system IME)
    var exitDialog = document.createElement('dialog');
    exitDialog.id = 'lx-exit-dialog';
    exitDialog.innerHTML =
      '<div class="dialog-top"><strong>退出到系统桌面</strong><button type="button" id="lx-exit-close" class="text-button">✕</button></div>' +
      '<p id="lx-exit-note"></p>' +
      '<form id="lx-exit-form" novalidate>' +
        '<input id="lx-exit-pwd" type="password" data-lx-ime="password" data-lx-enter="done" placeholder="输入管理员密码" autocomplete="off">' +
        '<div id="lx-admin-setup" hidden><label for="lx-admin-new">管理员密码（8～64位）</label>' +
        '<input id="lx-admin-new" type="password" data-lx-ime="password" data-lx-enter="next" maxlength="64" autocomplete="new-password">' +
        '<label for="lx-admin-confirm">再次输入管理员密码</label>' +
        '<input id="lx-admin-confirm" type="password" data-lx-ime="password" data-lx-enter="save" maxlength="64" autocomplete="new-password"></div>' +
        '<p id="lx-exit-err" class="lx-form-err" role="status"></p>' +
        '<div class="button-row"><button type="submit" class="primary">确认退出</button><button type="button" id="lx-exit-cancel" class="outline">留在灵犀</button></div>' +
      '</form>';
    document.body.appendChild(exitDialog);
    $('lx-exit-close').onclick = function () { exitDialog.close(); };
    $('lx-exit-cancel').onclick = function () { exitDialog.close(); };
    exitDialog.addEventListener('close', function () {
      $('lx-exit-pwd').value = '';
      $('lx-admin-new').value = '';
      $('lx-admin-confirm').value = '';
      $('lx-exit-err').textContent = '';
      if (window.lingxiIme) window.lingxiIme.close();
    });
    $('lx-exit-form').onsubmit = function (e) {
      e.preventDefault();
      var pwd = $('lx-exit-pwd').value || '';
      var setup = !$('lx-admin-setup').hidden;
      if (!pwd) { $('lx-exit-err').textContent = setup ? '请输入登录密码。' : '请输入管理员密码。'; return; }
      try {
        var res;
        if (setup) {
          var next = $('lx-admin-new').value;
          if (next.length < 8 || next !== $('lx-admin-confirm').value) {
            $('lx-exit-err').textContent = '请输入一致的 8～64 位管理员密码。';
            return;
          }
          res = JSON.parse(LingxiAndroid.setupKioskPassword(pwd, next));
        } else {
          res = JSON.parse(LingxiAndroid.verifyKioskExit(pwd));
        }
        if (res.ok) {
          exitDialog.close();
          if (setup && typeof window.toast === 'function') window.toast('管理员密码已设置。');
        } else {
          $('lx-exit-pwd').value = '';
          $('lx-exit-err').textContent = res.message || '校验失败。';
        }
      } catch (err) {
        $('lx-exit-err').textContent = '校验失败，请重试。';
      }
    };
    window.lingxiOpenExitDialog = function () {
      if (typeof LingxiAndroid.usbKiosk === 'function' && LingxiAndroid.usbKiosk()) { LingxiAndroid.exitKiosk(); return; }
      if (exitDialog.open) return;
      var setup = !LingxiAndroid.kioskHasPassword();
      $('lx-admin-setup').hidden = !setup;
      $('lx-exit-note').textContent = setup ? '请验证登录密码，并设置专用模式的管理员密码。' : '请输入管理员密码以退出灵犀专用界面。';
      exitDialog.querySelector('[type="submit"]').textContent = setup ? '设置管理员密码' : '确认退出';
      var inp = $('lx-exit-pwd');
      inp.placeholder = setup ? '当前登录密码' : '管理员密码';
      inp.dataset.lxEnter = setup ? 'next' : 'done';
      exitDialog.showModal();
      if (inp) { inp.focus(); if (window.lingxiIme) window.lingxiIme.openFor(inp); }
    };

    document.querySelectorAll('.lx-brand-note, .lx-stage-intro, .lx-companion-chips').forEach(function (el) { el.remove(); });
    window.addEventListener('lingxi-call', function (e) {
      var data = e.detail || {};
      if ($('call-mute')) $('call-mute').setAttribute('aria-label', data.muted ? '取消静音' : '静音');
    });
    if (window.__lingxiDesignPreview) document.body.dataset.preview = 'true';
    window.dispatchEvent(new Event('resize'));
  }

  function buildFiveGroupSettings(inlineSvg, safeOpenDialog) {
    var $ = function (id) { return document.getElementById(id); };
    var page = $('settings-page');
    if (!page) return;
    var grid = page.querySelector('.lx-settings-grid');
    if (!grid) return;

    // Create Change Password Dialog
    var pwdDialog = document.createElement('dialog');
    pwdDialog.id = 'lx-pwd-dialog';
    pwdDialog.innerHTML =
      '<div class="dialog-top"><strong>修改登录密码</strong><button type="button" id="lx-pwd-close" class="text-button" aria-label="关闭">✕</button></div>' +
      '<form id="lx-pwd-form" class="lx-pwd-form" novalidate>' +
        '<div class="lx-pwd-grid">' +
          '<div class="lx-pwd-field lx-pwd-full"><label for="lx-old-pwd">当前密码</label><input id="lx-old-pwd" type="password" data-lx-ime="password" data-lx-enter="next" placeholder="输入当前密码"></div>' +
          '<div class="lx-pwd-field"><label for="lx-new-pwd">新密码（6～64位）</label><input id="lx-new-pwd" type="password" data-lx-ime="password" data-lx-enter="next" placeholder="输入新密码"></div>' +
          '<div class="lx-pwd-field"><label for="lx-new-pwd2">确认新密码</label><input id="lx-new-pwd2" type="password" data-lx-ime="password" data-lx-enter="save" placeholder="再次输入新密码"></div>' +
        '</div>' +
        '<div class="lx-pwd-footer">' +
          '<p id="lx-pwd-err" class="lx-form-err" role="status"></p>' +
          '<button type="submit" class="primary">保存新密码</button>' +
        '</div>' +
      '</form>';
    document.body.appendChild(pwdDialog);
    $('lx-pwd-close').onclick = function () { pwdDialog.close(); };
    pwdDialog.addEventListener('close', function () {
      $('lx-old-pwd').value = '';
      $('lx-new-pwd').value = '';
      $('lx-new-pwd2').value = '';
      $('lx-pwd-err').textContent = '';
    });
    $('lx-pwd-form').onsubmit = function (e) {
      e.preventDefault();
      var o = $('lx-old-pwd').value || '', n1 = $('lx-new-pwd').value || '', n2 = $('lx-new-pwd2').value || '';
      if (n1.length < 6) { $('lx-pwd-err').textContent = '新密码至少 6 位。'; return; }
      if (n1 !== n2) { $('lx-pwd-err').textContent = '两次新密码不一致。'; return; }
      try {
        var res = JSON.parse(LingxiAndroid.changeAccountPassword(o, n1));
        if (res.ok) {
          pwdDialog.close();
          if (typeof window.toast === 'function') window.toast('登录密码已更新。');
        } else {
          $('lx-pwd-err').textContent = res.message || '修改失败。';
        }
      } catch (err) {
        $('lx-pwd-err').textContent = '当前环境不支持修改密码。';
      }
    };

    // Preserve existing bound rows/controls and organize into clear groups
    var voiceRow = $('lx-voice-settings');
    var aiRow = $('lx-ai-settings');
    var speechRow = $('lx-speech-settings');
    var callRow = page.querySelector('.lx-settings-card .lx-setting-row:last-of-type');
    if (callRow && !callRow.textContent.includes('通话连接')) callRow = null;
    var brightnessBox = page.querySelector('.lx-brightness');
    var deviceRow = $('lx-device-settings');
    var aboutRow = page.querySelector('a[href="/credits.html"]');
    var exitBtn = $('lx-exit');

    function ensureRowChevron(row) {
      if (!row || row.querySelector(':scope > svg')) return;
      row.insertAdjacentHTML('beforeend', inlineSvg('chevron'));
    }
    if (callRow) {
      var callIco = callRow.querySelector('.lx-row-icon');
      if (callIco) callIco.innerHTML = inlineSvg('phone');
      ensureRowChevron(callRow);
    }

    grid.innerHTML = '';

    function makeCard(title) {
      var s = document.createElement('section');
      s.className = 'lx-settings-card';
      s.innerHTML = '<h2>' + title + '</h2>';
      grid.appendChild(s);
      return s;
    }

    function makeRow(iconHtml, title, sub, id) {
      var b = document.createElement('button');
      b.type = 'button';
      b.className = 'lx-setting-row';
      if (id) b.id = id;
      b.innerHTML = '<span class="lx-row-icon">' + iconHtml + '</span><span><strong>' + title + '</strong><small>' + sub + '</small></span>' + inlineSvg('chevron');
      return b;
    }

    // Group 1: 账号
    var gAccount = makeCard('账号');
    var accInfo = makeRow(inlineSvg('lock'), '当前账号', '点击立即锁定并返回登录页', 'lx-set-account-lock');
    accInfo.onclick = function () { if (window.lingxiAuth) window.lingxiAuth.lockNow(); };
    var accPwd = makeRow(inlineSvg('key'), '修改登录密码', '更新本机登录密码（6～64位）', 'lx-set-account-pwd');
    accPwd.onclick = function () { safeOpenDialog(pwdDialog); };
    gAccount.append(accInfo, accPwd);

    // Group 2: 角色与声音
    var gRole = makeCard('角色与声音');
    var roleSwitchRow = makeRow(inlineSvg('spark'), '切换角色', '灵犀、日和、春、米团、大肥鱼、奥莉娅', 'lx-set-role');
    roleSwitchRow.onclick = function () { var c = document.querySelector('.lx-choose-role'); if (c) c.click(); };
    gRole.append(roleSwitchRow);
    if (voiceRow) gRole.append(voiceRow);
    if (speechRow) gRole.append(speechRow);

    if (window.lingxiAppearance) {
      var appearance = makeCard('外观');
      var appearanceRow = makeRow(inlineSvg('palette'), '界面配色与照片背景', '自定义主题色与人物区背景照片', 'lx-set-appearance');
      appearanceRow.onclick = window.lingxiAppearance.open;
      appearance.append(appearanceRow);
    }

    // Group 3: 通话连接 & AI
    var gCall = makeCard('通话与对话连接');
    if (callRow) gCall.append(callRow);
    if (aiRow) gCall.append(aiRow);

    // Group 4: 网络
    var gNet = makeCard('网络');
    var wifiRow = makeRow(inlineSvg('wifi'), 'Wi-Fi 设置', '通过 Android 系统面板连接', 'lx-set-wifi');
    wifiRow.onclick = function () {
      try { LingxiAndroid.openWifiSettings(); }
      catch (e) { window.lingxiLogError('settings', 'openWifiSettings failed', e && e.message || String(e)); if (typeof window.toast === 'function') window.toast('未能打开系统 Wi-Fi 设置。'); }
    };
    gNet.append(wifiRow);
    if (deviceRow) gNet.append(deviceRow);

    // Group 5: 设备与诊断
    var gDev = makeCard('设备与诊断');
    gDev.style.gridColumn = '1 / -1';
    if (brightnessBox) gDev.append(brightnessBox);
    var diag = document.createElement('div');
    diag.id = 'lx-diag-box';
    diag.className = 'lx-diag-box';
    diag.textContent = '正在读取版本与设备诊断信息…';
    gDev.append(diag);

    var logDialog = document.createElement('dialog');
    logDialog.id = 'lx-log-dialog';
    logDialog.innerHTML =
      '<div class="dialog-top"><strong>运行错误日志（不含密码与聊天正文）</strong><button type="button" id="lx-log-close" class="text-button" aria-label="关闭">✕</button></div>' +
      '<p id="lx-log-dir" class="lx-muted" style="word-break:break-all;margin:4px 0 8px"></p>' +
      '<pre id="lx-log-content" style="max-height:190px;overflow:auto;padding:8px 10px;border-radius:10px;background:var(--bg-elevated);border:1px solid var(--line);font-size:10px;line-height:1.5;color:var(--ink);white-space:pre-wrap;word-break:break-all;margin:0 0 10px"></pre>' +
      '<div class="button-row"><button type="button" id="lx-log-refresh" class="outline">↻ 刷新</button><button type="button" id="lx-log-clear" class="outline">清空日志</button></div>';
    document.body.appendChild(logDialog);
    $('lx-log-close').onclick = function () { logDialog.close(); };
    logDialog.addEventListener('click', function (e) { if (e.target === logDialog) logDialog.close(); });

    function loadDiagLogs() {
      try {
        var res = JSON.parse(LingxiAndroid.diagLogs(80));
        $('lx-log-dir').textContent = '日志目录：' + (res.dir || '不可用') + '（共 ' + (res.files || 0) + ' 个文件，显示最近 ' + (res.count || 0) + ' 条）';
        var lines = res.lines || [];
        $('lx-log-content').textContent = lines.length ? lines.join('\n') : '暂无运行报错记录。';
      } catch (e) {
        $('lx-log-content').textContent = '未能读取日志。';
      }
    }
    $('lx-log-refresh').onclick = loadDiagLogs;
    $('lx-log-clear').onclick = function () {
      try { LingxiAndroid.clearDiagLogs(); loadDiagLogs(); if (typeof window.toast === 'function') window.toast('运行日志已清空。'); }
      catch (e) { window.lingxiLogError('diag', 'clearDiagLogs failed', e && e.message || String(e)); if (typeof window.toast === 'function') window.toast('清空日志失败，请重试。'); }
    };

    var logRow = makeRow(inlineSvg('log'), '运行错误日志', '自动记录异常与失灵原因，便于排查', 'lx-set-logs');
    logRow.onclick = function () { loadDiagLogs(); safeOpenDialog(logDialog); };
    gDev.append(logRow);
    if (aboutRow) gDev.append(aboutRow);
    if (exitBtn) {
      exitBtn.textContent = typeof LingxiAndroid.usbKiosk === 'function' && LingxiAndroid.usbKiosk() ? '返回系统桌面' : '退出到系统桌面（需管理员密码）';
      exitBtn.onclick = function () { window.lingxiOpenExitDialog(); };
      gDev.append(exitBtn);
    }

    function updateSettingsMeta() {
      try {
        var st = window.lingxiAuth ? window.lingxiAuth.refresh() : {};
        var strong = accInfo.querySelector('strong');
        if (strong && st.username) strong.textContent = '账号：' + st.username + (st.displayName ? '（' + st.displayName + '）' : '');
      } catch (e) {}
      try {
        var cap = window.lingxiPhoneCapabilities ? window.lingxiPhoneCapabilities() : {};
        var ime = cap.ime || {};
        var wv = (navigator.userAgent.match(/Chrome\/([\d.]+)/) || [])[1] || 'unknown';
        diag.innerHTML =
          '应用版本：<strong>' + (cap.version || '--') + '</strong> · WebView ' + wv + ' · 视口 ' + window.innerWidth + '×' + window.innerHeight + '<br>' +
          '输入法：系统原生输入法 · ' + (ime.systemDefault ? '已设为系统默认' : ime.registered ? '已注册' : '待启用') + '<br>' +
          '专用模式（Kiosk）：' + (cap.kiosk !== false ? '已启用' : '已关闭');
      } catch (e) {}
    }

    window.addEventListener('lingxi-ui-page', function (e) {
      if (e.detail && e.detail.page === 'settings') updateSettingsMeta();
    });
    window.addEventListener('lingxi-auth-changed', updateSettingsMeta);
  }

  function buildVisionDialog() {
    var $ = function (id) { return document.getElementById(id); };
    var dlg = document.createElement('dialog');
    dlg.id = 'lx-vision-dialog';
    dlg.className = 'lx-vision-dialog';
    dlg.innerHTML =
      '<div class="dialog-top"><strong>实时动态识物 · YOLOX-S 640 离线</strong><button type="button" id="lx-vis-close" class="text-button" aria-label="关闭">✕</button></div>' +
      '<div class="lx-vis-layout">' +
        '<div class="lx-vis-preview-wrap">' +
          '<canvas id="lx-vis-canvas" width="320" height="220"></canvas>' +
          '<span id="lx-vis-placeholder" class="lx-vis-placeholder">正在启动相机实时画面…</span>' +
        '</div>' +
        '<div class="lx-vis-controls">' +
          '<div class="lx-vis-sources" role="group" aria-label="摄像头来源">' +
            '<button type="button" data-vsrc="back" aria-pressed="true">后置</button>' +
            '<button type="button" data-vsrc="front" aria-pressed="false">前置</button>' +
            '<button type="button" data-vsrc="external" aria-pressed="false">外接</button>' +
          '</div>' +
          '<div id="lx-vis-ext-wrap" hidden>' +
            '<input id="lx-vis-ext-url" type="url" data-lx-ime="en" data-lx-enter="done" placeholder="http://192.168.0.51/capture">' +
          '</div>' +
          '<div class="lx-vis-pack-row">' +
            '<select id="lx-vis-pack" aria-label="视觉模型包"></select>' +
            '<button type="button" id="lx-vis-pack-refresh" class="outline" title="重新扫描外置视觉模型包">刷新</button>' +
          '</div>' +
          '<div class="lx-vis-actions">' +
            '<button type="button" id="lx-vis-toggle" class="primary">暂停识别</button>' +
            '<button type="button" id="lx-vis-ask" class="outline" disabled>问灵犀</button>' +
          '</div>' +
          '<p id="lx-vis-status" class="lx-vis-status" role="status">离线 ONNX 识物 · 连续自动对焦</p>' +
          '<div id="lx-vis-tags" class="lx-vis-tags"></div>' +
          '<small id="lx-vis-pack-hint" class="lx-vis-c-hint">热插拔目录：files/vision-packs/&lt;包名&gt;/（放 model.onnx + pack.json 点刷新即切）</small>' +
        '</div>' +
      '</div>';
    document.body.appendChild(dlg);

    var currentSrc = 'back';
    var lastData = null;
    var isRunning = false;
    var frameTimes = [];

    function updateToggleUi() {
      var btn = $('lx-vis-toggle');
      if (!btn) return;
      btn.textContent = isRunning ? '暂停识别' : '开始动态识别';
    }

    function syncNativePreviewRect(show) {
      try {
        if (!window.LingxiAndroid || !LingxiAndroid.visionSetPreviewRect) return;
        if (!show || !dlg.open || currentSrc === 'external') {
          LingxiAndroid.visionSetPreviewRect(0, 0, 0, 0, false);
          return;
        }
        var wrap = dlg.querySelector('.lx-vis-preview-wrap');
        if (!wrap) return;
        var r = wrap.getBoundingClientRect();
        var dpr = window.devicePixelRatio || 1;
        LingxiAndroid.visionSetPreviewRect(
          Math.round(r.left * dpr),
          Math.round(r.top * dpr),
          Math.round(r.width * dpr),
          Math.round(r.height * dpr),
          true
        );
      } catch (e) {}
    }

    function stopLive() {
      isRunning = false;
      frameTimes = [];
      updateToggleUi();
      syncNativePreviewRect(false);
      try { if (window.LingxiAndroid && LingxiAndroid.visionStopLive) LingxiAndroid.visionStopLive(); } catch (e) {}
    }

    function startLive() {
      if (window.lingxiHandTracking && window.lingxiHandTracking.isRunning && window.lingxiHandTracking.isRunning()) {
        window.lingxiHandTracking.stop();
      }
      isRunning = true;
      frameTimes = [];
      updateToggleUi();
      var useNative = currentSrc !== 'external';
      syncNativePreviewRect(useNative);
      $('lx-vis-placeholder').hidden = useNative;
      $('lx-vis-status').textContent = '正在启动 ' + (currentSrc === 'back' ? '后置相机' : currentSrc === 'front' ? '前置相机' : '外接摄像头') + ' 动态识别…';
      var extUrl = ($('lx-vis-ext-url').value || '').trim();
      setTimeout(function () {
        if (!isRunning) return;
        if (useNative) syncNativePreviewRect(true);
        try {
          LingxiAndroid.visionStartLive(currentSrc, extUrl);
        } catch (e) {
          stopLive();
          $('lx-vis-status').textContent = '原生动态视觉接口不可用。';
        }
      }, 120);
    }

    function selectSource(src, autoRestart) {
      currentSrc = src;
      dlg.querySelectorAll('[data-vsrc]').forEach(function (b) {
        b.setAttribute('aria-pressed', String(b.dataset.vsrc === src));
      });
      $('lx-vis-ext-wrap').hidden = src !== 'external';
      try {
        if (window.LingxiAndroid && LingxiAndroid.visionSetConfig) {
          LingxiAndroid.visionSetConfig(src, $('lx-vis-ext-url').value || '');
        }
      } catch (e) {}
      if (autoRestart && isRunning) {
        if (src === 'external' && !($('lx-vis-ext-url').value || '').trim()) {
          stopLive();
          $('lx-vis-status').textContent = '请先输入外接摄像头快照地址，再点击「开始动态识别」。';
        } else {
          startLive();
        }
      }
    }

    dlg.querySelectorAll('[data-vsrc]').forEach(function (b) {
      b.onclick = function () { selectSource(b.dataset.vsrc, true); };
    });

    function refreshPacksUi(showToast) {
      var sel = $('lx-vis-pack');
      if (!sel) return;
      try {
        if (!window.LingxiAndroid || !LingxiAndroid.visionPacks) return;
        var res = JSON.parse(LingxiAndroid.visionPacks() || '{}');
        var packs = Array.isArray(res.packs) ? res.packs : [];
        sel.innerHTML = '';
        for (var i = 0; i < packs.length; i++) {
          var p = packs[i];
          var opt = document.createElement('option');
          opt.value = p.id;
          opt.textContent = p.name + ' (' + p.classes + '类)';
          if (p.id === res.activeId) opt.selected = true;
          sel.appendChild(opt);
        }
        var hint = $('lx-vis-pack-hint');
        if (hint && res.dir) {
          hint.textContent = '模型包目录(' + packs.length + '个可用)：' + res.dir;
        }
        if (showToast && typeof window.toast === 'function') {
          window.toast('已扫描模型包：共 ' + packs.length + ' 个可用。');
        }
      } catch (e) {
        if (showToast && typeof window.toast === 'function') window.toast('扫描模型包失败，请重试。');
      }
    }

    $('lx-vis-pack').onchange = function () {
      var id = $('lx-vis-pack').value;
      try {
        if (window.LingxiAndroid && LingxiAndroid.visionSelectPack) {
          var res = JSON.parse(LingxiAndroid.visionSelectPack(id) || '{}');
          var chosen = res.selected;
          if (chosen) {
            $('lx-vis-status').textContent = '已切换模型：' + chosen.name + '（' + chosen.format.toUpperCase() + ' · ' + chosen.classes + '类）';
            if (typeof window.toast === 'function') window.toast('已切换识物模型：' + chosen.name);
          }
          if (isRunning) {
            stopLive();
            setTimeout(startLive, 120);
          }
        }
      } catch (e) {
        $('lx-vis-status').textContent = '切换视觉模型失败，请重试。';
      }
    };

    $('lx-vis-pack-refresh').onclick = function () { refreshPacksUi(true); };

    $('lx-vis-toggle').onclick = function () {
      if (isRunning) {
        stopLive();
        $('lx-vis-status').textContent = lastData ? ('已暂停 · ' + lastData.summary) : '动态识别已暂停（相机已释放）';
      } else {
        startLive();
      }
    };

    $('lx-vis-close').onclick = function () { dlg.close(); };
    dlg.addEventListener('click', function (e) { if (e.target === dlg) dlg.close(); });
    dlg.addEventListener('close', function () {
      stopLive();
      if (window.lingxiIme) window.lingxiIme.close();
    });
    window.addEventListener('lingxi-ui-page', function () { if (dlg.open) dlg.close(); else stopLive(); });
    window.addEventListener('lingxi-auth-locked', function () { if (dlg.open) dlg.close(); else stopLive(); });

    function drawPreview(data) {
      var canvas = $('lx-vis-canvas');
      var ph = $('lx-vis-placeholder');
      var ctx = canvas.getContext('2d');
      if (!data || !data.snapshot) return;
      ph.hidden = true;
      var img = new Image();
      img.onload = function () {
        var cw = canvas.width, ch = canvas.height;
        ctx.fillStyle = '#101016';
        ctx.fillRect(0, 0, cw, ch);
        var scale = Math.min(cw / img.width, ch / img.height);
        var dw = img.width * scale, dh = img.height * scale;
        var ox = (cw - dw) / 2, oy = (ch - dh) / 2;
        ctx.drawImage(img, ox, oy, dw, dh);

        var items = data.items || [];
        ctx.lineWidth = 2;
        ctx.font = '11px sans-serif';
        for (var i = 0; i < items.length; i++) {
          var it = items[i];
          var b = it.box || [0, 0, 0, 0];
          var x = ox + b[0] * dw, y = oy + b[1] * dh;
          var w = (b[2] - b[0]) * dw, h = (b[3] - b[1]) * dh;
          ctx.strokeStyle = '#b99df2';
          ctx.strokeRect(x, y, w, h);
          var txt = (it.zh || it.label) + ' ' + Math.round((it.score || 0) * 100) + '%';
          var tw = ctx.measureText(txt).width + 8;
          ctx.fillStyle = 'rgba(20, 20, 26, 0.84)';
          ctx.fillRect(x, Math.max(0, y - 16), tw, 16);
          ctx.fillStyle = '#f5f0eb';
          ctx.fillText(txt, x + 4, Math.max(12, y - 4));
        }
      };
      img.src = data.snapshot;
    }

    function renderResult(data) {
      if (!data) return;
      if (!data.ok) {
        if (!data.live) stopLive();
        $('lx-vis-status').textContent = data.message || '识别异常，请重试。';
        return;
      }
      lastData = data;
      if (!data.nativePreview && data.snapshot) {
        drawPreview(data);
      }

      var fpsText = data.previewFps >= 1 ? (' · 预览 ' + Math.round(data.previewFps) + ' FPS') : '';
      var prov = data.provider ? (' · ' + data.provider) : '';
      var items = data.items || [];
      $('lx-vis-status').textContent = data.summary + fpsText + prov + ' · ' + (data.inferenceMs || 0) + ' ms';
      var tags = $('lx-vis-tags');
      tags.innerHTML = '';
      for (var i = 0; i < items.length; i++) {
        var chip = document.createElement('span');
        chip.className = 'lx-vis-chip';
        chip.textContent = items[i].zh + ' ' + Math.round(items[i].score * 100) + '%';
        tags.appendChild(chip);
      }
      $('lx-vis-ask').disabled = false;
    }

    $('lx-vis-ask').onclick = function () {
      if (!lastData) return;
      var msg = $('message');
      var prompt = lastData.items && lastData.items.length
        ? '我刚刚用实时镜头扫了一下，' + lastData.summary + '。陪我聊聊吧！'
        : '我刚刚用镜头看了一下周围，暂时没认出特定物品，我们聊点别的吧。';
      dlg.close();
      if (window.lingxiUi) window.lingxiUi.navigate('companion');
      if (msg) {
        msg.value = prompt;
        msg.dispatchEvent(new Event('input', { bubbles: true }));
        var form = $('chat-form');
        if (form && typeof form.requestSubmit === 'function') form.requestSubmit();
      }
    };

    window.addEventListener('lingxi-vision-result', function (e) {
      if (dlg.open) renderResult(e.detail || {});
    });

    window.lingxiVision = {
      open: function () {
        try {
          var cfg = JSON.parse(LingxiAndroid.visionConfig());
          if (cfg.externalUrl) $('lx-vis-ext-url').value = cfg.externalUrl;
          selectSource(cfg.source || 'back', false);
        } catch (e) {}
        refreshPacksUi(false);
        if (!dlg.open) dlg.showModal();
        if (currentSrc !== 'external' || ($('lx-vis-ext-url').value || '').trim()) {
          startLive();
        }
      },
      stop: stopLive,
      lastResult: function () { return lastData; }
    };
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init);
  else init();
})();
