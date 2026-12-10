// Applies the saved colour theme before the page paints, so it never flashes the wrong one. Shares its
// setting with the product site. A file, not inline, so the Content-Security-Policy can forbid inline scripts.
(function () {
  try {
    var saved = localStorage.getItem("karo-theme");
    if (saved === "light" || saved === "dark") {
      document.documentElement.dataset.theme = saved;
    }
  } catch (e) {
    /* Storage can be unavailable in private browsing; the system preference then applies. */
  }
})();
