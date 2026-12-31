import {inject, Injectable, signal} from '@angular/core';
import {HttpClient, HttpErrorResponse, HttpParams} from '@angular/common/http';
import {Observable, of, throwError} from 'rxjs';
import {catchError, tap} from 'rxjs/operators';
import {ApiError, ApiFieldError, RequestOptions} from './dtos/common/api-response.dto';
import {AdminUpdateUserPayload, UpdateProfilePayload, UserDto} from './dtos/users/user.dto';
import {environment} from '../../environments/environment';
import {UserSearchErrorDto, UserSearchPagedResponse} from './dtos/users/user-search.dto';
import {EmailConflictDto, ProfileRepairResponse} from './dtos/users/profile-repair.dto';

@Injectable({ providedIn: 'root' })
export class UsersService {
  private readonly http = inject(HttpClient);

  private readonly baseUrl = environment.apiBaseUrl;

  private readonly currentUserProfileSignal = signal<UserDto | null>(null);
  readonly currentUserProfile = this.currentUserProfileSignal.asReadonly();

  setCurrentUserProfile(profile: UserDto | null): void {
    this.currentUserProfileSignal.set(profile);
  }

  loadCurrentUserProfile(email: string): Observable<UserDto | ApiError> {
    return this.getUserByEmail(email).pipe(
      tap((res) => {
        if (res && 'userId' in res) {
          this.currentUserProfileSignal.set(res as UserDto);
        }
      }),
    );
  }

  /** GET /users/by-id/{userId} */
  getUserById(userId: string, options: RequestOptions = {}): Observable<UserDto | ApiError> {
    const url = `${this.baseUrl}/users/by-id/${encodeURIComponent(userId)}`;
    return this.http
      .get<UserDto>(url, {headers: options.headers})
      .pipe(catchError(this.handleApiError));
  }

  /** GET /users/by-username/{username} */
  getUserByUsername(
    username: string,
    options: RequestOptions = {},
  ): Observable<UserDto | ApiError> {
    const url = `${this.baseUrl}/users/by-username/${encodeURIComponent(username)}`;
    return this.http
      .get<UserDto>(url, {headers: options.headers})
      .pipe(catchError(this.handleApiError));
  }

  /** GET /users/by-email/{email} */
  getUserByEmail(email: string, options: RequestOptions = {}): Observable<UserDto | ApiError> {
    const url = `${this.baseUrl}/users/by-email/${encodeURIComponent(email)}`;
    return this.http
      .get<UserDto>(url, {headers: options.headers})
      .pipe(catchError(this.handleApiError));
  }

  /** PUT /users/update */
  updateUserProfile(
    payload: UpdateProfilePayload,
    options: RequestOptions = {},
  ): Observable<UserDto | ApiFieldError | ApiError> {
    const url = `${this.baseUrl}/users/update`;
    return this.http
      .put<UserDto>(url, payload, {headers: options.headers})
      .pipe(catchError(this.handleApiError));
  }

  /** PUT /admin/users/{userId} */
  adminUpdateUser(
    userId: string,
    payload: AdminUpdateUserPayload,
    options: RequestOptions = {},
  ): Observable<UserDto | ApiFieldError | ApiError> {
    const url = `${this.baseUrl}/admin/users/${encodeURIComponent(userId)}`;
    return this.http
      .put<UserDto>(url, payload, {headers: options.headers})
      .pipe(catchError(this.handleApiError));
  }

  /** POST /admin/users/repair */
  repairProfiles(): Observable<ProfileRepairResponse | ApiError> {
    return this.http
      .post<ProfileRepairResponse>(`${this.baseUrl}/admin/users/repair`, null)
      .pipe(catchError(this.handleApiError));
  }

  /** GET /admin/users/conflicts */
  getEmailConflicts(): Observable<EmailConflictDto[]> {
    return this.http.get<EmailConflictDto[]>(`${this.baseUrl}/admin/users/conflicts`);
  }

  /** GET /users/search */
  searchUsers(
    term: string,
    page: number,
    size: number,
    options: RequestOptions = {},
  ): Observable<UserSearchPagedResponse | UserSearchErrorDto> {
    const url = `${this.baseUrl}/users/search`;
    let params = new HttpParams().set('page', page.toString()).set('size', size.toString());

    if (term) {
      params = params.set('term', term);
    }

    return this.http
      .get<UserSearchPagedResponse>(url, {
        headers: options.headers,
        params,
      })
      .pipe(
        catchError((err: HttpErrorResponse) => {
          if (err.error && (err.error as UserSearchErrorDto).message) {
            return of(err.error as UserSearchErrorDto);
          }
          return throwError(() => err);
        }),
      );
  }

  // Helper method to safely parse common API errors
  private readonly handleApiError = (
    err: HttpErrorResponse,
  ): Observable<ApiFieldError | ApiError> => {
    if (err.error && typeof err.error === 'object' && 'code' in err.error) {
      // Returns ApiFieldError or ApiError depending on the shape from backend
      return of(err.error as ApiFieldError | ApiError);
    }
    // If it's a completely unhandled network error, rethrow
    return throwError(() => err);
  };
}
