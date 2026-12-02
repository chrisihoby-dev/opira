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
