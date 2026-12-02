import {inject, Injectable} from '@angular/core';
import {HttpClient, HttpErrorResponse} from '@angular/common/http';
import {Observable, of, throwError} from 'rxjs';
import {catchError} from 'rxjs/operators';
import {RequestOptions} from './dtos/common/api-response.dto';
import {
  BookInfosRequest,
  BookRegisterFailureResponse,
  BookRegisterResponse,
} from './dtos/book-registration/book-registration.dto';
import {environment} from '../../environments/environment';

@Injectable({providedIn: 'root'})
export class BookRegistrationService {
  private readonly http = inject(HttpClient);

  private readonly baseUrl = environment.apiBaseUrl;

  /**
   * POST /books/register
   * Validate and register a single book.
   *
   * Responses per OpenAPI (src/assets/scrapper-app-api.json):
   * - 200: string success message
   * - 400: BookResponse.Failure { type, errors[] }
   * - 500: BookResponse.Failure { type, errors[] }
   *
   * The returned Observable emits either a success or a failure response (polymorphic union).
   */
  registerBook(
    payload: BookInfosRequest,
    options: RequestOptions = {},
  ): Observable<BookRegisterResponse> {
    const url = `${this.baseUrl}/books/register`;

    return (
      this.http
        // Use text responseType to correctly handle plain string bodies regardless of server content-type
        .post(url, payload, {
          headers: options.headers,
          responseType: 'text',
        })
        .pipe(
          // On success we get a string message
          // On error we map only 400/500 to the typed failure body (parsing when necessary)
          catchError((err: HttpErrorResponse) => {
            if (err.status === 400 || err.status === 500) {
              let failure: unknown = err.error;
              if (typeof failure === 'string') {
                try {
                  failure = JSON.parse(failure);
                } catch {
                  // keep raw string if not JSON, wrap into a failure shape
                  failure = {type: 'ERROR', errors: [failure]};
                }
              }
              return of(failure as BookRegisterFailureResponse);
            }
            return throwError(() => err);
          }),
        ) as unknown as Observable<BookRegisterResponse>
    );
  }

  /** Type guards for consumers */
  isSuccess(res: BookRegisterResponse): res is string {
    return typeof res === 'string';
  }

  isFailure(res: BookRegisterResponse): res is BookRegisterFailureResponse {
    return (
      !!res && typeof res === 'object' && (res as BookRegisterFailureResponse).type !== undefined
    );
  }
}
