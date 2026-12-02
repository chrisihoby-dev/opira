import {inject, Injectable} from '@angular/core';
import {HttpClient, HttpErrorResponse} from '@angular/common/http';
import {Observable, of, throwError} from 'rxjs';
import {catchError} from 'rxjs/operators';
import {
  AiFixFailureResponse,
  AiFixResponse,
  AiFixSuccessResponse,
  BookErrorRequest,
} from './dtos/book-errors/book-errors.dto';
import {RequestOptions} from './dtos/common/api-response.dto';
import {environment} from '../../environments/environment';

@Injectable({providedIn: 'root'})
export class BookErrorsService {
  private readonly http = inject(HttpClient);

  private readonly baseUrl = environment.apiBaseUrl;

  /**
   * POST /books/errors/fix
   * Fix book errors by sending the erroneous book details and detected issues.
   *
   * Responses per OpenAPI (src/assets/scrapper-app-api.json):
   * - 200: AiFixSuccessResponse { fixedBook, fieldOrigins?, stillMissing?, warnings? } → emits via next
   * - 400/404/422/429/500: AiFixFailureResponse { failureType, error } → mapped and emitted via next (not error channel)
   */
  fixBookErrors(
    payload: BookErrorRequest,
    options: RequestOptions = {},
  ): Observable<AiFixResponse> {
    const url = `${this.baseUrl}/books/errors/ai-fix`;

    // Success (HTTP 200) yields AiFixSuccessResponse via next.
    // HTTP 400/404/422/429/500 are mapped to AiFixFailureResponse but still emitted via next (not error channel),
    // so consumers can handle both shapes uniformly.
    return this.http.post<AiFixSuccessResponse>(url, payload, {headers: options.headers}).pipe(
      catchError((err: HttpErrorResponse) => {
        if (err.status === 400 || err.status === 404 || err.status === 422 || err.status === 429 || err.status === 500) {
          return of(err.error as AiFixFailureResponse);
        }
        return throwError(() => err);
      }),
    );
  }

  // No type guards needed here: consumers receive a union where 200 is success and 4xx/5xx are mapped
  // to AiFixFailureResponse and emitted via next.
}
