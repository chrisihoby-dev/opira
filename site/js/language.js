/*
 * The only script of the site, which works without it. From an English page, it sends a visitor whose browser is set to
 * French to the same page in French, and it remembers the language chosen in the menu.
 *
 * It moves nobody who has chosen English, who comes from another page of the site, or whose first language is not
 * French. French pages never move anyone.
 */
(() => {
  const KEY = 'opira-lang';

  addEventListener('click', ({ target }) => {
    const link = target.closest?.('#menu a[hreflang]');
    if (!link) return;
    try {
      localStorage.setItem(KEY, link.hreflang);
    } catch {
      // The browser refuses storage: the choice then lasts as long as the visitor follows the site's links.
    }
  });

  const chosen = () => {
    try {
      return localStorage.getItem(KEY);
    } catch {
      return null;
    }
  };
  const { documentElement, referrer } = document;
  const folder = new URL('.', location.href).href;
  const firstLanguage = navigator.languages?.[0] ?? navigator.language ?? '';
  if (documentElement.lang !== 'en' || !/^fr\b/i.test(firstLanguage) || chosen() === 'en' || referrer.startsWith(folder)) return;

  const page = location.pathname.split('/').pop();
  location.replace(`fr/${page}${location.search}${location.hash}`);
})();
