export interface ScrapingProgress {
  success?: number;
  errors?: number;
}

export interface BooksScrapeRequest {
  url: string;
  allowParallel: boolean;
  searchText?: string | null;
}

export interface UrlsToScrapRequest {
  urls: string[];
}

export interface ScrapPageErrorDTO {
  error: string;
  pageUrl: string;
}

export interface ScrapProcessErrorDTO {
  error: string;
}

export interface ScrapedBookDTO {
  id: string;
  authors?: string[] | null;
  category?: string | null;
  cover?: string | null;
  description?: string | null;
  detailUrl?: string | null;
  isbn?: string | null;
  language?: string | null;
  pageCount?: number | null;
  price?: string | null;
  publishedDate?: string | null;
  title?: string | null;
}

export type ScrapItemInfoDTO = ScrapPageErrorDTO | ScrapProcessErrorDTO | ScrapedBookDTO;
