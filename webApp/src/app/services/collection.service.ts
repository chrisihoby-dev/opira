import {inject, Injectable} from '@angular/core';
import {HttpClient, HttpParams} from '@angular/common/http';
import {Observable} from 'rxjs';
import {environment} from '../../environments/environment';
import {RequestOptions} from './dtos/common/api-response.dto';
import {ScrapItemInfoDTO} from './dtos/scrapper/scrapper.dto';
import {
  BooksCollectionRequest,
  CollectionSessionResponse,
  CollectionSessionsPagedResponse,
  ResumeSessionRequest,
  UrlsToCollectRequest,
} from './dtos/scrapper/collection.dto';

@Injectable({
  providedIn: 'root',
})
export class CollectionService {
  private readonly baseUrl = environment.scrapperApiBaseUrl;
  private readonly http = inject(HttpClient);

  /**
   * POST /collection/urls
   * Launch the collection process for a list of provided URLs and return the results immediately.
   */
  collectUrls(
    payload: UrlsToCollectRequest,
    options: RequestOptions = {},
  ): Observable<ScrapItemInfoDTO[]> {
    const url = `${this.baseUrl}/collection/urls`;
    return this.http.post<ScrapItemInfoDTO[]>(url, payload, {
      headers: options.headers,
    });
  }

  /**
   * POST /collection/session/start
   * Creates a stateful data collection session and returns the session ID immediately.
   */
  startSession(
    payload: BooksCollectionRequest,
    options: RequestOptions = {},
  ): Observable<Record<string, string>> {
    const url = `${this.baseUrl}/collection/session/start`;
    return this.http.post<Record<string, string>>(url, payload, {
      headers: options.headers,
    });
  }

  /**
   * POST /collection/session/{sessionId}/pause
   * Pause active details scraping loop for the session.
   */
  pauseSession(
    sessionId: string,
    options: RequestOptions = {},
  ): Observable<Record<string, string>> {
    const url = `${this.baseUrl}/collection/session/${encodeURIComponent(sessionId)}/pause`;
    return this.http.post<Record<string, string>>(url, null, {
      headers: options.headers,
    });
  }

  /**
   * POST /collection/session/{sessionId}/resume
   * Resume details collection loop for the session.
   */
  resumeSession(
    sessionId: string,
    payload?: ResumeSessionRequest,
    options: RequestOptions = {},
  ): Observable<Record<string, string>> {
    const url = `${this.baseUrl}/collection/session/${encodeURIComponent(sessionId)}/resume`;
    return this.http.post<Record<string, string>>(url, payload || null, {
      headers: options.headers,
    });
  }

  /**
   * GET /collection/session/{sessionId}
   * Retrieve session statistics and current status.
   */
  getSession(
    sessionId: string,
    options: RequestOptions = {},
  ): Observable<CollectionSessionResponse> {
    const url = `${this.baseUrl}/collection/session/${encodeURIComponent(sessionId)}`;
    return this.http.get<CollectionSessionResponse>(url, {
      headers: options.headers,
    });
  }

  /**
   * GET /collection/sessions
   * Retrieve collection sessions with optional pagination and filters.
   */
  getSessions(
    params: {
      page?: number;
      pageSize?: number;
      status?: string;
      type?: string;
      dataSource?: string;
      startDate?: string;
      endDate?: string;
    } = {},
    options: RequestOptions = {},
  ): Observable<CollectionSessionsPagedResponse> {
    const url = `${this.baseUrl}/collection/sessions`;
    let httpParams = new HttpParams();
    if (params.page !== undefined) {
      httpParams = httpParams.set('page', params.page.toString());
    }
    if (params.pageSize !== undefined) {
      httpParams = httpParams.set('pageSize', params.pageSize.toString());
    }
    if (params.status) {
      httpParams = httpParams.set('status', params.status);
    }
    if (params.type) {
      httpParams = httpParams.set('type', params.type);
    }
    if (params.dataSource) {
      httpParams = httpParams.set('dataSource', params.dataSource);
    }
    if (params.startDate) {
      httpParams = httpParams.set('startDate', params.startDate);
    }
    if (params.endDate) {
      httpParams = httpParams.set('endDate', params.endDate);
    }

    return this.http.get<CollectionSessionsPagedResponse>(url, {
      headers: options.headers,
      params: httpParams,
    });
  }
}
