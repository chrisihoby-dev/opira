/**
 * The most requests at once the collection service lets each source run. The service enforces these limits
 * (`CollectionRequests.kt` in the scraper); the forms only show them, so the number on screen is the number that runs.
 */
const MAX_CONCURRENCY_BY_SOURCE: Readonly<Record<string, number>> = {
  BOOKS_TO_SCRAPE: 10,
  GUTENBERG: 3,
  GOOGLE_BOOKS: 2,
  CROSSREF: 1,
};

/** The form's former limit, kept for a source the service does not name. */
const DEFAULT_MAX_CONCURRENCY = 10;
const MIN_CONCURRENCY = 1;

export function maxConcurrencyFor(dataSource: string | null | undefined): number {
  return (dataSource && MAX_CONCURRENCY_BY_SOURCE[dataSource]) || DEFAULT_MAX_CONCURRENCY;
}

/** [concurrency] brought within the source's limits, as the collection service will run it. */
export function withinSourcePace(dataSource: string | null | undefined, concurrency: number): number {
  return Math.min(Math.max(concurrency, MIN_CONCURRENCY), maxConcurrencyFor(dataSource));
}
