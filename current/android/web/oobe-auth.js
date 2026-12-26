/* Lingxi OOBE (Win11-style step-by-step setup) & Boot-Cycle Daily Login.
 * Replaces legacy nickname-only entry; nickname is preserved strictly as display profile. */
(function () {
  'use strict';

  var screen = document.getElementById('welcome-screen');
  var app = document.getElementById('lingxi-app');
  if (!screen || !app) return;

  var auth = {
    hasAccount: false,
    oobeCompleted: false,
    loggedIn: false,
    upgradeFromLegacy: false,
    oobeStep: 'welcome',
    username: '',
    displayName: '',
    locale: 'zh-CN',
    region: '中国大陆',
    lockedSeconds: 0,
    failures: 0
  };
  var wifiState = {};
  var currentStep = 'welcome'; // 'welcome' | 'locale' | 'wifi' | 'account' | 'login'

  function bridge(name) {
    try {
      if (window.LingxiAndroid && typeof LingxiAndroid[name] === 'function') {
        return LingxiAndroid[name].apply(LingxiAndroid, Array.prototype.slice.call(arguments, 1));
      }
    } catch (e) {}
    return null;
  }

  function readAuth() {
    var raw = bridge('authState');
    if (raw) {
      try { auth = Object.assign(auth, JSON.parse(raw)); } catch (e) {}
    } else {
      // Desktop browser preview fallback (never used on Android)
      auth.hasAccount = !!localStorage.getItem('lx-preview-user');
      auth.oobeCompleted = auth.hasAccount;
      auth.loggedIn = sessionStorage.getItem('lx-preview-authed') === '1';
      auth.username = localStorage.getItem('lx-preview-user') || '';
      auth.displayName = localStorage.getItem('lx-preview-display') || auth.username;
    }
    return auth;
  }

  function legacyNickname() {
    try {
      return localStorage.getItem('lingxi-device-visitor-v1')
        || localStorage.getItem('lingxi-visitor-nickname-v1')
        || '';
    } catch (e) { return ''; }
  }

  function setAuthOverlayVisible(visible) {
    bridge('setWelcomeVisible', !!visible);
    if (visible) {
      document.body.classList.add('login-pending');
      screen.hidden = false;
      screen.inert = false;
      app.inert = true;
    } else {
      document.body.classList.remove('login-pending');
      screen.hidden = true;
      screen.inert = true;
      app.inert = false;
      window.dispatchEvent(new Event('resize'));
    }
  }

  function enterCompanionApp() {
    var display = auth.displayName || auth.username || legacyNickname() || '朋友';
    window.lingxiVisitor = { name: display, username: auth.username };
    var visitorEl = document.getElementById('visitor-name');
    if (visitorEl) visitorEl.textContent = display;
    setAuthOverlayVisible(false);
    if (window.lingxiIme) window.lingxiIme.close();
    window.dispatchEvent(new CustomEvent('lingxi-visitor-entered', { detail: { name: display, username: auth.username } }));
    window.dispatchEvent(new CustomEvent('lingxi-auth-changed', { detail: { loggedIn: true, auth: auth } }));
  }

  function esc(str) {
    return String(str || '').replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }

  var ICONS = {
    brand: '<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3l2.2 5.8L20 11l-5.8 2.2L12 19l-2.2-5.8L4 11l5.8-2.2z"/></svg>',
    globe: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="9"/><path d="M3.6 9h16.8M3.6 15h16.8"/><path d="M12 3a13.5 13.5 0 0 1 0 18 13.5 13.5 0 0 1 0-18z"/></svg>',
    wifi: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M5 12.55a11 11 0 0 1 14.08 0"/><path d="M8.53 16.11a6 6 0 0 1 6.95 0"/><circle cx="12" cy="19.5" r="1" fill="currentColor" stroke="none"/></svg>',
    shield: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3l7 3v5c0 4.5-3 8.2-7 9.8-4-1.6-7-5.3-7-9.8V6l7-3z"/><path d="M9.5 12.2l1.8 1.8 3.6-3.8"/></svg>',
    user: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="8.5" r="3.5"/><path d="M5.5 19.5a6.5 6.5 0 0 1 13 0"/></svg>',
    keyboard: '<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><rect x="2.5" y="5.5" width="19" height="13" rx="2.5"/><path d="M6.5 9.5h1M10 9.5h1M13.5 9.5h1M17 9.5h1M7 13h10"/></svg>',
    heroArt:
      '<svg class="lx-hero-svg" viewBox="0 0 320 156" fill="none" xmlns="http://www.w3.org/2000/svg" aria-hidden="true">' +
        '<defs>' +
          '<linearGradient id="lxBgGrad" x1="0" y1="0" x2="320" y2="156" gradientUnits="userSpaceOnUse">' +
            '<stop offset="0%" stop-color="#f2eafd"/><stop offset="55%" stop-color="#e4d6fb"/><stop offset="100%" stop-color="#d8e4fc"/>' +
          '</linearGradient>' +
          '<linearGradient id="lxOrbGrad" x1="112" y1="24" x2="208" y2="122" gradientUnits="userSpaceOnUse">' +
            '<stop offset="0%" stop-color="#8b66e8"/><stop offset="100%" stop-color="#5d44c2"/>' +
          '</linearGradient>' +
          '<linearGradient id="lxGlass" x1="116" y1="26" x2="180" y2="90" gradientUnits="userSpaceOnUse">' +
            '<stop offset="0%" stop-color="#ffffff" stop-opacity="0.55"/><stop offset="100%" stop-color="#ffffff" stop-opacity="0"/>' +
          '</linearGradient>' +
        '</defs>' +
        '<rect width="320" height="156" rx="18" fill="url(#lxBgGrad)"/>' +
        '<circle cx="160" cy="76" r="64" stroke="#8a68df" stroke-opacity="0.16" stroke-width="1.5" stroke-dasharray="4 5"/>' +
        '<circle cx="160" cy="76" r="48" stroke="#7c58d4" stroke-opacity="0.24" stroke-width="1.5"/>' +
        '<ellipse cx="160" cy="130" rx="54" ry="8" fill="#6b4ec4" fill-opacity="0.14"/>' +
        '<rect x="116" y="34" width="88" height="84" rx="28" fill="url(#lxOrbGrad)"/>' +
        '<rect x="122" y="39" width="76" height="36" rx="18" fill="url(#lxGlass)"/>' +
        '<circle cx="144" cy="76" r="5.5" fill="#ffffff"/>' +
        '<circle cx="176" cy="76" r="5.5" fill="#ffffff"/>' +
        '<circle cx="145.6" cy="74.3" r="1.8" fill="#cbb9fb"/>' +
        '<circle cx="177.6" cy="74.3" r="1.8" fill="#cbb9fb"/>' +
        '<path d="M150 91c3.2 3.8 16.8 3.8 20 0" stroke="#ffffff" stroke-width="2.8" stroke-linecap="round"/>' +
        '<path d="M90 66c-4 6-4 14 0 20M80 58c-7 11-7 25 0 36" stroke="#7c58d4" stroke-opacity="0.55" stroke-width="2.4" stroke-linecap="round"/>' +
        '<path d="M230 66c4 6 4 14 0 20M240 58c7 11 7 25 0 36" stroke="#7c58d4" stroke-opacity="0.55" stroke-width="2.4" stroke-linecap="round"/>' +
        '<path d="M56 36l2.4 6.2 6.2 2.4-6.2 2.4L56 53.2l-2.4-6.2-6.2-2.4 6.2-2.4z" fill="#7c58d4" fill-opacity="0.72"/>' +
        '<path d="M266 30l1.8 4.6 4.6 1.8-4.6 1.8-1.8 4.6-1.8-4.6-4.6-1.8 4.6-1.8z" fill="#6382e8" fill-opacity="0.72"/>' +
        '<circle cx="256" cy="116" r="4" fill="#9a7bf0" fill-opacity="0.55"/>' +
        '<circle cx="64" cy="114" r="3.5" fill="#7c58d4" fill-opacity="0.45"/>' +
      '</svg>'
  };

  function stepHeader(active) {
    var steps = [
      { id: 'welcome', n: 1, label: '欢迎' },
      { id: 'locale', n: 2, label: '语言' },
      { id: 'wifi', n: 3, label: '网络' },
      { id: 'account', n: 4, label: '账号' },
      { id: 'login', n: 5, label: '登录' }
    ];
    var activeIdx = steps.findIndex(function (s) { return s.id === active; });
    var pills = steps.map(function (s, idx) {
      var cls = idx < activeIdx ? 'is-done' : idx === activeIdx ? 'is-now' : '';
      var mark = idx < activeIdx ? '✓' : String(s.n);
      return '<span class="lx-step-item ' + cls + '"><i>' + mark + '</i>' + s.label + '</span>';
    }).join('<span class="lx-step-line"></span>');
    return '<div class="lx-oobe-top"><div class="lx-oobe-brand"><span class="lx-brand-dot">' + ICONS.brand + '</span><strong>灵犀</strong><small>首次配置</small></div><div class="lx-stepper">' + pills + '</div></div>';
  }

  function renderWelcome() {
    screen.innerHTML =
      '<div class="lx-oobe-shell">' +
        stepHeader('welcome') +
        '<div class="lx-oobe-body lx-oobe-split">' +
          '<div class="lx-oobe-hero">' +
            '<div class="lx-hero-visual">' +
              ICONS.heroArt +
              '<div class="lx-hero-tags"><span>语音陪伴</span><span>离线视觉</span><span>本机隐私</span></div>' +
            '</div>' +
            '<h1>你好，我是灵犀</h1>' +
            '<p>你的桌面级语音与陪伴终端。接下来只需几步，即可完成语言、网络与本机账号配置。</p>' +
          '</div>' +
          '<div class="lx-oobe-card">' +
            '<div class="lx-card-head-meta"><h2>配置清单</h2><span>预计 1 分钟</span></div>' +
            '<ul class="lx-oobe-list">' +
              '<li><span class="lx-list-ico">' + ICONS.globe + '</span><div class="lx-list-copy"><strong>语言与地区</strong><small>设置界面语言与本地习惯</small></div><em class="lx-list-step">01</em></li>' +
              '<li><span class="lx-list-ico">' + ICONS.wifi + '</span><div class="lx-list-copy"><strong>连接 Wi-Fi</strong><small>用于云端对话、在线音色与语音通话</small></div><em class="lx-list-step">02</em></li>' +
              '<li><span class="lx-list-ico">' + ICONS.shield + '</span><div class="lx-list-copy"><strong>本机账号与密码</strong><small>保护你的聊天记录、记忆与语音偏好</small></div><em class="lx-list-step">03</em></li>' +
            '</ul>' +
          '</div>' +
        '</div>' +
        '<div class="lx-oobe-foot">' +
          '<span class="lx-foot-note">' + ICONS.keyboard + '<span>全程使用灵犀离线输入法（支持简拼）</span></span>' +
          '<button type="button" class="lx-btn lx-btn-primary" id="oobe-next">开始配置 →</button>' +
        '</div>' +
      '</div>';

    document.getElementById('oobe-next').onclick = function () {
      goStep('locale');
    };
  }

  function renderLocale() {
    var locales = [
      { id: 'zh-CN', name: '简体中文', sub: '默认 · 含离线拼音词库' },
      { id: 'zh-TW', name: '繁體中文', sub: '中文界面' },
      { id: 'en-US', name: 'English', sub: 'English interface' }
    ];
    var regions = ['中国大陆', '中国香港', '中国台湾', '新加坡'];

    var locHtml = locales.map(function (l) {
      var sel = auth.locale === l.id ? ' is-selected' : '';
      return '<button type="button" class="lx-choice-row' + sel + '" data-locale="' + l.id + '"><strong>' + l.name + '</strong><small>' + l.sub + '</small></button>';
    }).join('');

    var regHtml = regions.map(function (r) {
      var sel = auth.region === r ? ' is-selected' : '';
      return '<button type="button" class="lx-chip' + sel + '" data-region="' + r + '">' + r + '</button>';
    }).join('');

    screen.innerHTML =
      '<div class="lx-oobe-shell">' +
        stepHeader('locale') +
        '<div class="lx-oobe-body lx-oobe-split">' +
          '<div class="lx-oobe-side">' +
            '<div class="lx-step-icon">' + ICONS.globe + '</div>' +
            '<h1>语言与地区</h1>' +
            '<p>选择最适合你的显示语言与所在地区，稍后也可在设置中调整。</p>' +
            '<div class="lx-region-box"><span class="lx-label">地区</span><div class="lx-chip-wrap">' + regHtml + '</div></div>' +
          '</div>' +
          '<div class="lx-oobe-card">' +
            '<span class="lx-label">显示语言</span>' +
            '<div class="lx-choice-list">' + locHtml + '</div>' +
          '</div>' +
        '</div>' +
        '<div class="lx-oobe-foot">' +
          '<button type="button" class="lx-btn lx-btn-ghost" id="oobe-prev">← 返回</button>' +
          '<button type="button" class="lx-btn lx-btn-primary" id="oobe-next">继续 →</button>' +
        '</div>' +
      '</div>';

    screen.querySelectorAll('[data-locale]').forEach(function (btn) {
      btn.onclick = function () {
        auth.locale = btn.dataset.locale;
        bridge('saveOobeProgress', 'locale', auth.locale, auth.region);
        renderLocale();
      };
    });
    screen.querySelectorAll('[data-region]').forEach(function (btn) {
      btn.onclick = function () {
        auth.region = btn.dataset.region;
        bridge('saveOobeProgress', 'locale', auth.locale, auth.region);
        renderLocale();
      };
    });
    document.getElementById('oobe-prev').onclick = function () { goStep('welcome'); };
    document.getElementById('oobe-next').onclick = function () { goStep('wifi'); };
  }

  function refreshWifi() {
    try { wifiState = JSON.parse(bridge('wifiStatus') || '{}'); } catch (e) { wifiState = {}; }
  }

  function networkLabel() {
    if (!wifiState.connected) return '尚未联网';
    if (wifiState.transport === 'wifi') return 'Wi-Fi · ' + (wifiState.ssid || '已连接');
    if (wifiState.transport === 'ethernet') return '有线网络 · 已连接';
    return '移动网络 · 已连接';
  }

  function openWifiSettings() {
    if (window.lingxiIme) window.lingxiIme.close();
    bridge('openWifiSettings');
  }

  function renderWifi() {
    var stBadge = '<span id="lx-network-status" class="lx-status-pill' + (wifiState.connected ? ' is-ok' : '') + '">' +
      esc(networkLabel()) + '</span>';

    screen.innerHTML =
      '<div class="lx-oobe-shell">' +
        stepHeader('wifi') +
        '<div class="lx-oobe-body lx-oobe-split">' +
          '<div class="lx-oobe-side">' +
            '<div class="lx-step-icon">' + ICONS.wifi + '</div>' +
            '<h1>连接到网络</h1>' +
            '<p>连接 Wi-Fi 后可使用云端对话、在线音色和语音通话。</p>' +
            '<div class="lx-wifi-status-box">' + stBadge + '</div>' +
          '</div>' +
          '<div class="lx-oobe-card lx-wifi-card">' +
            '<strong>Wi-Fi 网络</strong>' +
            '<p>从 Android 设置选择网络并输入密码，连接后返回灵犀。</p>' +
            '<button type="button" class="lx-btn lx-btn-secondary" id="lx-wifi-open">打开系统 Wi-Fi 设置</button>' +
            '<p class="lx-form-err" id="lx-network-error" role="status"></p>' +
          '</div>' +
        '</div>' +
        '<div class="lx-oobe-foot">' +
          '<button type="button" class="lx-btn lx-btn-ghost" id="oobe-prev">← 返回</button>' +
          '<div class="lx-foot-right">' +
            '<button type="button" class="lx-btn lx-btn-ghost" id="oobe-skip">暂不联网</button>' +
            '<button type="button" class="lx-btn lx-btn-primary" id="oobe-next">继续 →</button>' +
          '</div>' +
        '</div>' +
      '</div>';

    document.getElementById('lx-wifi-open').onclick = openWifiSettings;
    document.getElementById('oobe-prev').onclick = function () { goStep('locale'); };
    document.getElementById('oobe-skip').onclick = function () { goStep('account'); };
    document.getElementById('oobe-next').onclick = function () { goStep('account'); };
  }

  function renderAccount(errMsg) {
    var prefillNick = auth.displayName || legacyNickname() || '';
    var upgradeBanner = auth.upgradeFromLegacy
      ? '<p class="lx-upgrade-tip">检测到原有陪伴数据，设置本机账号后将完整保留聊天、角色、记忆与语音偏好。</p>'
      : '';

    screen.innerHTML =
      '<div class="lx-oobe-shell">' +
        stepHeader('account') +
        '<div class="lx-oobe-body lx-oobe-split">' +
          '<div class="lx-oobe-side">' +
            '<div class="lx-step-icon">' + ICONS.shield + '</div>' +
            '<h1>设置本机账号</h1>' +
            '<p>每次设备重启后，需使用此账号与密码解锁灵犀。密码仅以加盐哈希保存在本机。</p>' +
            upgradeBanner +
          '</div>' +
          '<form class="lx-oobe-card lx-form-card" id="lx-account-form" novalidate>' +
            '<div class="lx-field"><label for="lx-acc-user">登录账号</label><input id="lx-acc-user" type="text" data-lx-ime="en" data-lx-enter="next" maxlength="24" placeholder="2～24 位字母、数字或名称" value="' + esc(auth.username) + '"></div>' +
            '<div class="lx-field"><label for="lx-acc-nick">称呼（显示昵称，可选）</label><input id="lx-acc-nick" type="text" data-lx-ime="zh" data-lx-enter="next" maxlength="20" placeholder="希望灵犀怎么称呼你" value="' + esc(prefillNick) + '"></div>' +
            '<div class="lx-field-pair">' +
              '<div class="lx-field"><label for="lx-acc-pwd">登录密码（6～64位）</label><input id="lx-acc-pwd" type="password" data-lx-ime="password" data-lx-enter="next" maxlength="64" placeholder="输入密码"></div>' +
              '<div class="lx-field"><label for="lx-acc-pwd2">确认密码</label><input id="lx-acc-pwd2" type="password" data-lx-ime="password" data-lx-enter="save" maxlength="64" placeholder="再输入一次"></div>' +
            '</div>' +
            '<p class="lx-form-err" id="lx-acc-err">' + esc(errMsg || '') + '</p>' +
          '</form>' +
        '</div>' +
        '<div class="lx-oobe-foot">' +
          (auth.upgradeFromLegacy ? '<span class="lx-foot-note">保留已有数据升级</span>' : '<button type="button" class="lx-btn lx-btn-ghost" id="oobe-prev">← 返回</button>') +
          '<button type="button" class="lx-btn lx-btn-primary" id="oobe-create">保存并前往登录 →</button>' +
        '</div>' +
      '</div>';

    var prevBtn = document.getElementById('oobe-prev');
    if (prevBtn) prevBtn.onclick = function () { goStep('wifi'); };

    function submitAccount() {
      var u = (document.getElementById('lx-acc-user').value || '').trim();
      var nick = (document.getElementById('lx-acc-nick').value || '').trim();
      var p1 = document.getElementById('lx-acc-pwd').value || '';
      var p2 = document.getElementById('lx-acc-pwd2').value || '';
      var errEl = document.getElementById('lx-acc-err');
      if (u.length < 2) { errEl.textContent = '账号至少需要 2 个字符。'; return; }
      if (p1.length < 6) { errEl.textContent = '密码至少需要 6 位字符。'; return; }
      if (p1 !== p2) { errEl.textContent = '两次输入的密码不一致。'; return; }

      var raw = bridge('createAccount', u, p1, nick || u);
      if (raw) {
        try {
          var res = JSON.parse(raw);
          if (!res.ok) { errEl.textContent = res.message || '创建账号失败。'; return; }
          auth = Object.assign(auth, res);
        } catch (e) { errEl.textContent = '创建账号失败。'; return; }
      } else {
        localStorage.setItem('lx-preview-user', u);
        localStorage.setItem('lx-preview-pass', p1);
        localStorage.setItem('lx-preview-display', nick || u);
        auth.hasAccount = true;
        auth.oobeCompleted = true;
        auth.username = u;
        auth.displayName = nick || u;
      }
      if (window.lingxiIme) window.lingxiIme.close();
      goStep('login');
    }

    document.getElementById('oobe-create').onclick = submitAccount;
    document.getElementById('lx-account-form').onsubmit = function (e) { e.preventDefault(); submitAccount(); };
  }

  function renderLogin(errMsg) {
    var netText = networkLabel();
    var lockedNote = auth.lockedSeconds > 0 ? ('请等待 ' + auth.lockedSeconds + ' 秒后再试。') : (errMsg || '');

    screen.innerHTML =
      '<div class="lx-login-shell">' +
        '<div class="lx-login-top">' +
          '<div class="lx-oobe-brand"><span class="lx-brand-dot">' + ICONS.brand + '</span><strong>灵犀</strong></div>' +
          '<div class="lx-login-meta">' +
            '<button type="button" class="lx-meta-chip" id="lx-login-wifi-btn">' + esc(netText) + '</button>' +
            '<span class="lx-meta-chip" id="lx-login-battery">🔋 --</span>' +
          '</div>' +
        '</div>' +
        '<div class="lx-login-main">' +
          '<div class="lx-login-intro">' +
            '<div class="lx-login-badge">' + ICONS.user + '</div>' +
            '<h1>欢迎回来' + (auth.displayName ? '，' + esc(auth.displayName) : '') + '</h1>' +
            '<p>设备重启后需验证本机密码，完成后即可继续陪伴。</p>' +
          '</div>' +
          '<form class="lx-login-card" id="lx-login-form" novalidate>' +
            '<div class="lx-field"><label for="lx-login-user">账号</label><input id="lx-login-user" type="text" data-lx-ime="en" data-lx-enter="next" maxlength="24" value="' + esc(auth.username) + '" placeholder="输入账号"></div>' +
            '<div class="lx-field"><label for="lx-login-pwd">密码</label><div class="lx-input-row"><input id="lx-login-pwd" type="password" data-lx-ime="password" data-lx-enter="login" maxlength="64" placeholder="输入登录密码"><button type="button" class="lx-eye-toggle" id="lx-login-eye" aria-label="显示密码">👁</button></div></div>' +
            '<div class="lx-login-actions">' +
              '<p class="lx-form-err" id="lx-login-err" role="status">' + esc(lockedNote) + '</p>' +
              '<button type="submit" class="lx-btn lx-btn-primary" id="lx-login-submit">登 录</button>' +
            '</div>' +
          '</form>' +
        '</div>' +
      '</div>';

    // Update battery chip
    var bRaw = bridge('battery');
    if (bRaw) {
      try {
        var b = JSON.parse(bRaw);
        var bEl = document.getElementById('lx-login-battery');
        if (bEl && b.level >= 0) bEl.textContent = (b.charging ? '⚡ ' : '🔋 ') + Math.round(b.level) + '%';
      } catch (e) {}
    }

    document.getElementById('lx-login-eye').onclick = function () {
      var p = document.getElementById('lx-login-pwd');
      if (p) p.type = p.type === 'password' ? 'text' : 'password';
    };

    document.getElementById('lx-login-wifi-btn').onclick = openWifiSettings;

    document.getElementById('lx-login-form').onsubmit = function (e) {
      e.preventDefault();
      var u = (document.getElementById('lx-login-user').value || '').trim();
      var p = document.getElementById('lx-login-pwd').value || '';
      var errEl = document.getElementById('lx-login-err');
      if (!u || !p) { errEl.textContent = '请输入账号和密码。'; return; }

      var raw = bridge('loginAccount', u, p);
      if (raw) {
        try {
          var res = JSON.parse(raw);
          auth = Object.assign(auth, res);
          if (res.ok) {
            document.getElementById('lx-login-pwd').value = '';
            enterCompanionApp();
          } else {
            document.getElementById('lx-login-pwd').value = '';
            errEl.textContent = res.message || '账号或密码不正确。';
          }
        } catch (err) {
          errEl.textContent = '登录校验异常，请重试。';
        }
      } else {
        if (u === localStorage.getItem('lx-preview-user') && p === localStorage.getItem('lx-preview-pass')) {
          sessionStorage.setItem('lx-preview-authed', '1');
          auth.loggedIn = true;
          enterCompanionApp();
        } else {
          errEl.textContent = '账号或密码不正确。';
        }
      }
    };
  }

  function renderCurrent() {
    if (currentStep === 'welcome') renderWelcome();
    else if (currentStep === 'locale') renderLocale();
    else if (currentStep === 'wifi') renderWifi();
    else if (currentStep === 'account') renderAccount();
    else renderLogin();
  }

  function goStep(step) {
    currentStep = step;
    if (window.lingxiIme) window.lingxiIme.close();
    if (step !== 'login') bridge('saveOobeProgress', step, auth.locale, auth.region);
    if (step === 'wifi') refreshWifi();
    renderCurrent();
  }

  function boot() {
    readAuth();
    var wRaw = bridge('wifiStatus');
    if (wRaw) { try { Object.assign(wifiState, JSON.parse(wRaw)); } catch (e) {} }

    if (auth.loggedIn) {
      enterCompanionApp();
      return;
    }
    setAuthOverlayVisible(true);
    if (!auth.hasAccount) {
      if (auth.upgradeFromLegacy) currentStep = 'account';
      else currentStep = ['welcome', 'locale', 'wifi', 'account'].indexOf(auth.oobeStep) >= 0 ? auth.oobeStep : 'welcome';
    } else {
      currentStep = 'login';
    }
    if (currentStep === 'wifi') refreshWifi();
    renderCurrent();
  }

  window.addEventListener('lingxi-device-resume', function () {
    if (auth.loggedIn) return;
    refreshWifi();
    var status = document.getElementById('lx-network-status') || document.getElementById('lx-login-wifi-btn');
    if (status) {
      status.textContent = networkLabel();
      status.classList.toggle('is-ok', !!wifiState.connected);
    }
  });
  window.addEventListener('lingxi-wifi-error', function (event) {
    var status = document.getElementById('lx-network-error') || document.getElementById('lx-login-err');
    if (status) status.textContent = event.detail.message;
  });

  window.addEventListener('lingxi-auth-locked', function (e) {
    if (e.detail) auth = Object.assign(auth, e.detail);
    auth.loggedIn = false;
    document.querySelectorAll('dialog[open]').forEach(function (dialog) { dialog.close(); });
    if (window.lingxiIme) window.lingxiIme.close();
    currentStep = auth.hasAccount ? 'login' : 'welcome';
    setAuthOverlayVisible(true);
    renderCurrent();
  });

  // Back button handler while on OOBE / Login: NEVER bypass login
  window.lingxiAuthBack = function () {
    if (window.lingxiIme && window.lingxiIme.isOpen()) {
      window.lingxiIme.close();
      return;
    }
    if (currentStep === 'locale') goStep('welcome');
    else if (currentStep === 'wifi') goStep('locale');
    else if (currentStep === 'account' && !auth.upgradeFromLegacy) goStep('wifi');
    // On welcome or daily login: intentionally do nothing so login cannot be bypassed.
  };

  window.lingxiAuth = {
    refresh: readAuth,
    state: function () { return auth; },
    lockNow: function () { bridge('lockAccount'); }
  };

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', boot);
  else boot();
})();
