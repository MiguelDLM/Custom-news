(function () {
  'use strict';

  // Neutralize Google Funding Choices / Ad Blocking Recovery API if present
  try {
    window.googlefc = window.googlefc || {};
    window.googlefc.callbackQueue = window.googlefc.callbackQueue || [];
    window.googlefc.controlledMessagingFunction = function () {};
  } catch (_) {}

  const CONFIG = {
    phrases: [
      'you are seeing this message because ad or script blocking software is interfering with this page',
      'disable your ad blocker',
      'turn off your ad blocker',
      'whitelist this site',
      'estás viendo este mensaje porque un bloqueador de anuncios',
      'desactiva tu bloqueador de anuncios',
      'deshabilita el bloqueador de anuncios',
      'hemos detectado que utilizas un bloqueador'
    ],
    selectors: [
      '.fc-ab-root',
      '.fc-dialog-container',
      '[id*="admiral" i]',
      '[class*="admiral" i]',
      '[id*="adblock" i][class*="modal" i]',
      '[class*="adblock-wall" i]',
      '[class*="adblock-overlay" i]'
    ],
    maxContainerTextLength: 1800
  };

  function isProtectedNode(el) {
    if (!el || !el.tagName) return true;
    const tag = el.tagName.toUpperCase();
    return tag === 'HTML' || tag === 'BODY' || tag === 'MAIN' || tag === 'ARTICLE';
  }

  function findOverlayRoot(el) {
    let current = el;
    while (current && current.parentElement && !isProtectedNode(current.parentElement)) {
      const parent = current.parentElement;
      const parentTextLen = (parent.innerText || '').length;
      if (parentTextLen > CONFIG.maxContainerTextLength) break;

      const style = getComputedStyle(parent);
      const idClass = `${parent.id || ''} ${parent.className || ''}`.toLowerCase();
      const isOverlay =
        style.position === 'fixed' ||
        style.position === 'sticky' ||
        idClass.includes('modal') ||
        idClass.includes('overlay') ||
        idClass.includes('backdrop') ||
        idClass.includes('admiral') ||
        idClass.includes('adblock');

      current = parent;
      if (isOverlay) break;
    }
    return isProtectedNode(current) ? null : current;
  }

  function hideNode(node) {
    if (!node || isProtectedNode(node)) return;
    node.style.setProperty('display', 'none', 'important');
    node.style.setProperty('visibility', 'hidden', 'important');
    node.remove();
  }

  function removeBySelectors(selectors) {
    for (const sel of selectors) {
      try {
        document.querySelectorAll(sel).forEach(hideNode);
      } catch (_) {}
    }
  }

  function removeByPhrases(phrases) {
    const candidates = document.querySelectorAll('div, section, aside, p, span, dialog');
    for (const el of candidates) {
      const text = (el.innerText || el.textContent || '').toLowerCase();
      if (!text || text.length > CONFIG.maxContainerTextLength) continue;
      if (phrases.some((p) => text.includes(p))) {
        hideNode(findOverlayRoot(el) || el);
      }
    }
  }

  function unlockScroll() {
    if (document.documentElement) {
      document.documentElement.style.setProperty('overflow', 'auto', 'important');
    }
    if (document.body) {
      document.body.style.setProperty('overflow', 'auto', 'important');
      document.body.style.setProperty('position', 'static', 'important');
    }
  }

  function run() {
    removeBySelectors(CONFIG.selectors);
    removeByPhrases(CONFIG.phrases);
    unlockScroll();
  }

  let scheduled = false;
  function scheduleRun() {
    if (scheduled) return;
    scheduled = true;
    requestAnimationFrame(() => {
      scheduled = false;
      run();
    });
  }

  run();
  const root = document.documentElement || document.body;
  if (root) {
    new MutationObserver(scheduleRun).observe(root, { childList: true, subtree: true });
  }
})();
