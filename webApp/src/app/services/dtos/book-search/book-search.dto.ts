import {PaginatedResponse} from '../common/pagination.dto';

export interface BookSearchItemDto {
  id: string;
  source: string;
  title?: string | null;
  cover?: string | null;
  /** The source's own cover link when `cover` is a copy on the stack's storage: loaded when the copy fails. */
  originalCover?: string | null;
  categories: string[];
  isbn?: string | null;
  authors: string[];
  publishedDate?: string | null;
  pageCount?: number | null;
  downloadLinks?: Record<string, string> | null;
  /** ISO 639-1 code (for example `en`), already cleaned by the server; absent when the language is not known. */
  language?: string | null;
}

/** One value of a facet with the number of books that have it. */
export interface FacetBucketDto {
  /** What is sent back as the filter (a language code, a lower-cased category heading, an author name, a decade). */
  value: string;
  count: number;
  /** What to show; equal to `value` when the server has nothing better. */
  label: string;
}

/** The counts that narrow a search. Each ignores its own filter, so they show what choosing another value would give. */
export interface BookFacetsDto {
  languages: FacetBucketDto[];
  /** `value` is the first year of the decade (`1990`), `label` is `1990s`. Oldest first. */
  decades: FacetBucketDto[];
  categories: FacetBucketDto[];
  authors: FacetBucketDto[];
}

export interface BookSearchResponse extends PaginatedResponse<BookSearchItemDto> {
  /** Present when `facets=true` was asked and the server could compute them. */
  facets?: BookFacetsDto | null;
  /** Only when browsing without a search term; the page is numbered, so the web does not use it. */
  nextCursor?: string | null;
}

/** What `GET /search/books` can be asked. */
export interface BookSearchQuery {
  searchTerm?: string;
  page?: number;
  pageSize?: number;
  source?: string;
  /** Any of these languages (codes such as `en`). */
  languages?: string[];
  categories?: string[];
  authors?: string[];
  yearFrom?: number | null;
  yearTo?: number | null;
  /** Ask for the facet counts too. */
  facets?: boolean;
}

export interface BookErrorDetailDto {
  type: string;
  message: string;
}

export type ErroneousBookDto =
  | ValidationFailedDto
  | PageParsingErrorDto
  | InfrastructureErrorDto;

export interface ValidationFailedDto {
  type: 'ValidationFailedDto';
  id: string;
  source: string;
  title?: string | null;
  price?: number | null;
  cover?: string | null;
  categories: string[];
  description?: string | null;
  isbn?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
  authors: string[];
  publishedDate?: string | null;
  pageCount?: number | null;
  language?: string | null;
  previewLink?: string | null;
  detailUrl?: string | null;
  errors: BookErrorDetailDto[];
}

export interface PageParsingErrorDto {
  type: 'PageParsingErrorDto';
  id: string;
  source: string;
  title?: string | null;
  price?: number | null;
  cover?: string | null;
  categories: string[];
  description?: string | null;
  isbn?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
  authors: string[];
  publishedDate?: string | null;
  pageCount?: number | null;
  language?: string | null;
  previewLink?: string | null;
  detailUrl: string;
  errors: BookErrorDetailDto[];
}

export interface InfrastructureErrorDto {
  type: 'InfrastructureErrorDto';
  id: string;
  source: string;
  detailUrl: string;
  errors: BookErrorDetailDto[];
}

/** The mandatory fields a book can lack, as the API names them. */
export type MissingFieldKey = 'title' | 'cover' | 'description' | 'isbn' | 'authors';

/** What the erroneous list can be filtered by (the query of `GET /search/erroneous-books`). */
export interface ErroneousBookQuery {
  searchTerm?: string;
  page?: number;
  pageSize?: number;
  source?: string;
  /** The records that have all of these problems. */
  missing?: MissingFieldKey[];
  /** The records that do not have these problems (the field is there). */
  present?: MissingFieldKey[];
  /** Start after this listed record (its id) instead of at the beginning. */
  afterId?: string;
}

export interface ErroneousBookSearchItemDto {
  id: string;
  source: string;
  title?: string | null;
  cover?: string | null;
  categories?: string[];
  isbn?: string | null;
  authors?: string[];
  publishedDate?: string | null;
  pageCount?: number | null;
  detailUrl?: string | null;
  errors: BookErrorDetailDto[];
  /** The mandatory fields the record lacks, computed by the server from its errors. */
  missingFields?: MissingFieldKey[];
}

export type ErroneousBookSearchResponse = PaginatedResponse<ErroneousBookSearchItemDto>;

export interface BookSearchErrorDto {
  error: string;
  cause: string;
}
