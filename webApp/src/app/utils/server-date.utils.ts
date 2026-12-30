/** How the scraper writes a moment: `2026-12-30 16:18:35 UTC`, without the seconds when they are zero. */
const SCRAPER_MOMENT = /^(\d{4}-\d{2}-\d{2}) (\d{2}:\d{2}(?::\d{2})?) UTC$/;

/**
 * Reads a moment sent by the scraper. Chrome and Firefox accept its format but Safari does not, so it is first written
 * the ISO way, `2026-12-30T16:18:35Z`, which every browser reads.
 */
export function parseServerMoment(text: string): Date {
  return new Date(text.replace(SCRAPER_MOMENT, '$1T$2Z'));
}
