// Runs after the markdown HTML is in the page. Only bundled files may run scripts (see the page's CSP).
(function () {
  if (window.katex) {
    document.querySelectorAll('.math-inline, .math-display').forEach(function (el) {
      try {
        katex.render(el.textContent, el, {
          displayMode: el.classList.contains('math-display'),
          throwOnError: false
        });
      } catch (e) { /* leave the TeX source visible */ }
    });
  }
  if (window.hljs) {
    // Only blocks that name a language; guessing the language of plain blocks is often wrong.
    document.querySelectorAll('pre code[class*="language-"]').forEach(function (el) {
      hljs.highlightElement(el);
    });
  }
})();
