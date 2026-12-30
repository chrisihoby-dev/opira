import {ChangeDetectionStrategy, Component, computed, inject, linkedSignal, signal} from '@angular/core';
import {CommonModule} from '@angular/common';
import {FormsModule} from '@angular/forms';
import {SelectButton} from 'primeng/selectbutton';
import {ActivatedRoute, Router} from '@angular/router';
import {rxResource, toSignal} from '@angular/core/rxjs-interop';
import {BookCardComponent} from '../../components/book-card/book-card.component';
import {LoadFailedComponent} from '../../components/load-failed/load-failed.component';
import {PaginatorComponent} from '../../components/paginator/paginator.component';
import {BookSearchService} from '../../services/book-search.service';
import {SupabaseService} from '../../services/supabase.service';
import {
  BookFacetsDto,
  BookSearchErrorDto,
  BookSearchResponse,
  BookSearchItemDto,
} from '../../services/dtos/book-search/book-search.dto';
import {AnyBookItem} from '../../components/book-card/book-card.component';
import {
  FacetGroupId,
  FacetOption,
  SearchChip,
  SearchFilterState,
  decadeOptions,
  facetOptions,
  hasFilters,
  languageLabel,
  parseSearchFilter,
  searchChips,
  toSearchQuery,
  toSearchQueryParams,
  toggleDecade,
  toggleValue,
  withoutFilters,
  MAX_PAGE_SIZE,
} from '../../utils/search-filter.utils';

/** One group of the filter panel. */
export interface FacetGroup {
  id: FacetGroupId;
  title: string;
  options: FacetOption[];
}

@Component({
  selector: 'app-book-search',
  standalone: true,
  imports: [CommonModule, FormsModule, BookCardComponent, LoadFailedComponent, PaginatorComponent, SelectButton],
  templateUrl: './book-search.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['./book-search.component.css'],
})
export class BookSearchComponent {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly bookSearch = inject(BookSearchService);
  private readonly supabase = inject(SupabaseService);

  readonly isAdmin = this.supabase.isAdmin;

  /** The whole search lives in the address: a refresh, the back button and a shared link keep it. */
  private readonly queryParams = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });
  readonly filter = computed(() => parseSearchFilter(this.queryParams()));

  /** What is typed in the search box, until it is submitted; it follows the address when that changes. */
  readonly searchTerm = linkedSignal(() => this.filter().searchTerm);

  readonly pageSizeParam = computed(() => this.filter().pageSize);
  /** Only an admin filters on the source. */
  readonly sourceFilter = computed(() => (this.isAdmin() ? this.filter().source : ''));

  readonly sourceOptions = [
    {label: 'All', value: ''},
    {label: 'Web', value: 'SCRAP'},
    {label: 'API', value: 'API'},
  ];

  readonly booksResource = rxResource<BookSearchResponse | BookSearchErrorDto, SearchFilterState & {admin: boolean}>({
    params: () => ({...this.filter(), admin: this.isAdmin()}),
    stream: ({params}) => this.bookSearch.searchBooks(toSearchQuery(params, params.admin)),
  });

  private readonly response = computed(() => {
    // Reading the value of a request that failed throws: `hasValue` is asked first.
    const val = this.booksResource.hasValue() ? this.booksResource.value() : null;
    return val && !this.isBookSearchError(val) ? val : null;
  });

  readonly items = computed<BookSearchItemDto[]>(() => this.response()?.items ?? []);
  readonly currentPage = computed(() => this.response()?.currentPage ?? this.filter().page);
  readonly totalPages = computed(() => this.response()?.totalPages ?? 0);
  readonly totalCount = computed(() => this.response()?.totalCount ?? 0);
  readonly hasNext = computed(() => this.response()?.hasNext ?? false);
  readonly hasPrevious = computed(() => this.response()?.hasPrevious ?? false);
  readonly loading = computed(() => this.booksResource.isLoading());
  /** The server did not answer, or answered with an error: never shown as "no books". */
  readonly failed = computed(() => !this.loading() && !this.response());

  /**
   * The facet counts of the last answer. The previous ones stay on screen while the next ones load, so the panel does
   * not blink at every click; `null` when the server sent none (it could not compute them): the panel is then hidden.
   */
  readonly facets = linkedSignal<BookFacetsDto | null | undefined, BookFacetsDto | null>({
    source: () => (this.loading() ? undefined : (this.response()?.facets ?? null)),
    computation: (next, previous) => (next === undefined ? (previous?.value ?? null) : next),
  });

  readonly facetGroups = computed<FacetGroup[]>(() => {
    const facets = this.facets();
    if (!facets) return [];
    const state = this.filter();
    const groups: FacetGroup[] = [
      {
        id: 'languages',
        title: 'Language',
        options: facetOptions(facets.languages, state.languages, (b) => languageLabel(b.value), languageLabel),
      },
      {id: 'decades', title: 'Decade', options: decadeOptions(facets.decades, state)},
      {id: 'categories', title: 'Category', options: facetOptions(facets.categories, state.categories)},
      {id: 'authors', title: 'Author', options: facetOptions(facets.authors, state.authors)},
    ];
    return groups.filter((group) => group.options.length > 0);
  });

  readonly chips = computed<SearchChip[]>(() => searchChips(this.filter(), this.facets()));
  readonly narrowed = computed(() => hasFilters(this.filter()));

  /** On a narrow screen the panel is closed until the reader opens it. */
  readonly filtersOpen = signal(false);

  submitSearch(): void {
    this.go({...this.filter(), page: 0, searchTerm: this.searchTerm().trim()});
  }

  onSourceChange(source: string): void {
    this.go({...this.filter(), page: 0, searchTerm: this.searchTerm().trim(), source});
  }

  toggleFacet(group: FacetGroupId, value: string): void {
    const state = this.filter();
    if (group === 'decades') {
      this.go(toggleDecade(state, value));
    } else if (group === 'languages' || group === 'categories' || group === 'authors') {
      this.go(toggleValue(state, group, value));
    }
  }

  removeChip(chip: SearchChip): void {
    this.go(chip.remove(this.filter()));
  }

  clearFilters(): void {
    this.go(withoutFilters(this.filter()));
  }

  toggleFilters(): void {
    this.filtersOpen.update((open) => !open);
  }

  nextPage(): void {
    if (this.hasNext() && !this.loading()) {
      this.go({...this.filter(), page: this.filter().page + 1});
    }
  }

  prevPage(): void {
    if (this.hasPrevious() && !this.loading()) {
      this.go({...this.filter(), page: this.filter().page - 1});
    }
  }

  firstPage(): void {
    if (this.filter().page !== 0 && !this.loading()) {
      this.go({...this.filter(), page: 0});
    }
  }

  lastPage(): void {
    if (this.totalPages() > 0 && !this.loading()) {
      this.go({...this.filter(), page: this.totalPages() - 1});
    }
  }

  onPageSizeChange(size: string | number): void {
    const newSize = typeof size === 'number' ? size : Number(size);
    if (Number.isInteger(newSize) && newSize > 0 && newSize <= MAX_PAGE_SIZE && newSize !== this.pageSizeParam()) {
      this.go({...this.filter(), page: 0, pageSize: newSize});
    }
  }

  onView(_row: AnyBookItem): void {
    this.router.navigate(['/books', _row.id], {
      state: {book: _row, returnTo: this.router.url},
    });
  }

  private isBookSearchError(res: BookSearchResponse | BookSearchErrorDto): res is BookSearchErrorDto {
    return (
      (res as BookSearchErrorDto)?.error !== undefined &&
      (res as BookSearchErrorDto)?.cause !== undefined
    );
  }

  /** Changes the search by changing the address. */
  private go(next: SearchFilterState): void {
    void this.router.navigate([], {relativeTo: this.route, queryParams: toSearchQueryParams(next)});
  }
}
