// Shows the theme the reader chose from the first paint: the page loads this file before it draws anything, and the app
// itself starts too late for that. A file and not an inline script, because the server allows no inline script (nginx.conf).
// The key is the one services/theme.service.ts writes. No choice means the computer's theme, which styles.css follows.
try {
  const theme = localStorage.getItem('opira-theme');
  if (theme === 'light' || theme === 'dark') {
    document.documentElement.dataset.theme = theme;
  }
} catch {
  // Storage is blocked: the computer's theme it is.
}
