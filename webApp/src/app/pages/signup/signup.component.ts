import {ChangeDetectionStrategy, Component, inject, signal} from '@angular/core';
import {CommonModule} from '@angular/common';
import {Router, RouterLink} from '@angular/router';
import {email, form, FormField, FormRoot, minLength, required} from '@angular/forms/signals';
import {OpiraMarkComponent} from '../../components/opira-mark/opira-mark.component';
import {AuthenticationService} from '../../services/authentication.service';
import {lastValueFrom} from 'rxjs';
import {environment} from '../../../environments/environment';

@Component({
  selector: 'app-signup',
  standalone: true,
  imports: [CommonModule, FormField, FormRoot, RouterLink, OpiraMarkComponent],
  templateUrl: './signup.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './signup.component.css',
})
export class SignupComponent {
  private readonly authService = inject(AuthenticationService);
  private readonly router = inject(Router);

  readonly hide = signal<boolean>(true);
  readonly errorMsg = signal<string>('');
  readonly loading = signal<boolean>(false);
  readonly oauthLoading = signal<'google' | null>(null);
  readonly submitted = signal<boolean>(false);

  /** The address a confirmation link was mailed to; the page then says so instead of showing the form. */
  readonly confirmationSentTo = signal<string | null>(null);

  /** Off when the auth server has no Google provider: the button would only fail (as on the login page). */
  readonly googleSignInEnabled = environment.googleSignInEnabled;

  /** Set when the stack keeps its mails instead of sending them: the link is there, not in the user's inbox. */
  readonly mailCatcherUrl = environment.mailCatcherUrl;

  readonly signupModel = signal({
    username: '',
    email: '',
    password: '',
  });

  readonly signupForm = form(this.signupModel, (fields) => {
    required(fields.email, {message: 'Email is required'});
    email(fields.email, {message: 'Enter a valid email address'});
    required(fields.password, {message: 'Password is required'});
    minLength(fields.password, 6, {message: 'Password must be at least 6 characters'});
  });

  private extractErrorMessage(err: unknown, fallback: string): string {
    if (err && typeof err === 'object') {
      if (
        'error' in err &&
        err.error &&
        typeof err.error === 'object' &&
        'errorMessages' in err.error
      ) {
        const errors = (err.error as { errorMessages: string[] }).errorMessages;
        if (Array.isArray(errors) && errors.length > 0) return errors[0];
      }
      if ('message' in err) {
        const m = err.message;
        return typeof m === 'string' ? m : fallback;
      }
    }
    return fallback;
  }

  togglePassword(): void {
    this.hide.update((v) => !v);
  }

  async onSubmit(): Promise<void> {
    this.submitted.set(true);
    this.errorMsg.set('');

    if (this.signupForm().invalid()) {
      return;
    }

    this.loading.set(true);
    const {email: emailVal, password, username} = this.signupModel();
    try {
      const result = await lastValueFrom(
        this.authService.signUp(emailVal, password, username.trim() || undefined),
      );
      if (result.emailConfirmationRequired) {
        this.confirmationSentTo.set(emailVal);
        return;
      }
      await this.router.navigateByUrl('/home');
    } catch (err: unknown) {
      this.errorMsg.set(this.extractErrorMessage(err, 'Sign up failed'));
      console.error('Signup error', err);
    } finally {
      this.loading.set(false);
    }
  }

  async signUpWithGoogle(): Promise<void> {
    this.errorMsg.set('');
    this.oauthLoading.set('google');
    try {
      await lastValueFrom(this.authService.signInWithProvider('google'));
    } catch (err: unknown) {
      this.errorMsg.set(this.extractErrorMessage(err, 'Google sign-up failed'));
      console.error('Google OAuth error', err);
      this.oauthLoading.set(null);
    }
  }
}
