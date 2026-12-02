import {TestBed} from '@angular/core/testing';
import {provideRouter, Router} from '@angular/router';
import {computed, signal, Signal} from '@angular/core';
import {Session} from '@supabase/supabase-js';
import {AuthCallbackComponent} from './auth-callback.component';
import {SupabaseService} from '../../services/supabase.service';

describe('AuthCallbackComponent', () => {
  let sessionSignal: ReturnType<typeof signal<Session | null | undefined>>;
  let mockSupabase: {
    session: ReturnType<typeof signal<Session | null | undefined>>;
    isAuthenticated: Signal<boolean>;
  };
  let router: Router;

  beforeEach(async () => {
    sessionSignal = signal<Session | null | undefined>(undefined);
    mockSupabase = {
      session: sessionSignal,
      isAuthenticated: computed(() => !!sessionSignal()),
    };

    await TestBed.configureTestingModule({
      imports: [AuthCallbackComponent],
      providers: [
        {provide: SupabaseService, useValue: mockSupabase},
        provideRouter([]),
      ],
    }).compileComponents();

    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockImplementation(async () => true);
    vi.spyOn(router, 'navigateByUrl').mockImplementation(async () => true);
  });

  it('should create', () => {
    const fixture = TestBed.createComponent(AuthCallbackComponent);
    const component = fixture.componentInstance;
    expect(component).toBeTruthy();
  });

  it('should redirect to /home when session resolves to active session', () => {
    const fixture = TestBed.createComponent(AuthCallbackComponent);
    fixture.detectChanges();

    sessionSignal.set({access_token: 'valid-token'} as Session);
    fixture.detectChanges();

    expect(router.navigateByUrl).toHaveBeenCalledWith('/home', {replaceUrl: true});
  });

  it('should redirect to /login if timeout occurs without session', () => {
    vi.useFakeTimers();
    const fixture = TestBed.createComponent(AuthCallbackComponent);
    fixture.detectChanges();

    vi.advanceTimersByTime(5000);

    expect(router.navigate).toHaveBeenCalledWith(['/login'], {
      queryParams: {oauthError: 'Could not establish session. Please try again.'},
      replaceUrl: true,
    });
    vi.useRealTimers();
  });
});
