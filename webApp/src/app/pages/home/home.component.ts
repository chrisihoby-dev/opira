import {ViewportScroller} from '@angular/common';
import {
  afterRenderEffect,
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  OnInit,
  signal,
  untracked,
} from '@angular/core';
import {rxResource, toSignal} from '@angular/core/rxjs-interop';
import {ActivatedRoute, Router, RouterLink, Scroll} from '@angular/router';
import {concat, map, of, switchMap, timer} from 'rxjs';
import {filter} from 'rxjs/operators';
import {BookSearchService} from '../../services/book-search.service';
import {BookSearchItemDto, BookSearchResponse} from '../../services/dtos/book-search/book-search.dto';
import {DEFAULT_COVER} from '../../utils/default-cover';
import {nextCoverSource, sanitizeOAuthError, toSafeCoverUrl} from '../../utils/security.utils';

const BOOKS_SHOWN = 12;
const SUBJECTS_SHOWN = 5;
const LANDED_MS = 2500;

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
  readonly siteUrl = 'https://chrisihoby-dev.github.io/opira/';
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

  /**
   * The section a link has just led to, outlined for a moment. The footer is right under these sections, so from there
   * the page does not move at all: without the outline the link seems dead.
   */
  readonly landed = toSignal(
    this.router.events.pipe(
      filter((event) => event instanceof Scroll),
      filter((event) => !!event.anchor),
      switchMap(({anchor}) => concat(of(anchor), timer(LANDED_MS).pipe(map(() => null)))),
    ),
    {initialValue: null},
  );

  constructor() {
    const scroller = inject(ViewportScroller);
    // The router jumps before the books are in, and they push the section down: go there again if it has just happened.
    afterRenderEffect(() => {
      const section = this.state() === 'loading' ? null : untracked(this.landed);
      if (section) scroller.scrollToAnchor(section);
    });
  }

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
