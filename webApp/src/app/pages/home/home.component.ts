import {ChangeDetectionStrategy, Component, inject, OnInit} from '@angular/core';
import {CommonModule} from '@angular/common';
import {FormsModule} from '@angular/forms';
import {ActivatedRoute, Router, RouterLink} from '@angular/router';
import {SupabaseService} from '../../services/supabase.service';
import {sanitizeOAuthError} from '../../utils/security.utils';

@Component({
  selector: 'app-home',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterLink],
  templateUrl: './home.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './home.component.css',
})
export class HomeComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly supabase = inject(SupabaseService);

  readonly isAdmin = this.supabase.isAdmin;

  readonly featuredTopics = [
    'Science Fiction',
    'Philosophy',
    'Kotlin',
    'Architecture',
    'History',
    'Classics',
  ];

  ngOnInit(): void {
    const error =
      this.route.snapshot.queryParams['error'] ||
      this.route.snapshot.queryParams['error_description'];
    if (error) {
      const description = this.route.snapshot.queryParams['error_description'] || error;
      this.router.navigate(['/login'], {
        queryParams: {oauthError: sanitizeOAuthError(String(description))},
        replaceUrl: true,
      });
    }
  }
}
