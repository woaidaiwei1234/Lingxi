/* Keep the app's keyboard-aware layout while Android handles text input. */
(function () {
  'use strict';

  const viewport = window.visualViewport;
  let fullHeight = window.innerHeight;
  let fullWidth = window.innerWidth;
  let open = false;

  function update() {
    const visibleHeight = viewport ? Math.min(window.innerHeight, viewport.height) : window.innerHeight;
    // Resizing the window or changing orientation establishes a new baseline.
    // Android adjustResize subtracts keyboard height at the same width.
    if (Math.abs(window.innerWidth - fullWidth) > 8) {
      fullHeight = window.innerHeight;
      fullWidth = window.innerWidth;
    }
    fullHeight = Math.max(fullHeight, window.innerHeight);
    const height = Math.round(fullHeight - visibleHeight);
    const shown = height > 72;
    if (shown) {
      document.documentElement.style.setProperty('--lx-ime-h', Math.max(120, Math.round(visibleHeight)) + 'px');
    } else {
      document.documentElement.style.removeProperty('--lx-ime-h');
    }
    if (shown === open) return;
    open = shown;
    document.body.classList.toggle('lx-ime-open', open);
    window.dispatchEvent(new CustomEvent('lingxi-ime-change', { detail: { open, height: open ? height : 0 } }));
    if (open) {
      const scrollEnd = function () {
        const messages = document.getElementById('messages');
        if (messages) messages.scrollTop = messages.scrollHeight;
      };
      requestAnimationFrame(scrollEnd);
      setTimeout(scrollEnd, 90);
    }
  }

  function openFor(field) {
    field.focus();
    if (window.LingxiAndroid?.showSystemIme) window.LingxiAndroid.showSystemIme();
  }

  function close() {
    const field = document.activeElement;
    if (field && field.matches('input:not([type="button"]),textarea,[contenteditable="true"]')) field.blur();
    if (open && window.LingxiAndroid?.hideSystemIme) window.LingxiAndroid.hideSystemIme();
  }

  window.lingxiIme = { openFor, close, isOpen: () => open };
  window.addEventListener('resize', update);
  if (viewport) viewport.addEventListener('resize', update);
  window.addEventListener('lingxi-ui-page', close);
  window.addEventListener('lingxi-auth-changed', close);
})();
