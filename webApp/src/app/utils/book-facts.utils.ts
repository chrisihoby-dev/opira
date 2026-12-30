import {languageLabel} from './search-filter.utils';

/** The printing era, as in the server's PublicationYear.kt: a year outside it is a defect of the source. */
const MIN_PUBLICATION_YEAR = 1450;
const MAX_PUBLICATION_YEAR = 2100;

/** The year sits at the start (`2004-05-01`) or at the end (`May 1, 2004`) of a stored date. */
const PUBLISHED_YEAR = /^\s*(\d{4})|(\d{4})\s*$/;

/** The three facts a card shows on one line. */
export interface BookFacts {
  publishedDate?: string | null;
  pageCount?: number | null;
  /** ISO 639-1 code, already cleaned by the server. */
  language?: string | null;
}

/** The publication year of a stored date, or `null` when there is none that can be right. */
export function publishedYear(date: string | null | undefined): number | null {
  const match = PUBLISHED_YEAR.exec(date ?? '');
  if (!match) return null;
  const year = Number(match[1] ?? match[2]);
  return year >= MIN_PUBLICATION_YEAR && year <= MAX_PUBLICATION_YEAR ? year : null;
}

function pagesLabel(count: number | null | undefined): string | null {
  if (!count || count < 0) return null;
  return count === 1 ? '1 page' : `${count} pages`;
}

/**
 * The year, the length and the language of a book on one line, `1865 · 96 pages · English`. What is not known is left
 * out, never guessed, and the line is empty when nothing is. The mobile app writes the same line (`BookFacts.kt`).
 */
export function factsLine({publishedDate, pageCount, language}: BookFacts): string {
  const year = publishedYear(publishedDate);
  return [year === null ? null : String(year), pagesLabel(pageCount), language ? languageLabel(language) : null]
    .filter((fact) => fact !== null)
    .join(' · ');
}
