import {TestBed} from '@angular/core/testing';
import {provideHttpClient} from '@angular/common/http';
import {HttpTestingController, provideHttpClientTesting} from '@angular/common/http/testing';
import {signal} from '@angular/core';
import {Session} from '@supabase/supabase-js';
import {AuthenticationService} from './authentication.service';
import {SupabaseService} from './supabase.service';
import {environment} from '../../environments/environment';

describe('AuthenticationService', () => {
  let service: AuthenticationService;
  let httpMock: HttpTestingController;
  let mockSessionSignal: ReturnType<typeof signal<Session | null>>;
  let mockSupabase: {
    session: ReturnType<typeof signal<Session | null>>;
    signOut: ReturnType<typeof vi.fn>;
    signInWithProvider: ReturnType<typeof vi.fn>;
  };

  beforeEach(() => {
    mockSessionSignal = signal<Session | null>({
      access_token: 'test-token',
    } as Session);

    mockSupabase = {
      session: mockSessionSignal,
      signOut: vi.fn().mockResolvedValue(undefined),
      signInWithProvider: vi.fn(),
    };

    TestBed.configureTestingModule({
      providers: [
        AuthenticationService,
        provideHttpClient(),
        provideHttpClientTesting(),
        {provide: SupabaseService, useValue: mockSupabase},
      ],
    });

    service = TestBed.inject(AuthenticationService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('should be created', () => {
    expect(service).toBeTruthy();
  });

  describe('logout', () => {
    it('should send POST request to /auth/logout', () => {
      const mockResponse = {successMessage: 'Logged out successfully'};

      service.logout().subscribe((res) => {
        expect(res).toEqual(mockResponse);
      });

      const req = httpMock.expectOne(`${environment.apiBaseUrl}/auth/logout`);
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual({});
      req.flush(mockResponse);
    });
  });

  describe('signOut', () => {
    it('should call logout and supabase.signOut when access_token is present', async () => {
      const signOutPromise = service.signOut();

      const req = httpMock.expectOne(`${environment.apiBaseUrl}/auth/logout`);
      expect(req.request.method).toBe('POST');
      req.flush({successMessage: 'Logged out successfully'});

      await signOutPromise;

      expect(mockSupabase.signOut).toHaveBeenCalledTimes(1);
    });

    it('should still call supabase.signOut if backend logout fails', async () => {
      const signOutPromise = service.signOut();

      const req = httpMock.expectOne(`${environment.apiBaseUrl}/auth/logout`);
      expect(req.request.method).toBe('POST');
      req.flush({code: 400, errorMessages: ['Token invalid']}, {status: 400, statusText: 'Bad Request'});

      await signOutPromise;

      expect(mockSupabase.signOut).toHaveBeenCalledTimes(1);
    });

    it('should not call backend logout if no access_token exists', async () => {
      mockSessionSignal.set(null);

      await service.signOut();

      httpMock.expectNone(`${environment.apiBaseUrl}/auth/logout`);
      expect(mockSupabase.signOut).toHaveBeenCalledTimes(1);
    });
  });

  describe('signInWithProvider', () => {
    it('should delegate to supabase.signInWithProvider with default callback url', () => {
      mockSupabase.signInWithProvider.mockResolvedValue({
        data: {provider: 'google', url: 'https://accounts.google.com'},
        error: null,
      });

      service.signInWithProvider('google').subscribe((res) => {
        expect(res).toEqual({
          data: {provider: 'google', url: 'https://accounts.google.com'},
          error: null,
        });
      });

      expect(mockSupabase.signInWithProvider).toHaveBeenCalledWith(
        'google',
        expect.stringContaining('/home'),
      );
    });
  });
});
