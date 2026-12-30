import {TestBed} from '@angular/core/testing';
import {provideRouter, Router} from '@angular/router';
import {of} from 'rxjs';
import {SignupComponent} from './signup.component';
import {AuthenticationService} from '../../services/authentication.service';
import {environment} from '../../../environments/environment';

describe('SignupComponent', () => {
  let mockAuthService: {
    signInWithProvider: ReturnType<typeof vi.fn>;
    signUp: ReturnType<typeof vi.fn>;
  };

  beforeEach(async () => {
    mockAuthService = {
      signInWithProvider: vi.fn().mockReturnValue(of({provider: 'google', url: 'https://accounts.google.com'})),
      signUp: vi.fn(),
    };

    await TestBed.configureTestingModule({
      imports: [SignupComponent],
      providers: [{provide: AuthenticationService, useValue: mockAuthService}, provideRouter([])],
    }).compileComponents();
  });

  describe('a sign-up', () => {
    afterEach(() => {
      environment.mailCatcherUrl = '';
    });

    async function signUp(emailConfirmationRequired: boolean) {
      mockAuthService.signUp.mockReturnValue(of({successMessage: 'created', emailConfirmationRequired}));
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
      const fixture = TestBed.createComponent(SignupComponent);
      fixture.componentInstance.signupModel.set({username: 'reader', email: 'reader@example.org', password: 'secret123'});
      await fixture.componentInstance.onSubmit();
      fixture.detectChanges();
      return {page: fixture.nativeElement as HTMLElement, navigate};
    }

    it('says where the confirmation link went, instead of opening the home page as if the account worked', async () => {
      const {page, navigate} = await signUp(true);

      expect(page.querySelector('[role="status"]')?.textContent).toContain('We sent a link to reader@example.org');
      expect(page.querySelector('[role="status"] a')).toBeNull();
      expect(page.querySelector('form')).toBeNull();
      expect(page.querySelector('.oauth-btn')).toBeNull();
      expect(page.querySelector('a[href="/login"]')).toBeTruthy();
      expect(navigate).not.toHaveBeenCalled();
    });

    it('says where the mail is when the stack keeps its mails, instead of sending the user to an inbox it never reaches', async () => {
      environment.mailCatcherUrl = 'http://localhost:8025';

      const {page} = await signUp(true);

      const status = page.querySelector('[role="status"]');
      expect(status?.querySelector('a')?.getAttribute('href')).toBe('http://localhost:8025');
      expect(status?.textContent).toContain('stay on this computer');
      expect(status?.textContent).toContain('reader@example.org');
      expect(status?.textContent).not.toContain('We sent a link');
    });

    it('opens the home page when nothing is left to confirm', async () => {
      const {page, navigate} = await signUp(false);

      expect(navigate).toHaveBeenCalledWith('/home');
      expect(page.querySelector('[role="status"]')).toBeNull();
    });
  });

  describe('Google sign-up button', () => {
    afterEach(() => {
      environment.googleSignInEnabled = true;
    });

    it('is offered by default, as the only provider', () => {
      const fixture = TestBed.createComponent(SignupComponent);
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelector('.oauth-btn.google')).toBeTruthy();
      expect(fixture.nativeElement.querySelectorAll('.oauth-btn').length).toBe(1);
    });

    it('is not offered when the auth server has no Google provider, as on the login page', () => {
      environment.googleSignInEnabled = false;
      const fixture = TestBed.createComponent(SignupComponent);
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelectorAll('.oauth-btn').length).toBe(0);
      expect(fixture.nativeElement.querySelector('.hr')).toBeNull();
      expect(fixture.nativeElement.querySelector('#email')).toBeTruthy();
    });
  });

  it('has one main heading, and offers nothing it cannot do', () => {
    const fixture = TestBed.createComponent(SignupComponent);
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;

    expect(Array.from(page.querySelectorAll('h1')).map((h1) => h1.textContent)).toEqual(['Create account']);
    expect(page.querySelector('button[type="submit"]')?.textContent?.trim()).toBe('Create account');
    expect(page.querySelector('input[type="checkbox"]')).toBeNull();
    expect(page.textContent).not.toMatch(/forgot|reset/i);
  });

  it('names the eye button after what it does', () => {
    const fixture = TestBed.createComponent(SignupComponent);
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;
    const eye = page.querySelector<HTMLButtonElement>('.icon-btn');

    expect(eye?.getAttribute('aria-label')).toBe('Show password');
    eye?.click();
    fixture.detectChanges();
    expect(eye?.getAttribute('aria-label')).toBe('Hide password');
    expect(page.querySelector('#password')?.getAttribute('type')).toBe('text');
  });

  it('says how long the password must be before it is refused, and links the rule to the field', () => {
    const fixture = TestBed.createComponent(SignupComponent);
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;

    const rule = page.querySelector('#' + page.querySelector('#password')?.getAttribute('aria-describedby'));
    expect(rule?.textContent).toBe('At least 6 characters');
  });
});
