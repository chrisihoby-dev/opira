export interface BookInfosRequest {
  // required
  id: string;
  authors: string[]; // List<String>
  categories: string[]; // List<String>

  // optional
  title?: string | null;
  cover?: string | null;
  description?: string | null;
  isbn?: string | null;
  language?: string | null;
  pageCount?: number | null; // int32
  previewLink?: string | null;
  price?: number | null; // float
  publishedDate?: string | null; // ISO string
  publishedYear?: number | null; // int32
  /** Which of the fields a catalog (LOOKUP) or a language model (AI) supplied and the admin left as proposed. */
  fieldOrigins?: Record<string, 'LOOKUP' | 'AI'>;
  /** Where each of those values came from, for example `Google Books (vol1)`. */
  fieldSources?: Record<string, string>;
}

// Failure response (HTTP 400/500)
export interface BookRegisterFailureResponse {
  type: 'VALIDATION_ERROR' | 'EXTERNAL_ERROR' | string;
  errors: string[];
}

// Polymorphic union for convenience
export type BookRegisterResponse = string | BookRegisterFailureResponse;

/**
 * A stored cover (POST /books/covers, HTTP 200). `path` is served by the stack's own storage
 * (`/storage/v1/object/public/...`) from the web app's origin; the book is registered with it as its `cover`.
 */
export interface CoverUploadResponse {
  path: string;
}

/** The stored cover, or why it was refused: 400 (not an image), 413 (over 5 MB) or 500 (storage failure). */
export type CoverUploadResult = CoverUploadResponse | BookRegisterFailureResponse;

/** A source whose collected covers this stack copies into its own storage, with the terms that govern it. */
export interface CopiedCoverSource {
  /** The setting name, as written in `COVER_COPY_SOURCES` (for example `gutenberg`). */
  name: string;
  host: string;
  termsUrl: string;
}

/** GET /books/covers/copied-sources (admins only): empty when copying is off, as by default. */
export interface CopiedCoverSourcesResponse {
  sources: CopiedCoverSource[];
}
