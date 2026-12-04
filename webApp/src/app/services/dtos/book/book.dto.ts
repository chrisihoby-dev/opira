export interface BaseBookDto {
  id: string;
  title: string;
  cover: string;
  /** The source's own cover link when `cover` is a copy on the stack's storage: loaded when the copy fails. */
  originalCover?: string | null;
  authors: string[];
  categories: string[];
  description?: string | null;
  /** True when the description was written by a language model and has not been verified. Absent means false. */
  descriptionAiWritten?: boolean;
  isbn?: string | null;
  language?: string | null;
  pageCount?: number | null;
  price?: number | null;
  publishedDate?: string | null;
  downloadLinks?: Record<string, string> | null;
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface ScrapedBookDto extends BaseBookDto {
  type: 'scrapedBookDto';
  detailUrl: string;
}

export interface ApiBookDto extends BaseBookDto {
  type: 'apiBookDto';
  previewLink?: string | null;
}

export type BookDto = ScrapedBookDto | ApiBookDto;
