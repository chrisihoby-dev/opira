import {inject, Injectable} from '@angular/core';
import {HttpClient} from '@angular/common/http';
import {firstValueFrom, from, Observable} from 'rxjs';
import {ApiSignupSuccess, ApiSuccess, RegistrationPayload, RequestOptions} from './dtos/common/api-response.dto';
import {environment} from '../../environments/environment';
import {SupabaseService} from './supabase.service';

@Injectable({ providedIn: 'root' })
export class AuthenticationService {
  private readonly baseUrl = environment.apiBaseUrl;
  private readonly supabase = inject(SupabaseService);
  private readonly http = inject(HttpClient);

  /** GET /auth/mail-check/{email} */
  checkMailExists(mail: string, options: RequestOptions = {}): Observable<ApiSuccess> {
    const url = `${this.baseUrl}/auth/mail-check/${encodeURIComponent(mail)}`;
    return this.http.get<ApiSuccess>(url, { headers: options.headers });
  }

  /** GET /auth/username-check/{username} */
  checkUsernameExists(username: string, options: RequestOptions = {}): Observable<ApiSuccess> {
    const url = `${this.baseUrl}/auth/username-check/${encodeURIComponent(username)}`;
    return this.http.get<ApiSuccess>(url, { headers: options.headers });
  }

  /** POST /auth/signup */
  signUp(email: string, password: string, username?: string): Observable<ApiSignupSuccess> {
    const payload: RegistrationPayload = {
      email,
      password,
      username: username ?? null,
      userId: null,
      roles: ['user'], // Default role
    };
    const url = `${this.baseUrl}/auth/signup`;
    return this.http.post<ApiSignupSuccess>(url, payload);
  }

  signInWithProvider(
    provider: 'google' | 'github' | 'gitlab' | 'bitbucket' | 'azure' | 'facebook' | 'apple',
    redirectTo?: string,
  ): Observable<unknown> {
    const callbackUrl = redirectTo ?? `${globalThis.location?.origin || ''}/home`;
    return from(this.supabase.signInWithProvider(provider, callbackUrl));
  }

  /** POST /auth/logout */
  logout(options: RequestOptions = {}): Observable<ApiSuccess> {
    const url = `${this.baseUrl}/auth/logout`;
    return this.http.post<ApiSuccess>(url, {}, { headers: options.headers });
  }

  /**
   * Logs out the user by revoking the active JWT on the backend first,
   * then signing out of Supabase locally.
   */
  async signOut(): Promise<void> {
    try {
      if (this.supabase.session()?.access_token) {
        await firstValueFrom(this.logout());
      }
    } catch (error) {
      console.warn('Backend logout failed or token already revoked:', error);
    } finally {
      await this.supabase.signOut();
    }
  }
}

