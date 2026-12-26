/* Lingxi Hardware ISP Face Gaze Tracking (zero ML overhead, natural eye contact & proximity reactions).
 * Keeps button ID (#hand-toggle) and window.lingxiHandTracking API compatible with existing callers. */
(function () {
  'use strict';
  var BUTTON_ID = 'hand-toggle';
  var running = false, starting = false, state = 'off', button = null;
  var currentZone = 'center'; // 'left' | 'center' | 'right'
  var smoothY = 0.45;
  var lastGreetAt = 0, lastShyAt = 0, exprResetTimer = 0;

  function toast(text) {
    try { if (typeof window.toast === 'function') window.toast(text); } catch (e) {}
  }

  function triggerMicroExpression(name, durationMs) {
    try {
      var btn = document.querySelector('[data-expression="' + name + '"]');
      if (!btn || btn.disabled) return;
      // Avoid overriding active call or recent manual expression
      if (document.body.classList.contains('call-immersive')) return;
      btn.click();
      clearTimeout(exprResetTimer);
      exprResetTimer = setTimeout(function () {
        var defName = (window.lingxiCharacter && window.lingxiCharacter.defaultExpression) || 'Tsundere';
        var defBtn = document.querySelector('[data-expression="' + defName + '"]');
        if (defBtn && !defBtn.disabled && !document.body.classList.contains('call-immersive')) {
          defBtn.click();
        }
      }, durationMs || 2600);
    } catch (e) {}
  }

  function setState(next, detail) {
    if (state === next && !detail && button && button.dataset.handState === next) return;
    state = next;
    if (!button) return;
    button.dataset.handState = next;
    button.setAttribute('aria-pressed', String(next === 'running' || next === 'waiting'));
    button.setAttribute('aria-busy', String(next === 'starting'));
    var descriptions = {
      off: '面部跟随已关闭，点击开启',
      starting: '面部跟随启动中，点击取消',
      running: '正在注视你的脸，点击关闭',
      waiting: '面部跟随已开启，等待你的脸进入镜头，点击关闭',
      error: '面部跟随未能启动，点击重试'
    };
    button.textContent = '';
    button.setAttribute('aria-label', descriptions[next] || descriptions.off);
    button.title = detail || '用前置镜头识别人脸位置，让灵犀自然看向你（零模型开销）';
  }

  function ensureUI() {
    if (document.getElementById(BUTTON_ID)) {
      button = document.getElementById(BUTTON_ID);
      button.onclick = toggle;
      setState('off');
      return;
    }
    var toolbar = document.querySelector('.stage-toolbar');
    if (!toolbar) { setTimeout(ensureUI, 300); return; }
    button = document.createElement('button');
    button.id = BUTTON_ID;
    button.type = 'button';
    button.setAttribute('aria-pressed', 'false');
    button.onclick = toggle;
    toolbar.insertBefore(button, toolbar.firstChild);
    setState('off');
  }

  function start() {
    if (running || starting) return;
    starting = true;
    currentZone = 'center';
    smoothY = 0.45;
    setState('starting');
    try {
      if (window.LingxiAndroid && typeof LingxiAndroid.startFaceTrack === 'function') {
        LingxiAndroid.startFaceTrack();
      } else {
        throw new Error('当前环境不支持原生硬件面部跟随。');
      }
    } catch (e) {
      starting = false;
      running = false;
      setState('error', e.message);
      toast(e.message || '面部跟随启动失败。');
    }
  }

  function stop() {
    var wasOn = running || starting;
    running = false;
    starting = false;
    currentZone = 'center';
    smoothY = 0.45;
    clearTimeout(exprResetTimer);
    if (window.lingxiHandFocus) window.lingxiHandFocus(0.5, 0.5, false);
    if (wasOn) {
      try {
        if (window.LingxiAndroid && typeof LingxiAndroid.stopFaceTrack === 'function') {
          LingxiAndroid.stopFaceTrack();
        }
      } catch (e) {}
    }
    setState('off');
  }

  function toggle() {
    if (running || starting) stop();
    else start();
  }

  window.addEventListener('lingxi-face-track', function (e) {
    var d = e.detail || {};
    var st = d.state || 'off';
    if (st === 'error') {
      starting = false;
      running = false;
      currentZone = 'center';
      if (window.lingxiHandFocus) window.lingxiHandFocus(0.5, 0.5, false);
      setState('error', d.message);
      if (d.message) toast(d.message);
      return;
    }
    if (st === 'off') {
      starting = false;
      running = false;
      currentZone = 'center';
      if (window.lingxiHandFocus) window.lingxiHandFocus(0.5, 0.5, false);
      setState('off');
      return;
    }
    if (st === 'waiting') {
      starting = false;
      running = true;
      currentZone = 'center';
      if (window.lingxiHandFocus) window.lingxiHandFocus(0.5, 0.5, false);
      setState('waiting');
      return;
    }
    if (st === 'running' && d.present) {
      starting = false;
      running = true;
      setState('running');
      var nx = Number(d.x);
      var ny = Number(d.y);
      if (!Number.isFinite(nx) || !Number.isFinite(ny)) return;

      // Clear directional left / center / right zone decision with hysteresis (no jitter)
      if (currentZone === 'left') {
        if (nx > 0.58) currentZone = 'right';
        else if (nx > 0.46) currentZone = 'center';
      } else if (currentZone === 'right') {
        if (nx < 0.42) currentZone = 'left';
        else if (nx < 0.54) currentZone = 'center';
      } else {
        if (nx < 0.43) currentZone = 'left';
        else if (nx > 0.57) currentZone = 'right';
      }

      // Snap to strong, unmistakable directional targets: left (0.04), center (0.50), right (0.96)
      var targetX = currentZone === 'left' ? 0.04 : (currentZone === 'right' ? 0.96 : 0.5);
      smoothY += (ny - smoothY) * 0.28;
      if (window.lingxiHandFocus) window.lingxiHandFocus(targetX, smoothY, true);

      // Subtle natural micro-reactions for stronger companionship feel
      var now = Date.now();
      var area = Number(d.area) || 0;
      if (area >= 0.16 && now - lastShyAt > 12000) {
        lastShyAt = now;
        triggerMicroExpression('Blushed', 2800);
      } else if (d.justArrived && now - lastGreetAt > 15000) {
        lastGreetAt = now;
        triggerMicroExpression('StarryEye', 2400);
      }
    }
  });

  window.lingxiHandTracking = {
    start: start,
    stop: stop,
    toggle: toggle,
    isRunning: function () { return running || starting; }
  };
  window.lingxiFaceTracking = window.lingxiHandTracking;

  window.addEventListener('pagehide', stop);
  window.addEventListener('lingxi-auth-locked', stop);
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', ensureUI);
  else ensureUI();
})();
