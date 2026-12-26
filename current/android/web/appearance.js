(function () {
  'use strict';

  var key = 'lingxi-appearance-color-v1';
  var colors = [
    ['默认', ''],
    ['海蓝', '#63a9f4'],
    ['青绿', '#56c5a1'],
    ['暖橘', '#d58b55']
  ];
  var color = '';
  try { color = validColor(localStorage.getItem(key)); } catch (ignored) {}

  var dialog = document.createElement('dialog');
  dialog.id = 'lx-appearance-dialog';
  dialog.innerHTML =
    '<div class="dialog-top"><strong>外观</strong><button type="button" id="lx-appearance-close" aria-label="关闭外观" class="text-button">✕</button></div>' +
    '<h2>界面配色</h2><div id="lx-appearance-colors" class="lx-appearance-colors" role="group" aria-label="预设配色"></div>' +
    '<label class="lx-appearance-custom">自定义颜色<input id="lx-appearance-color" type="color" aria-label="自定义界面颜色"></label>' +
    '<h2>人物背景</h2><div class="lx-appearance-photo-actions">' +
    '<button id="lx-appearance-choose" type="button" class="primary">选择照片</button>' +
    '<button id="lx-appearance-remove" type="button" class="outline" hidden>移除背景</button></div>' +
    '<p id="lx-appearance-result" class="lx-muted" role="status"></p>';
  document.body.appendChild(dialog);
  var $ = function (id) { return document.getElementById(id); };
  var colorInput = $('lx-appearance-color');
  var choose = $('lx-appearance-choose');
  var remove = $('lx-appearance-remove');
  var result = $('lx-appearance-result');
  var swatches = [];
  var busy = false;
  var hasPhoto = false;
  var photoLoadSeq = 0;
  var activePhotoImg = null;

  function validColor(value) {
    return typeof value === 'string' && /^#[0-9a-f]{6}$/i.test(value) ? value.toLowerCase() : '';
  }

  function channels(hex) {
    return [1, 3, 5].map(function (i) { return parseInt(hex.slice(i, i + 2), 16); });
  }

  function mix(left, right, fraction) {
    return left.map(function (value, index) { return Math.round(value + (right[index] - value) * fraction); });
  }

  function rgba(values, alpha) {
    return 'rgba(' + values.join(',') + ',' + alpha + ')';
  }

  function applyColor() {
    var bodyStyle = document.body.style;
    var property = function (name, value) {
      if (color) bodyStyle.setProperty(name, value);
      else bodyStyle.removeProperty(name);
    };
    var light = [250, 248, 252];
    var rgb = channels(color || '#b99df2');
    var accent = mix(rgb, [39, 31, 55], 0.71);
    var fill = mix(rgb, light, 0.67);
    var use = function (name, values) { property(name, rgba(values, 1)); };
    use('--bg-base', mix(rgb, light, 0.95));
    use('--bg-surface', mix(rgb, [255, 255, 255], 0.985));
    use('--bg-elevated', mix(rgb, light, 0.91));
    use('--bg-stage-top', mix(rgb, light, 0.96));
    use('--bg-stage-bot', mix(rgb, light, 0.84));
    use('--accent', accent);
    use('--accent-strong', mix(rgb, [39, 31, 55], 0.8));
    use('--accent-fill', fill);
    use('--accent-soft', mix(rgb, light, 0.82));
    use('--line', mix(rgb, light, 0.84));
    use('--line-strong', mix(rgb, light, 0.70));
    use('--call-stage', mix(light, rgb, 0.16));
    use('--call-stage-top', mix(light, rgb, 0.06));
    use('--call-button', mix(light, rgb, 0.04));
    use('--call-ai', mix(light, rgb, 0.13));
    use('--call-line', mix(light, rgb, 0.22));
    use('--call-accent', accent);
    colorInput.value = color || '#b99df2';
    swatches.forEach(function (entry) {
      entry.button.setAttribute('aria-pressed', String(entry.value === color));
    });
  }

  function saveColor(value) {
    color = validColor(value);
    applyColor();
    try { if (color) localStorage.setItem(key, color); else localStorage.removeItem(key); } catch (ignored) {}
  }

  colors.forEach(function (preset) {
    var button = document.createElement('button');
    button.type = 'button';
    button.textContent = preset[0];
    button.style.setProperty('--swatch', preset[1] || '#b99df2');
    $('lx-appearance-colors').appendChild(button);
    swatches.push({button: button, value: preset[1]});
    button.onclick = function () { saveColor(preset[1]); };
  });
  colorInput.addEventListener('input', function () {
    color = validColor(colorInput.value);
    applyColor();
  });
  colorInput.addEventListener('change', function () { saveColor(colorInput.value); });
  applyColor();

  function cancelPendingPhotoLoad() {
    photoLoadSeq++;
    if (activePhotoImg) {
      activePhotoImg.onload = null;
      activePhotoImg.onerror = null;
      activePhotoImg = null;
    }
  }

  function applySafePhotoFallback(reason, detail) {
    document.body.classList.remove('lx-photo-light');
    document.body.classList.add('lx-photo-dark');
    if (window.lingxiLogError) window.lingxiLogError('appearance', reason, detail || '');
  }

  function detectPhotoTone(url) {
    cancelPendingPhotoLoad();
    var seq = photoLoadSeq;
    try {
      var img = new Image();
      activePhotoImg = img;
      img.onload = function () {
        if (seq !== photoLoadSeq || !hasPhoto) return;
        activePhotoImg = null;
        try {
          var c = document.createElement('canvas');
          c.width = 16;
          c.height = 16;
          var ctx = c.getContext('2d');
          ctx.drawImage(img, 0, 0, 16, 16);
          var pixels = ctx.getImageData(0, 0, 16, 16).data;
          var sum = 0;
          var count = pixels.length / 4;
          for (var i = 0; i < pixels.length; i += 4) {
            sum += 0.299 * pixels[i] + 0.587 * pixels[i + 1] + 0.114 * pixels[i + 2];
          }
          var avg = count ? sum / count : 0;
          var isLight = avg >= 150;
          document.body.classList.toggle('lx-photo-light', isLight);
          document.body.classList.toggle('lx-photo-dark', !isLight);
        } catch (err) {
          applySafePhotoFallback('photo tone sample failed', err && err.message || String(err));
          if (typeof console !== 'undefined' && console.warn) console.warn('[lingxi] photo tone sample skipped', err);
        }
      };
      img.onerror = function () {
        if (seq !== photoLoadSeq || !hasPhoto) return;
        activePhotoImg = null;
        applySafePhotoFallback('photo image load failed', url);
        if (typeof console !== 'undefined' && console.warn) console.warn('[lingxi] photo load failed', url);
      };
      img.src = url;
    } catch (err) {
      if (seq !== photoLoadSeq) return;
      activePhotoImg = null;
      applySafePhotoFallback('photo tone init failed', err && err.message || String(err));
      if (typeof console !== 'undefined' && console.warn) console.warn('[lingxi] photo tone load skipped', err);
    }
  }

  function applyTimeMood() {
    var hr = new Date().getHours();
    var mood = hr >= 5 && hr < 11 ? 'morning' : hr >= 11 && hr < 17 ? 'day' : hr >= 17 && hr < 22 ? 'evening' : 'night';
    document.body.dataset.timeMood = mood;
  }

  function showPhoto(version) {
    hasPhoto = Number.isFinite(version) && version > 0;
    document.body.classList.toggle('lx-photo-background', hasPhoto);
    if (hasPhoto) {
      var url = '/appearance/photo.jpg?v=' + version;
      document.body.style.setProperty('--lx-photo', 'url("' + url + '")');
      detectPhotoTone(url);
    } else {
      cancelPendingPhotoLoad();
      document.body.style.removeProperty('--lx-photo');
      document.body.classList.remove('lx-photo-light', 'lx-photo-dark');
    }
    remove.hidden = !hasPhoto;
  }

  function refreshPhoto() {
    try {
      if (window.LingxiAndroid && typeof LingxiAndroid.appearancePhotoVersion === 'function') {
        showPhoto(Number(LingxiAndroid.appearancePhotoVersion()));
      }
    } catch (ignored) {}
  }

  function setBusy(value) {
    busy = value;
    choose.disabled = value;
    remove.disabled = value;
  }

  choose.onclick = function () {
    if (busy) return;
    if (!window.LingxiAndroid || typeof LingxiAndroid.chooseAppearancePhoto !== 'function') {
      result.textContent = '请在灵犀手机应用里选择照片。';
      return;
    }
    setBusy(true);
    result.textContent = '请从文件选择器选一张照片。';
    try { LingxiAndroid.chooseAppearancePhoto(); }
    catch (error) { setBusy(false); if (window.lingxiLogError) window.lingxiLogError('appearance', 'chooseAppearancePhoto failed', error && error.message || String(error)); result.textContent = '照片选择器没能打开。'; }
  };
  remove.onclick = function () {
    if (busy || !hasPhoto) return;
    try { LingxiAndroid.removeAppearancePhoto(); }
    catch (error) { if (window.lingxiLogError) window.lingxiLogError('appearance', 'removeAppearancePhoto failed', error && error.message || String(error)); result.textContent = '背景未能移除。'; }
  };

  window.addEventListener('lingxi-appearance-photo', function (event) {
    var data = event.detail || {};
    if (data.state === 'loading') {
      setBusy(true);
      result.textContent = '正在应用照片…';
      return;
    }
    setBusy(false);
    refreshPhoto();
    result.textContent = data.message || '';
  });
  window.addEventListener('lingxi-auth-changed', refreshPhoto);
  window.addEventListener('lingxi-device-resume', function () { refreshPhoto(); applyTimeMood(); });
  document.addEventListener('visibilitychange', function () { if (!document.hidden) applyTimeMood(); });
  window.addEventListener('lingxi-auth-locked', function () {
    showPhoto(0);
    setBusy(false);
    if (dialog.open) dialog.close();
  });
  $('lx-appearance-close').onclick = function () { dialog.close(); };
  dialog.addEventListener('click', function (e) { if (e.target === dialog) dialog.close(); });
  window.lingxiAppearance = {
    open: function () {
      refreshPhoto();
      if (!busy) result.textContent = '';
      if (window.lingxiDialog && typeof window.lingxiDialog.open === 'function') window.lingxiDialog.open(dialog);
      else if (!dialog.open) dialog.showModal();
    },
    refreshTimeMood: applyTimeMood
  };
  applyTimeMood();
  setInterval(function () { if (!document.hidden) applyTimeMood(); }, 600000);
  refreshPhoto();
})();
