import {ChangeDetectionStrategy, Component, computed, inject, linkedSignal, signal} from '@angular/core';
import {CommonModule} from '@angular/common';
import {FormsModule} from '@angular/forms';
import {SelectButton} from 'primeng/selectbutton';
import {Button} from 'primeng/button';
import {rxResource, toSignal} from '@angular/core/rxjs-interop';
import {BookCardComponent} from '../../components/book-card/book-card.component';
import {PaginatorComponent} from '../../components/paginator/paginator.component';
import {
  BookSearchErrorDto,
  ErroneousBookDto,
  BookSearchItemDto,
  ErroneousBookSearchItemDto,
  ErroneousBookSearchResponse,
  MissingFieldKey,
} from '../../services/dtos/book-search/book-search.dto';
import {BookSearchService} from '../../services/book-search.service';
import {ActivatedRoute, Router} from '@angular/router';
import {BookDto} from '../../services/dtos/book/book.dto';
import {
  ErroneousFilterState,
  FILTER_PRESETS,
  FilterPreset,
  fieldLabel,
  matchesPreset,
  MISSING_FIELDS,
  PAGE_SIZES,
  parseErroneousFilter,
  toBookQuery,
  toQueryParams,
} from '../../utils/erroneous-filter.utils';
import {isOnInteractiveElement} from '../../utils/click.utils';

/** One active filter shown as a removable chip. */
export interface FilterChip {
  id: string;
  label: string;
  remove: (state: ErroneousFilterState) => ErroneousFilterState;
}

type ListView = 'cards' | 'table';
const VIEW_STORAGE_KEY = 'erroneous-books-view';

@Component({
  selector: 'app-erroneous-books',
  standalone: true,
  imports: [CommonModule, FormsModule, BookCardComponent, PaginatorComponent, SelectButton, Button],
  templateUrl: './erroneous-books.component.html',
  styleUrls: ['./erroneous-books.component.css', '../../styles/stacked-table.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ErroneousBooksComponent {
  private readonly bookSearch = inject(BookSearchService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  /** The whole filter lives in the address: a refresh, the back button and a shared link keep it. */
  private readonly queryParams = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });
  readonly filter = computed(() => parseErroneousFilter(this.queryParams()));

  /** What is typed in the search box, until it is submitted; it follows the address when that changes. */
  readonly searchInput = linkedSignal(() => this.filter().searchTerm);

  readonly sourceOptions = [
    {label: 'All', value: ''},
    {label: 'Web', value: 'SCRAP'},
    {label: 'API', value: 'API'},
  ];
  /** A mutable copy: the select button of the template does not take a read-only list. */
  readonly fieldOptions = [...MISSING_FIELDS];
  readonly pageSizes = PAGE_SIZES;
  readonly presets = FILTER_PRESETS;
  /** The preset the filter is exactly on, if any. */
  readonly activePreset = computed(() => this.presets.find((p) => matchesPreset(this.filter(), p)) ?? null);
  readonly viewOptions = [
    {label: 'Cards', value: 'cards'},
    {label: 'Table', value: 'table'},
  ];

  /** On a narrow screen the "Lacks" and "Has" filters are folded behind a button, as the search page's filters are. */
  readonly filtersOpen = signal(false);
  readonly fieldFilterCount = computed(() => this.filter().missing.length + this.filter().present.length);

  /** Cards or table, remembered in this browser. */
  readonly view = signal<ListView>(this.readStoredView());

  readonly booksResource = rxResource<ErroneousBookSearchResponse | BookSearchErrorDto, ErroneousFilterState>({
    params: () => this.filter(),
    stream: ({params}) => this.bookSearch.searchErroneousBooks(toBookQuery(params)),
  });

  readonly items = computed(() => {
    const val = this.booksResource.value();
    if (!val || this.isErrorDto(val)) {
      return [] as ErroneousBookSearchItemDto[];
    }
    return val.items || [];
  });

  readonly loading = computed(() => this.booksResource.isLoading());

  readonly currentPage = computed(() => {
    const val = this.booksResource.value();
    if (!val || this.isErrorDto(val)) {
      return this.filter().page;
    }
    return val.currentPage ?? this.filter().page;
  });

  readonly totalPages = computed(() => {
    const val = this.booksResource.value();
    if (!val || this.isErrorDto(val)) {
      return 0;
    }
    return val.totalPages ?? 0;
  });

  readonly totalCount = computed(() => {
    const val = this.booksResource.value();
    if (!val || this.isErrorDto(val)) {
      return 0;
    }
    return val.totalCount ?? 0;
  });

  readonly hasNext = computed(() => {
    const val = this.booksResource.value();
    if (!val || this.isErrorDto(val)) {
      return false;
    }
    return val.hasNext ?? false;
  });

  readonly hasPrevious = computed(() => {
    const val = this.booksResource.value();
    if (!val || this.isErrorDto(val)) {
      return false;
    }
    return val.hasPrevious ?? false;
  });

  /** The active filters as removable chips (the page and the page size are not filters). */
  readonly activeChips = computed<FilterChip[]>(() => {
    const state = this.filter();
    const chips: FilterChip[] = [];
    if (state.searchTerm) {
      chips.push({id: 'q', label: `Search: ${state.searchTerm}`, remove: (s) => ({...s, searchTerm: ''})});
    }
    if (state.source) {
      const label = this.sourceOptions.find((o) => o.value === state.source)?.label ?? state.source;
      chips.push({id: 'source', label: `Source: ${label}`, remove: (s) => ({...s, source: ''})});
    }
    for (const key of state.missing) {
      chips.push({
        id: `missing-${key}`,
        label: `Lacks: ${fieldLabel(key)}`,
        remove: (s) => ({...s, missing: s.missing.filter((k) => k !== key)}),
      });
    }
    for (const key of state.present) {
      chips.push({
        id: `present-${key}`,
        label: `Has: ${fieldLabel(key)}`,
        remove: (s) => ({...s, present: s.present.filter((k) => k !== key)}),
      });
    }
    return chips;
  });

  label(key: string): string {
    return fieldLabel(key);
  }

  /** Changes the filter by changing the address; a new filter starts on the first page. */
  private go(patch: Partial<ErroneousFilterState>): void {
    const next: ErroneousFilterState = {...this.filter(), page: 0, ...patch};
    void this.router.navigate([], {relativeTo: this.route, queryParams: toQueryParams(next)});
  }

  onView(event: BookDto | BookSearchItemDto | ErroneousBookDto | ErroneousBookSearchItemDto): void {
    const row = event as ErroneousBookSearchItemDto;
    // Navigate to detail page, pass the row for an instant load, and where to come back to (with the filter)
    this.router.navigate(['/erroneous-books', row.id], {state: {book: row, returnTo: this.router.url}});
  }

  nextPage(): void {
    if (this.hasNext() && !this.loading()) {
      this.go({page: this.filter().page + 1});
    }
  }

  prevPage(): void {
    if (this.hasPrevious() && !this.loading()) {
      this.go({page: this.filter().page - 1});
    }
  }

  firstPage(): void {
    if (this.filter().page !== 0 && !this.loading()) {
      this.go({page: 0});
    }
  }

  lastPage(): void {
    if (this.totalPages() > 0 && !this.loading()) {
      this.go({page: this.totalPages() - 1});
    }
  }

  onPageSizeChange(size: string | number): void {
    const newSize = typeof size === 'number' ? size : Number(size);
    if (!Number.isNaN(newSize) && newSize > 0 && newSize !== this.filter().pageSize) {
      this.go({pageSize: newSize});
    }
  }

  submitSearch(): void {
    this.go({searchTerm: this.searchInput().trim()});
  }

  onSourceChange(source: string): void {
    this.go({source});
  }

  /** A field cannot be asked to be both missing and present: choosing it on one side clears it on the other. */
  onMissingChange(fields: MissingFieldKey[]): void {
    this.go({missing: fields, present: this.filter().present.filter((k) => !fields.includes(k))});
  }

  onPresentChange(fields: MissingFieldKey[]): void {
    this.go({present: fields, missing: this.filter().missing.filter((k) => !fields.includes(k))});
  }

  /** Applies a preset in place of the "lacks" and "has" filters; choosing the active one again lifts it. */
  togglePreset(preset: FilterPreset): void {
    if (this.activePreset()?.id === preset.id) {
      this.go({missing: [], present: []});
    } else {
      this.go({missing: [...preset.missing], present: [...preset.present]});
    }
  }

  /** A click on a row opens the book, unless it landed on a link or a button of its own. */
  onRowClick(event: Event, book: ErroneousBookSearchItemDto): void {
    if (!isOnInteractiveElement(event)) {
      this.onView(book);
    }
  }

  removeChip(chip: FilterChip): void {
    const next = chip.remove(this.filter());
    this.go({...next, page: 0});
  }

  clearFilters(): void {
    this.go({searchTerm: '', source: '', missing: [], present: []});
  }

  toggleFilters(): void {
    this.filtersOpen.update((open) => !open);
  }

  onViewChange(view: ListView): void {
    this.view.set(view);
    try {
      localStorage.setItem(VIEW_STORAGE_KEY, view);
    } catch {
      // Storage can be blocked: the choice then only lasts for this visit.
    }
  }

  private readStoredView(): ListView {
    try {
      return localStorage.getItem(VIEW_STORAGE_KEY) === 'table' ? 'table' : 'cards';
    } catch {
      return 'cards';
    }
  }

  private isErrorDto(
    res: ErroneousBookSearchResponse | BookSearchErrorDto,
  ): res is BookSearchErrorDto {
    return (
      (res as BookSearchErrorDto)?.error !== undefined &&
      (res as BookSearchErrorDto)?.cause !== undefined
    );
  }
}
