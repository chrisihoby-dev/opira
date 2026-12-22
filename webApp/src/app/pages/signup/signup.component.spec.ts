import {TestBed} from '@angular/core/testing';
import {provideRouter} from '@angular/router';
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
});
