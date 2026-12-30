import {TestBed} from '@angular/core/testing';
import {provideRouter, Router} from '@angular/router';
import {provideHttpClient} from '@angular/common/http';
import {provideHttpClientTesting} from '@angular/common/http/testing';
import {AuthApiError} from '@supabase/supabase-js';
import {of, throwError} from 'rxjs';
import {LoginComponent} from './login.component';
import {SupabaseService} from '../../services/supabase.service';
import {AuthenticationService} from '../../services/authentication.service';
import {environment} from '../../../environments/environment';

describe('LoginComponent', () => {
  let mockSupabase: {
    signIn: ReturnType<typeof vi.fn>;
    resendConfirmation: ReturnType<typeof vi.fn>;
    session: ReturnType<typeof vi.fn>;
    user: ReturnType<typeof vi.fn>;
  };
  let mockAuthService: {
    signInWithProvider: ReturnType<typeof vi.fn>;
    signUp: ReturnType<typeof vi.fn>;
    logout: ReturnType<typeof vi.fn>;
    signOut: ReturnType<typeof vi.fn>;
  };
  let router: Router;

  beforeEach(async () => {
    mockSupabase = {
      signIn: vi.fn(),
      resendConfirmation: vi.fn(),
      session: vi.fn(() => null),
      user: vi.fn(() => null),
    };

    mockAuthService = {
      signInWithProvider: vi.fn().mockReturnValue(of({provider: 'google', url: 'https://accounts.google.com'})),
      signUp: vi.fn(),
      logout: vi.fn(),
      signOut: vi.fn(),
    };

    await TestBed.configureTestingModule({
      imports: [LoginComponent],
      providers: [
        {provide: SupabaseService, useValue: mockSupabase},
        {provide: AuthenticationService, useValue: mockAuthService},
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    }).compileComponents();

    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigateByUrl').mockImplementation(async () => true);
  });

  it('should create', () => {
    const fixture = TestBed.createComponent(LoginComponent);
    const component = fixture.componentInstance;
    expect(component).toBeTruthy();
  });

  it('should update form and model when input changes', () => {
    const fixture = TestBed.createComponent(LoginComponent);
    fixture.detectChanges();
    const component = fixture.componentInstance;

    const emailInput = fixture.nativeElement.querySelector('#email') as HTMLInputElement;
    const passwordInput = fixture.nativeElement.querySelector('#password') as HTMLInputElement;

    emailInput.value = 'test@example.com';
    emailInput.dispatchEvent(new Event('input'));
    passwordInput.value = 'password123';
    passwordInput.dispatchEvent(new Event('input'));

    fixture.detectChanges();

    expect(component.loginModel().email).toBe('test@example.com');
  });

  it('should initiate signInWithGoogle via authService', async () => {
    const fixture = TestBed.createComponent(LoginComponent);
    const component = fixture.componentInstance;

    await component.signInWithGoogle();

    expect(mockAuthService.signInWithProvider).toHaveBeenCalledWith('google');
  });

  it('should handle signInWithGoogle failure gracefully', async () => {
    mockAuthService.signInWithProvider.mockReturnValue(throwError(() => new Error('Popup closed')));
    const fixture = TestBed.createComponent(LoginComponent);
    const component = fixture.componentInstance;

    await component.signInWithGoogle();

    expect(component.errorMsg()).toBe('Popup closed');
    expect(component.oauthLoading()).toBeNull();
  });

  describe('an account whose email is not confirmed', () => {
    async function signIn(refusal: Error) {
      mockSupabase.signIn.mockRejectedValue(refusal);
      const fixture = TestBed.createComponent(LoginComponent);
      fixture.componentInstance.loginModel.set({email: 'reader@example.org', password: 'secret123'});
      await fixture.componentInstance.onSubmit();
      fixture.detectChanges();
      const page = fixture.nativeElement as HTMLElement;
      return {fixture, page, resend: () => page.querySelector<HTMLButtonElement>('.link-btn')};
    }
    const notConfirmed = new AuthApiError('Email not confirmed', 400, 'email_not_confirmed');
    const text = (page: HTMLElement, role: string) =>
      page.querySelector(`[role="${role}"]`)?.textContent?.replace(/\s+/g, ' ').trim();

    afterEach(() => {
      environment.mailCatcherUrl = '';
    });

    it('is told so and can have the link sent again', async () => {
      mockSupabase.resendConfirmation.mockResolvedValue(undefined);
      const {fixture, page, resend} = await signIn(notConfirmed);
      expect(text(page, 'alert')).toBe('Your email is not confirmed yet. Open the link we sent you, then sign in.');

      resend()?.click();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(mockSupabase.resendConfirmation).toHaveBeenCalledWith('reader@example.org');
      expect(text(page, 'status')).toBe('We sent a new link to reader@example.org.');
      expect(page.querySelector('[role="alert"]')).toBeNull();
      expect(resend()).toBeNull();
    });

    it('is sent to the mails the stack keeps, not to an inbox they never reach', async () => {
      environment.mailCatcherUrl = 'http://localhost:8025';
      mockSupabase.resendConfirmation.mockResolvedValue(undefined);
      const {fixture, page, resend} = await signIn(notConfirmed);
      expect(text(page, 'alert')).toBe(
        'Your email is not confirmed yet. This is a local demo: open http://localhost:8025 to find the link, then sign in.',
      );
      expect(page.querySelector('[role="alert"] a')?.getAttribute('href')).toBe('http://localhost:8025');

      resend()?.click();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(text(page, 'status')).toBe('The new link for reader@example.org is at http://localhost:8025.');
      expect(page.querySelector('[role="status"] a')?.getAttribute('href')).toBe('http://localhost:8025');
    });

    it('hears nothing about the kept mails when the sign-in is refused for another reason', async () => {
      environment.mailCatcherUrl = 'http://localhost:8025';
      const {page} = await signIn(new AuthApiError('Invalid login credentials', 400, 'invalid_credentials'));

      expect(text(page, 'alert')).toBe('Invalid login credentials');
    });

    it('sees why the link was not sent, and can try again', async () => {
      mockSupabase.resendConfirmation.mockRejectedValue(new Error('You can only request this after 59 seconds.'));
      const {fixture, page, resend} = await signIn(notConfirmed);

      resend()?.click();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(page.querySelector('[role="alert"]')?.textContent).toContain('59 seconds');
      expect(resend()).toBeTruthy();
    });

    it('is not offered the link for any other refusal', async () => {
      const {page, resend} = await signIn(new AuthApiError('Invalid login credentials', 400, 'invalid_credentials'));

      expect(page.querySelector('[role="alert"]')?.textContent).toContain('Invalid login credentials');
      expect(resend()).toBeNull();
    });
  });

  describe('Google sign-in button', () => {
    afterEach(() => {
      environment.googleSignInEnabled = true;
    });

    it('is offered by default, as the only provider', () => {
      const fixture = TestBed.createComponent(LoginComponent);
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelector('.oauth-btn.google')).toBeTruthy();
      expect(fixture.nativeElement.querySelectorAll('.oauth-btn').length).toBe(1);
    });

    it('is not offered when the auth server has no Google provider, so a visitor never meets a button that only fails', () => {
      environment.googleSignInEnabled = false;
      const fixture = TestBed.createComponent(LoginComponent);
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelectorAll('.oauth-btn').length).toBe(0);
      expect(fixture.nativeElement.querySelector('.hr')).toBeNull();
      expect(fixture.nativeElement.querySelector('#email')).toBeTruthy();
    });
  });

  it('has one main heading, and offers nothing it cannot do', () => {
    const fixture = TestBed.createComponent(LoginComponent);
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;

    expect(Array.from(page.querySelectorAll('h1')).map((h1) => h1.textContent)).toEqual(['Sign in']);
    expect(page.querySelector('button[type="submit"]')?.textContent?.trim()).toBe('Sign in');
    expect(page.querySelector('input[type="checkbox"]')).toBeNull();
    expect(page.textContent).not.toMatch(/forgot|reset/i);
  });

  it('names the eye button after what it does', () => {
    const fixture = TestBed.createComponent(LoginComponent);
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;
    const eye = page.querySelector<HTMLButtonElement>('.icon-btn');

    expect(eye?.getAttribute('aria-label')).toBe('Show password');
    eye?.click();
    fixture.detectChanges();
    expect(eye?.getAttribute('aria-label')).toBe('Hide password');
    expect(page.querySelector('#password')?.getAttribute('type')).toBe('text');
  });
});
