
export interface BookErrorRequest {
  id: string;
  /** Ignored by the server, which re-checks the stored record. Kept for older servers. */
  errors: string[];
}

// Proposed fixed book
export interface AiFixedBook {
  id: string;
  authors: string[];
  categories: string[];
  title?: string | null;
  cover?: string | null;
  description?: string | null;
  isbn?: string | null;
  language?: string | null;
  pageCount?: number | null; // int32
  publishedDate?: string | null;
}

/** Where a proposed value comes from. `AI` values were written by a language model and always need review. */
export type AiFixFieldOrigin = 'LOOKUP' | 'AI';

/** What the reviewer needs next to the proposed book. All fields are absent when talking to an older server. */
export interface AiFixReview {
  /** Fields the proposal changed (title, cover, description, isbn, authors), with their origin. Others are unchanged. */
  fieldOrigins?: Record<string, AiFixFieldOrigin>;
  /** Where each value copied from a catalog came from, for example `Google Books (vol1)`. */
  fieldSources?: Record<string, string>;
  /** Mandatory fields that are still missing after the proposal (title, cover, description, isbn, authors). */
  stillMissing?: string[];
  /** Rejected values, and fields that are deliberately not proposed (with the reason). */
  warnings?: string[];
}

// Success response (HTTP 200)
export interface AiFixSuccessResponse extends AiFixReview {
  fixedBook: AiFixedBook;
}

// Failure response (HTTP 404/422/429/500)
export interface AiFixFailureResponse {
  failureType: 'NOT_FOUND_ERROR' | 'NO_PROPOSAL' | 'QUOTA_EXCEEDED' | 'EXTERNAL_ERROR' | string;
  /** Set when a usage limit was reached: seconds until another request is let through. */
  retryAfterSeconds?: number | null;
  error: string;
}

// Polymorphic union for convenience
export type AiFixResponse = AiFixSuccessResponse | AiFixFailureResponse;
