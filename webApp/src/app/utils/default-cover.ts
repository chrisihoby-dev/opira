/** The picture shown for a book without a cover: an inline drawing, so it always loads. The same in both themes. */
export const DEFAULT_COVER =
  'data:image/svg+xml;utf8,' +
  encodeURIComponent(
    `<?xml version="1.0" encoding="UTF-8"?><svg xmlns="http://www.w3.org/2000/svg" width="200" height="300" viewBox="0 0 200 300"><defs><linearGradient id="g" x1="0" x2="0" y1="0" y2="1"><stop offset="0%" stop-color="#e5eff2"/><stop offset="100%" stop-color="#cfe0e4"/></linearGradient></defs><rect width="200" height="300" fill="url(#g)"/><g fill="#7f97a3"><rect x="36" y="50" width="128" height="12" rx="6"/><rect x="36" y="76" width="100" height="10" rx="5"/><rect x="36" y="98" width="120" height="10" rx="5"/><rect x="36" y="120" width="108" height="10" rx="5"/></g><g fill="#b3c6cd"><rect x="36" y="162" width="128" height="8" rx="4"/><rect x="36" y="180" width="118" height="8" rx="4"/><rect x="36" y="198" width="110" height="8" rx="4"/><rect x="36" y="216" width="124" height="8" rx="4"/></g></svg>`,
  );
