export interface UrlsToCollectRequest {
  urls: string[];
}

export interface BooksToScrapeCollectionRequest {
  type: 'SCRAPE';
  dataSource: 'BOOKS_TO_SCRAPE';
  /** A category of the site; it has no search. */
  searchText?: string | null;
  concurrency?: number | null;
  delayMs?: number | null;
}

export interface GutenbergCollectionRequest {
  type: 'API';
  dataSource: 'GUTENBERG';
  query?: string | null;
  concurrency?: number | null;
  delayMs?: number | null;
}

/** The collection service runs Crossref one request at a time, at least 1.2 s apart, whatever is asked. */
export interface CrossrefCollectionRequest {
  type: 'API';
  dataSource: 'CROSSREF';
  query?: string | null;
  concurrency?: number | null;
  delayMs?: number | null;
}

export interface GoogleBooksCollectionRequest {
  type: 'API';
  dataSource: 'GOOGLE_BOOKS';
  label: string;
  query?: string | null;
  concurrency?: number | null;
  delayMs?: number | null;
}

export type BooksCollectionRequest =
  BooksToScrapeCollectionRequest
  | GutenbergCollectionRequest
  | CrossrefCollectionRequest
  | GoogleBooksCollectionRequest;

export interface ResumeSessionRequest {
  concurrency?: number | null;
  delayMs?: number | null;
}

export interface CollectionSessionResponse {
  id: string;
  type: 'SCRAPE' | 'API';
  dataSource: 'BOOKS_TO_SCRAPE' | 'GUTENBERG' | 'CROSSREF' | 'GOOGLE_BOOKS';
  searchText?: string | null;
  searchLabel?: string | null;
  searchValue?: string | null;
  status: string;
  startedAt: string;
  endedAt?: string | null;
  totalHarvested: number;
  totalScraped: number;
  totalSuccess: number;
  totalFailure: number;
  externalErrors: number;
  isHarvestingComplete: boolean;
  pauseReason?: string | null;
  harvestError?: string | null;
  /** Build identity (git SHA, `(dirty)` for uncommitted changes) of the worker that last ran the session. */
  build?: string | null;
  canPause?: boolean;
  canResume?: boolean;
  concurrency?: number | null;
  delayMs?: number | null;
}

export interface CollectionSessionsPagedResponse {
  items: CollectionSessionResponse[];
  currentPage: number;
  pageSize: number;
  totalCount: number;
  totalPages: number;
  hasNext: boolean;
  hasPrevious: boolean;
}
