import {HttpInterceptorFn} from '@angular/common/http';
import {inject} from '@angular/core';
import {SupabaseService} from '../services/supabase.service';
import {environment} from '../../environments/environment';
import {isTrustedApiUrl} from '../utils/security.utils';

/**
 * Automatically injects the Supabase access token (JWT) into all
 * HTTP requests targeting our backend APIs (main API and scrapper API),
 * verifying exact origin and path boundaries to prevent token leakage.
 */
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const supabase = inject(SupabaseService);
  const session = supabase.session();
  const token = session?.access_token;

  const isTrustedBackend = isTrustedApiUrl(req.url, [
    environment.apiBaseUrl,
    environment.scrapperApiBaseUrl,
  ]);

  if (isTrustedBackend && token && !req.headers.has('Authorization')) {
    const authReq = req.clone({
      setHeaders: {
        Authorization: `Bearer ${token}`,
      },
    });
    return next(authReq);
  }

  return next(req);
};
