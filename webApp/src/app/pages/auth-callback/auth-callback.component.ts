import {
  ChangeDetectionStrategy,
  Component,
  effect,
  inject,
  OnInit,
  signal,
} from '@angular/core';
import {CommonModule} from '@angular/common';
import {ActivatedRoute, Router} from '@angular/router';
import {SupabaseService} from '../../services/supabase.service';
import {sanitizeOAuthError} from '../../utils/security.utils';

@Component({
  selector: 'app-auth-callback',
  standalone: true,
  imports: [CommonModule],
  template: `
    <div class="callback-container">
      <div class="callback-card">
        <i class="pi pi-spin pi-spinner spinner" aria-hidden="true"></i>
        <h2 class="title">Signing you in</h2>
        <p class="subtitle">{{ statusMessage() }}</p>
      </div>
    </div>
  `,
  styles: [
    `
      .callback-container {
        min-height: 100dvh;
        display: flex;
        align-items: center;
        justify-content: center;
        background: var(--app-bg-gradient, #f4f6fb);
        padding: 32px;
      }

      .callback-card {
        width: 380px;
        max-width: 90vw;
        background: var(--glass-bg-strong, rgba(255, 255, 255, 0.82));
        backdrop-filter: var(--glass-blur, blur(18px));
        -webkit-backdrop-filter: var(--glass-blur, blur(18px));
        border: 1px solid var(--glass-border, rgba(255, 255, 255, 0.65));
        border-radius: 20px;
        padding: 40px 32px;
        box-shadow: var(--glass-shadow-lg, 0 20px 50px rgba(15, 23, 42, 0.1));
        text-align: center;
        display: flex;
        flex-direction: column;
        align-items: center;
      }

      .spinner {
        font-size: 36px;
        color: var(--primary, #4f46e5);
        margin-bottom: 18px;
      }

      .title {
        font-size: 22px;
        font-weight: 800;
        margin: 0 0 8px;
        color: var(--text, #0f172a);
        letter-spacing: -0.02em;
      }

      .subtitle {
        font-size: 14px;
        color: var(--muted, #64748b);
        margin: 0;
      }
    `,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuthCallbackComponent implements OnInit {
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly supabaseService = inject(SupabaseService);

  readonly statusMessage = signal<string>('Completing authentication, please wait…');
  private hasError = false;

  constructor() {
    effect(() => {
      if (this.hasError) return;

      const session = this.supabaseService.session();
      if (session) {
        this.router.navigateByUrl('/home', {replaceUrl: true});
      }
    });
  }

  ngOnInit(): void {
    // Check for errors in query params or hash fragments
    const queryParams = this.route.snapshot.queryParams;
    const error = queryParams['error'] || queryParams['error_description'];

    if (error) {
      this.hasError = true;
      const rawDescription =
        queryParams['error_description'] || queryParams['error'] || 'Authentication failed';
      this.router.navigate(['/login'], {
        queryParams: {oauthError: sanitizeOAuthError(String(rawDescription))},
        replaceUrl: true,
      });
      return;
    }

    // Also check hash fragment for errors (e.g. #error=access_denied&error_description=...)
    if (typeof window !== 'undefined' && window.location.hash) {
      const hashParams = new URLSearchParams(window.location.hash.substring(1));
      const hashError = hashParams.get('error_description') || hashParams.get('error');
      if (hashError) {
        this.hasError = true;
        this.router.navigate(['/login'], {
          queryParams: {oauthError: sanitizeOAuthError(hashError)},
          replaceUrl: true,
        });
        return;
      }
    }

    if (this.supabaseService.isAuthenticated()) {
      this.router.navigateByUrl('/home', {replaceUrl: true});
      return;
    }

    // Timeout fallback if exchange fails or takes too long
    setTimeout(() => {
      if (!this.supabaseService.isAuthenticated() && !this.hasError) {
        this.router.navigate(['/login'], {
          queryParams: {oauthError: 'Could not establish session. Please try again.'},
          replaceUrl: true,
        });
      }
    }, 5000);
  }
}
