import {HttpClient, provideHttpClient, withInterceptors} from '@angular/common/http';
import {HttpTestingController, provideHttpClientTesting} from '@angular/common/http/testing';
import {TestBed} from '@angular/core/testing';
import {environment} from '../../environments/environment';
import {SupabaseService} from '../services/supabase.service';
import {authInterceptor} from './auth.interceptor';

describe('authInterceptor', () => {
  let http: HttpTestingController;

  /** The Authorization header that leaves with a GET of [url] while the session token is [token]. */
  function headerSentTo(url: string, token: string | null, headers: Record<string, string> = {}): string | null {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        {provide: SupabaseService, useValue: {session: () => (token ? {access_token: token} : null)}},
      ],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(HttpClient).get(url, {headers}).subscribe();
    const {request} = http.expectOne(url);
    return request.headers.get('Authorization');
  }

  afterEach(() => http.verify());

  it.each([
    ['the book API', () => `${environment.apiBaseUrl}/users/search`],
    ['the collection service', () => `${environment.scrapperApiBaseUrl}/collection/sessions`],
  ])('adds the session token to a request to %s', (_name, url) => {
    expect(headerSentTo(url(), 'the-token')).toBe('Bearer the-token');
  });

  it.each([
    ['another site', () => 'https://covers.example.org/api/cover.jpg'],
    ['another site whose address starts like ours', () => `${new URL(environment.apiBaseUrl).origin}.example.org/api/x`],
    ['another path of our own site', () => `${environment.apiBaseUrl}-docs/x`],
  ])('never sends the token to %s', (_name, url) => {
    expect(headerSentTo(url(), 'the-token')).toBeNull();
  });

  it('sends no header when nobody is signed in', () => {
    expect(headerSentTo(`${environment.apiBaseUrl}/search/books`, null)).toBeNull();
  });

  it('keeps an Authorization header the caller set', () => {
    const sent = headerSentTo(`${environment.apiBaseUrl}/x`, 'the-token', {Authorization: 'Bearer other'});
    expect(sent).toBe('Bearer other');
  });
});
