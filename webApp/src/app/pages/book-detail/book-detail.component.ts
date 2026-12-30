import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
} from '@angular/core';
import {HttpErrorResponse} from '@angular/common/http';
import {Title} from '@angular/platform-browser';
import {ActivatedRoute, Router, RouterLink} from '@angular/router';
import {rxResource, toSignal} from '@angular/core/rxjs-interop';
import {of, throwError} from 'rxjs';
import {catchError} from 'rxjs/operators';
import {BookDto} from '../../services/dtos/book/book.dto';
import {BookService} from '../../services/book.service';
import {tabTitle} from '../../services/page-title.strategy';
import {SupabaseService} from '../../services/supabase.service';
import {factsLine, subjectKey, validIsbn} from '../../utils/book-facts.utils';
import {nextCoverSource, toSafeCoverUrl, toSafeExternalUrl} from '../../utils/security.utils';
import {DEFAULT_COVER} from '../../utils/default-cover';

const NOT_FOUND = 404;

/** What the page has to show. A server that does not answer is never shown as a missing book. */
type BookPageState = 'loading' | 'missing' | 'error' | 'ready';

export interface BookDownloadFormat {
  format: string;
  url: string;
  icon: string;
}

@Component({
  selector: 'app-book-detail',
  standalone: true,
  imports: [RouterLink],
  templateUrl: './book-detail.component.html',
  styleUrls: ['./book-detail.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BookDetailComponent {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly bookService = inject(BookService);
  private readonly supabase = inject(SupabaseService);
  private readonly tab = inject(Title);

  readonly isAdmin = this.supabase.isAdmin;

  readonly defaultCover = DEFAULT_COVER;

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

  // Declarative resource fetching full book details from GET /books/{id}; null when the server has no such book
  readonly bookResource = rxResource<BookDto | null, string>({
    params: () => this.bookId(),
    stream: ({params: id}) => {
      if (!id) return of(null);
      return this.bookService.getBookById(id).pipe(
        catchError((err: unknown) => {
          if (err instanceof HttpErrorResponse && err.status === NOT_FOUND) return of(null);
          console.error('[BookDetailComponent] Failed to load book details:', err);
          return throwError(() => err);
        }),
      );
    },
  });

  /** The server's answer: a book, null when it has none, undefined while there is no answer. */
  private readonly answer = computed(() => (this.bookResource.hasValue() ? this.bookResource.value() : undefined));

  readonly book = computed(() => {
    const answer = this.answer();
    return answer === undefined ? this.initialBook : answer;
  });

  readonly state = computed<BookPageState>(() => {
    if (this.book()) return 'ready';
    if (this.bookResource.isLoading()) return 'loading';
    return this.answer() === null ? 'missing' : 'error';
  });

  constructor() {
    effect(() => {
      if (this.state() === 'ready') this.tab.setTitle(tabTitle(this.bookTitle()));
      if (this.state() === 'missing') this.tab.setTitle(tabTitle('Book not found'));
    });
  }

  /** The page opened with what the search knew of the book, and the rest did not come. */
  readonly restIsMissing = computed(
    () => this.state() === 'ready' && this.answer() === undefined && !this.bookResource.isLoading(),
  );

  readonly bookTitle = computed(() => this.book()?.title || 'Untitled');
  readonly bookAuthors = computed(() => this.book()?.authors || []);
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
  /** The year, the length and the language, as on the book cards. */
  readonly facts = computed(() => factsLine(this.book() ?? {}));
  readonly subjects = computed(() =>
    (this.book()?.categories ?? []).map((label) => ({label, key: subjectKey(label)})),
  );
  readonly isbn = computed(() => validIsbn(this.book()?.isbn));

  /** The number the source gave in place of an ISBN, for the admins only. */
  readonly sourceNumber = computed(() => (this.isbn() ? null : this.book()?.isbn?.trim() || null));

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

  reload(): void {
    this.bookResource.reload();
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
