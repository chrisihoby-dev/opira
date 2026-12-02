import {inject, Injectable} from '@angular/core';
import {HttpClient, HttpErrorResponse, HttpParams} from '@angular/common/http';
import {Observable, of, throwError} from 'rxjs';
import {
  BookSearchErrorDto,
  BookSearchQuery,
  BookSearchResponse,
  ErroneousBookQuery,
  ErroneousBookSearchResponse,
} from './dtos/book-search/book-search.dto';
import {RequestOptions} from './dtos/common/api-response.dto';
import {catchError} from 'rxjs/operators';
import {environment} from '../../environments/environment';

@Injectable({providedIn: 'root'})
export class BookSearchService {
  private readonly http = inject(HttpClient);

  private readonly baseUrl = environment.apiBaseUrl;

  /** GET /search/books
   * Query params: searchTerm, page, pageSize, source, language / category / author (repeated), yearFrom, yearTo, facets
   */
  searchBooks(
    query: BookSearchQuery = {},
    options: RequestOptions = {},
  ): Observable<BookSearchResponse | BookSearchErrorDto> {
    return this.performSearch<BookSearchResponse>(
      '/search/books',
      query.searchTerm,
      query.page,
      query.pageSize,
      query.source,
      options,
      this.facetedFilterParams(query),
    );
  }

  /** GET /search/erroneous-books
   * Query params: searchTerm, page, pageSize, source, missing (repeated), present (repeated), afterId
   */
  searchErroneousBooks(
    query: ErroneousBookQuery = {},
    options: RequestOptions = {},
  ): Observable<ErroneousBookSearchResponse | BookSearchErrorDto> {
    return this.performSearch<ErroneousBookSearchResponse>(
      '/search/erroneous-books',
      query.searchTerm,
      query.page,
      query.pageSize,
      query.source,
      options,
      this.erroneousFilterParams(query),
    );
  }

  /** The filters and the facets request of the book search. A repeatable one is sent once for each value. */
  private facetedFilterParams(query: BookSearchQuery): HttpParams {
    let params = new HttpParams();
    for (const language of query.languages ?? []) {
      params = params.append('language', language);
    }
    for (const category of query.categories ?? []) {
      params = params.append('category', category);
    }
    for (const author of query.authors ?? []) {
      params = params.append('author', author);
    }
    if (query.yearFrom != null) {
      params = params.set('yearFrom', String(query.yearFrom));
    }
    if (query.yearTo != null) {
      params = params.set('yearTo', String(query.yearTo));
    }
    if (query.facets) {
      params = params.set('facets', 'true');
    }
    return params;
  }

  /** The parameters only the erroneous list knows. A repeatable one is sent once for each value. */
  private erroneousFilterParams(query: ErroneousBookQuery): HttpParams {
    let params = new HttpParams();
    for (const field of query.missing ?? []) {
      params = params.append('missing', field);
    }
    for (const field of query.present ?? []) {
      params = params.append('present', field);
    }
    if (query.afterId) {
      params = params.set('afterId', query.afterId);
    }
    return params;
  }

  private performSearch<T>(
    endpoint: string,
    searchTerm?: string,
    page?: number,
    pageSize?: number,
    source?: string,
    options: RequestOptions = {},
    extraParams: HttpParams = new HttpParams(),
  ): Observable<T | BookSearchErrorDto> {
    const url = `${this.baseUrl}${endpoint}`;

    let params = extraParams;
    if (searchTerm != null && searchTerm !== '') {
      params = params.set('searchTerm', searchTerm);
    }
    if (page != null) {
      params = params.set('page', String(page));
    }
    if (pageSize != null) {
      params = params.set('pageSize', String(pageSize));
    }
    if (source != null && source !== '') {
      params = params.set('source', source);
    }

    return this.http
      .get<T>(url, {
        params,
        headers: options.headers,
      })
      .pipe(
        catchError((err: HttpErrorResponse) => {
          if (err.status === 500) {
            return of(err.error as BookSearchErrorDto);
          }
          return throwError(() => err);
        }),
      );
  }
}
