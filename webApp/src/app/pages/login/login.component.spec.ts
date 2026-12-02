import {TestBed} from '@angular/core/testing';
import {provideRouter, Router} from '@angular/router';
import {provideHttpClient} from '@angular/common/http';
import {provideHttpClientTesting} from '@angular/common/http/testing';
import {of, throwError} from 'rxjs';
import {LoginComponent} from './login.component';
import {SupabaseService} from '../../services/supabase.service';
import {AuthenticationService} from '../../services/authentication.service';
import {environment} from '../../../environments/environment';

describe('LoginComponent', () => {
  let mockSupabase: {
    signIn: ReturnType<typeof vi.fn>;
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

  it('should render Apple button as disabled with coming soon badge', () => {
    const fixture = TestBed.createComponent(LoginComponent);
    fixture.detectChanges();

    const appleBtn = fixture.nativeElement.querySelector('.oauth-btn.apple') as HTMLButtonElement;
    expect(appleBtn).toBeTruthy();
    expect(appleBtn.disabled).toBe(true);
    expect(appleBtn.textContent).toContain('Coming soon');
  });

  describe('Google sign-in button', () => {
    afterEach(() => {
      environment.googleSignInEnabled = true;
    });

    it('is offered by default', () => {
      const fixture = TestBed.createComponent(LoginComponent);
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelector('.oauth-btn.google')).toBeTruthy();
    });

    it('is not offered when the auth server has no Google provider, so a visitor never meets a button that only fails', () => {
      environment.googleSignInEnabled = false;
      const fixture = TestBed.createComponent(LoginComponent);
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelector('.oauth-btn.google')).toBeNull();
      expect(fixture.nativeElement.querySelector('.oauth-btn.apple')).toBeTruthy();
      expect(fixture.nativeElement.querySelector('#email')).toBeTruthy();
    });
  });
});
