import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
} from '@angular/core';
import {CommonModule} from '@angular/common';
import {ActivatedRoute, Router} from '@angular/router';
import {rxResource, toSignal} from '@angular/core/rxjs-interop';
import {of} from 'rxjs';
import {catchError} from 'rxjs/operators';
import {BookDto} from '../../services/dtos/book/book.dto';
import {BookService} from '../../services/book.service';
import {SupabaseService} from '../../services/supabase.service';
import {nextCoverSource, toSafeCoverUrl, toSafeExternalUrl} from '../../utils/security.utils';

export interface BookDownloadFormat {
  format: string;
  url: string;
  icon: string;
}

@Component({
  selector: 'app-book-detail',
  standalone: true,
  imports: [CommonModule],
  templateUrl: './book-detail.component.html',
  styleUrls: ['./book-detail.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BookDetailComponent {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly bookService = inject(BookService);
  private readonly supabase = inject(SupabaseService);

  readonly isAdmin = this.supabase.isAdmin;

  readonly defaultCover =
    'data:image/svg+xml;utf8,' +
    encodeURIComponent(
      `<?xml version="1.0" encoding="UTF-8"?><svg xmlns="http://www.w3.org/2000/svg" width="200" height="300" viewBox="0 0 200 300"><defs><linearGradient id="g" x1="0" x2="0" y1="0" y2="1"><stop offset="0%" stop-color="#eef2ff"/><stop offset="100%" stop-color="#e0e7ff"/></linearGradient></defs><rect width="200" height="300" fill="url(#g)"/><g fill="#94a3b8"><rect x="36" y="50" width="128" height="12" rx="6"/><rect x="36" y="76" width="100" height="10" rx="5"/><rect x="36" y="98" width="120" height="10" rx="5"/><rect x="36" y="120" width="108" height="10" rx="5"/></g><g fill="#cbd5e1"><rect x="36" y="162" width="128" height="8" rx="4"/><rect x="36" y="180" width="118" height="8" rx="4"/><rect x="36" y="198" width="110" height="8" rx="4"/><rect x="36" y="216" width="124" height="8" rx="4"/></g></svg>`,
    );

  // Derived param signal from router
  private readonly paramsSignal = toSignal(this.route.paramMap);
  readonly bookId = computed(() => this.paramsSignal()?.get('id') ?? '');

  // Pre-hydrated state from catalog navigation for zero-latency transition
  readonly initialBook = ((): BookDto | null => {
    const fromState = history.state?.['book'];
    return fromState && typeof fromState === 'object' && 'id' in fromState
      ? (fromState as BookDto)
      : null;
  })();

  // Declarative resource fetching full book details from GET /books/{id}
  readonly bookResource = rxResource<BookDto | null, string>({
    params: () => this.bookId(),
    stream: ({params: id}) => {
      if (!id) return of(null);
      return this.bookService.getBookById(id).pipe(
        catchError((err) => {
          console.error('[BookDetailComponent] Failed to load book details:', err);
          return of(null);
        }),
      );
    },
  });

  readonly book = computed(() => {
    return this.bookResource.value() ?? this.initialBook;
  });

  readonly loading = computed(
    () => this.bookResource.isLoading() && !this.book(),
  );

  readonly notFound = computed(
    () => !this.bookResource.isLoading() && !this.book(),
  );

  readonly bookTitle = computed(() => this.book()?.title || 'Untitled');
  readonly bookAuthors = computed(() => this.book()?.authors || []);
  readonly bookCategories = computed(() => this.book()?.categories || []);
  readonly bookCover = computed(() => {
    const raw = this.book()?.cover;
    return toSafeCoverUrl(raw) || this.defaultCover;
  });
  readonly bookDescription = computed(
    () => this.book()?.description?.trim() || null,
  );
  /** A synopsis written by a language model is labelled as such (the same words as on the mobile app). */
  readonly descriptionAiWritten = computed(
    () => this.book()?.descriptionAiWritten === true && this.bookDescription() !== null,
  );
  readonly bookIsbn = computed(() => this.book()?.isbn || null);
  readonly bookLanguage = computed(() => this.book()?.language || null);
  readonly bookPageCount = computed(() => this.book()?.pageCount || null);
  readonly bookPublishedDate = computed(
    () => this.book()?.publishedDate || null,
  );
  readonly bookPrice = computed(() => this.book()?.price ?? null);

  readonly previewLink = computed(() => {
    const b = this.book();
    if (!b) return null;
    const raw =
      'previewLink' in b
        ? (b as {previewLink?: string | null}).previewLink
        : null;
    return toSafeExternalUrl(raw);
  });

  readonly sourceDetailUrl = computed(() => {
    const b = this.book();
    if (!b) return null;
    const raw =
      'detailUrl' in b ? (b as {detailUrl?: string | null}).detailUrl : null;
    return toSafeExternalUrl(raw);
  });

  readonly downloadFormats = computed<BookDownloadFormat[]>(() => {
    const links = this.book()?.downloadLinks;
    if (!links || typeof links !== 'object') return [];

    return Object.entries(links)
      .map(([format, rawUrl]) => {
        const safeUrl = toSafeExternalUrl(rawUrl);
        if (!safeUrl || !safeUrl.trim()) return null;
        return {
          format: format.trim(),
          url: safeUrl,
          icon: this.resolveFormatIcon(format),
        };
      })
      .filter((item): item is BookDownloadFormat => item !== null)
      .sort((a, b) => this.formatRank(a.format) - this.formatRank(b.format));
  });

  /** E-books first, then documents, then plain text; unknown formats last (the sort is stable). */
  private formatRank(format: string): number {
    const f = format.toLowerCase();
    if (f.includes('epub')) return 0;
    if (f.includes('kindle') || f.includes('mobi')) return 1;
    if (f.includes('pdf')) return 2;
    if (f.includes('html')) return 3;
    if (f.includes('text') || f.includes('txt')) return 4;
    return 5;
  }

  private resolveFormatIcon(format: string): string {
    const f = format.toLowerCase();
    if (f.includes('pdf')) return 'pi pi-file-pdf';
    if (f.includes('epub')) return 'pi pi-book';
    if (f.includes('kindle') || f.includes('mobi')) return 'pi pi-tablet';
    if (f.includes('html')) return 'pi pi-globe';
    if (f.includes('text') || f.includes('txt')) return 'pi pi-align-left';
    return 'pi pi-file';
  }

  /** A cover that fails falls back to the source's own link, when the book keeps one, then to the placeholder. */
  onImgError(event: Event): void {
    const target = event.target as HTMLImageElement | null;
    const next = target ? nextCoverSource(target.src, this.book()?.originalCover, this.defaultCover) : null;
    if (target && next) {
      target.src = next;
    }
  }

  onBack(): void {
    const returnTo = history.state?.['returnTo'] as string | undefined;
    if (returnTo) {
      this.router.navigateByUrl(returnTo);
    } else {
      this.router.navigate(['/search']);
    }
  }

  onEdit(): void {
    const id = this.bookId();
    if (id) {
      this.router.navigate(['/books', id, 'edit'], {
        state: {book: this.book(), returnTo: this.router.url},
      });
    }
  }
}
