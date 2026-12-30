import {ChangeDetectionStrategy, Component, computed, inject, OnInit, signal} from '@angular/core';
import {rxResource} from '@angular/core/rxjs-interop';
import {ActivatedRoute, Router, RouterLink} from '@angular/router';
import {BookSearchService} from '../../services/book-search.service';
import {BookSearchItemDto, BookSearchResponse} from '../../services/dtos/book-search/book-search.dto';
import {DEFAULT_COVER} from '../../utils/default-cover';
import {nextCoverSource, sanitizeOAuthError, toSafeCoverUrl} from '../../utils/security.utils';

const BOOKS_SHOWN = 12;
const SUBJECTS_SHOWN = 5;

/** What the list of books has to show. A server that does not answer is never shown as an empty catalog. */
type CatalogState = 'loading' | 'error' | 'empty' | 'ready';

@Component({
  selector: 'app-home',
  imports: [RouterLink],
  templateUrl: './home.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './home.component.css',
})
export class HomeComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly bookSearch = inject(BookSearchService);

  readonly issuesUrl = 'https://github.com/chrisihoby-dev/opira/issues';
  readonly placeholders = Array.from({length: BOOKS_SHOWN}, (_, index) => index);

  readonly searchTerm = signal('');

  /** One request for the whole page: the books, the subjects with their counts, and the total. */
  private readonly catalog = rxResource({
    stream: () => this.bookSearch.searchBooks({page: 0, pageSize: BOOKS_SHOWN, facets: true}),
  });

  private readonly answer = computed<BookSearchResponse | null>(() => {
    const value = this.catalog.hasValue() ? this.catalog.value() : null;
    return value && 'items' in value ? value : null;
  });

  readonly books = computed(() => this.answer()?.items ?? []);
  readonly totalCount = computed(() => this.answer()?.totalCount ?? 0);
  readonly subjects = computed(() => this.answer()?.facets?.categories.slice(0, SUBJECTS_SHOWN) ?? []);

  readonly state = computed<CatalogState>(() => {
    if (this.catalog.isLoading()) return 'loading';
    if (!this.answer()) return 'error';
    return this.books().length ? 'ready' : 'empty';
  });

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

  search(event: Event): void {
    event.preventDefault();
    const q = this.searchTerm().trim();
    void this.router.navigate(['/search'], {queryParams: q ? {q} : {}});
  }

  reload(): void {
    this.catalog.reload();
  }

  cover(book: BookSearchItemDto): string {
    return toSafeCoverUrl(book.cover) ?? DEFAULT_COVER;
  }

  hasDownload(book: BookSearchItemDto): boolean {
    return Object.keys(book.downloadLinks ?? {}).length > 0;
  }

  /** A cover that fails falls back to the source's own link, when the book keeps one, then to the placeholder. */
  onCoverError(event: Event, book: BookSearchItemDto): void {
    const img = event.target as HTMLImageElement;
    const next = nextCoverSource(img.src, book.originalCover, DEFAULT_COVER);
    if (next) img.src = next;
  }
}
