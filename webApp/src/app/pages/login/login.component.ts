import {ChangeDetectionStrategy, Component, inject, OnInit, signal} from '@angular/core';
import {CommonModule} from '@angular/common';
import {ActivatedRoute, Router, RouterLink} from '@angular/router';
import {email, form, FormField, FormRoot, required} from '@angular/forms/signals';
import {isAuthApiError} from '@supabase/supabase-js';
import {lastValueFrom} from 'rxjs';
import {OpiraMarkComponent} from '../../components/opira-mark/opira-mark.component';
import {SupabaseService} from '../../services/supabase.service';
import {AuthenticationService} from '../../services/authentication.service';
import {sanitizeOAuthError} from '../../utils/security.utils';
import {environment} from '../../../environments/environment';

@Component({
  selector: 'app-login',
  standalone: true,
  imports: [CommonModule, FormField, FormRoot, RouterLink, OpiraMarkComponent],
  templateUrl: './login.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './login.component.css',
})
export class LoginComponent implements OnInit {
  private readonly supabase = inject(SupabaseService);
  private readonly authService = inject(AuthenticationService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  readonly hide = signal<boolean>(true);
  readonly errorMsg = signal<string>('');
  readonly loading = signal<boolean>(false);
  readonly oauthLoading = signal<'google' | null>(null);
  readonly submitted = signal<boolean>(false);

  /** The address of a refused sign-in whose email is not confirmed: the page offers to send the link again. */
  readonly unconfirmedEmail = signal<string | null>(null);

  /** The address a new link was just sent for. */
  readonly linkSentTo = signal<string | null>(null);

  /** Set when the stack keeps its mails instead of sending them: the link is there (as on the sign-up page). */
  readonly mailCatcherUrl = environment.mailCatcherUrl;

  /** Off when the auth server has no Google provider: the button would only fail. */
  readonly googleSignInEnabled = environment.googleSignInEnabled;

  readonly loginModel = signal({
    email: '',
    password: '',
    rememberMe: false,
  });

  readonly loginForm = form(this.loginModel, (fields) => {
    required(fields.email, {message: 'Email is required'});
    email(fields.email, {message: 'Enter a valid email address'});
    required(fields.password, {message: 'Password is required'});
  });

  private extractErrorMessage(err: unknown, fallback: string): string {
    if (err && typeof err === 'object' && 'message' in err) {
      const m = err.message;
      return typeof m === 'string' ? m : fallback;
    }
    return fallback;
  }

  togglePassword(): void {
    this.hide.update((v) => !v);
  }

  async onSubmit(): Promise<void> {
    this.submitted.set(true);
    this.errorMsg.set('');
    this.linkSentTo.set(null);
    this.unconfirmedEmail.set(null);

    if (this.loginForm().invalid()) {
      return;
    }

    this.loading.set(true);
    const {email: emailVal, password} = this.loginModel();
    try {
      await this.supabase.signIn(emailVal, password);
      await this.router.navigateByUrl('/home');
    } catch (err: unknown) {
      // The auth server says this only after the right password, so it reveals nothing about other accounts.
      if (isAuthApiError(err) && err.code === 'email_not_confirmed') {
        this.unconfirmedEmail.set(emailVal);
        // With a mail catcher, the page itself adds where the link is.
        this.errorMsg.set(
          this.mailCatcherUrl
            ? 'Your email is not confirmed yet.'
            : 'Your email is not confirmed yet. Open the link we sent you, then sign in.',
        );
        return;
      }
      this.errorMsg.set(this.extractErrorMessage(err, 'Login failed'));
      console.error('Login error', err);
    } finally {
      this.loading.set(false);
    }
  }

  async resendConfirmation(address: string): Promise<void> {
    this.errorMsg.set('');
    this.loading.set(true);
    try {
      await this.supabase.resendConfirmation(address);
      this.unconfirmedEmail.set(null);
      this.linkSentTo.set(address);
    } catch (err: unknown) {
      this.errorMsg.set(this.extractErrorMessage(err, 'The link could not be sent'));
      console.error('Confirmation resend error', err);
    } finally {
      this.loading.set(false);
    }
  }

  ngOnInit(): void {
    const oauthError = this.route.snapshot.queryParams['oauthError'];
    if (oauthError) {
      this.errorMsg.set(sanitizeOAuthError(String(oauthError)));
    }
  }

  async signInWithGoogle(): Promise<void> {
    this.errorMsg.set('');
    this.oauthLoading.set('google');
    try {
      await lastValueFrom(this.authService.signInWithProvider('google'));
    } catch (err: unknown) {
      this.errorMsg.set(this.extractErrorMessage(err, 'Google sign-in failed'));
      console.error('Google OAuth error', err);
      this.oauthLoading.set(null);
    }
  }
}
