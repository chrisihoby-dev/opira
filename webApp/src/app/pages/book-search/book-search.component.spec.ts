import {signal} from '@angular/core';
import {TestBed} from '@angular/core/testing';
import {ActivatedRoute, convertToParamMap, ParamMap, provideRouter, Router} from '@angular/router';
import {BehaviorSubject, Observable, of, throwError} from 'rxjs';
import {BookSearchComponent} from './book-search.component';
import {BookSearchService} from '../../services/book-search.service';
import {SupabaseService} from '../../services/supabase.service';
import {BookFacetsDto, BookSearchItemDto} from '../../services/dtos/book-search/book-search.dto';

const facets: BookFacetsDto = {
  languages: [
    {value: 'en', count: 40, label: 'en'},
    {value: 'fr', count: 7, label: 'fr'},
  ],
  decades: [
    {value: '1990', count: 12, label: '1990s'},
    {value: '2000', count: 30, label: '2000s'},
  ],
  categories: [{value: 'fiction', count: 20, label: 'Fiction'}],
  authors: [{value: 'Ann Author', count: 5, label: 'Ann Author'}],
};

const book = (id: string): BookSearchItemDto => ({
  id,
  source: 'API',
  title: `Title ${id}`,
  categories: ['Fiction'],
  authors: ['Ann Author'],
  isbn: '9780306406157',
});

describe('BookSearchComponent', () => {
  let search: ReturnType<typeof vi.fn>;
  let router: Router;

  async function setup(
    query: Record<string, string | string[]> = {},
    options: {items?: BookSearchItemDto[]; facets?: BookFacetsDto | null; admin?: boolean; answer?: () => Observable<unknown>} = {},
  ) {
    const items = options.items ?? [book('1'), book('2')];
    const params$ = new BehaviorSubject<ParamMap>(convertToParamMap(query));
    search = vi.fn().mockReturnValue(
      of({
        items,
        currentPage: 0,
        pageSize: 10,
        totalCount: items.length,
        totalPages: items.length ? 1 : 0,
        hasNext: false,
        hasPrevious: false,
        facets: options.facets === undefined ? facets : options.facets,
      }),
    );
    if (options.answer) search.mockImplementationOnce(options.answer);
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {provide: ActivatedRoute, useValue: {queryParamMap: params$.asObservable(), snapshot: {queryParamMap: params$.value}}},
        {provide: BookSearchService, useValue: {searchBooks: search}},
        {provide: SupabaseService, useValue: {isAdmin: signal(options.admin ?? false)}},
      ],
    });
    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);

    const fixture = TestBed.createComponent(BookSearchComponent);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return {fixture, component: fixture.componentInstance, element: fixture.nativeElement as HTMLElement};
  }

  const navigatedTo = () => (router.navigate as ReturnType<typeof vi.fn>).mock.calls.at(-1)![1].queryParams;
  /** The text of each match, its parts (name, count) separated by a space as the flex gap shows them. */
  const texts = (element: HTMLElement, selector: string) =>
    Array.from(element.querySelectorAll(selector)).map((e) =>
      e.children.length > 0 && e.matches('.facet-option')
        ? Array.from(e.querySelectorAll('span')).map((part) => part.textContent?.trim()).join(' ')
        : e.textContent?.replace(/\s+/g, ' ').trim(),
    );

  describe('asking the API', () => {
    it('asks for the facets with the search that is in the address', async () => {
      await setup({
        q: 'war',
        page: '2',
        pageSize: '20',
        language: ['en', 'fr'],
        category: 'fiction',
        author: 'Ann Author',
        yearFrom: '1990',
        yearTo: '1999',
      });

      expect(search).toHaveBeenCalledWith({
        searchTerm: 'war',
        page: 2,
        pageSize: 20,
        source: '',
        languages: ['en', 'fr'],
        categories: ['fiction'],
        authors: ['Ann Author'],
        yearFrom: 1990,
        yearTo: 1999,
        facets: true,
      });
    });

    it('never sends a value the server refuses, even from an address typed by hand', async () => {
      await setup({page: '-4', pageSize: '5000', yearFrom: '3000', yearTo: '1000'});

      expect(search).toHaveBeenCalledWith(
        expect.objectContaining({page: 0, pageSize: 10, yearFrom: 1000, yearTo: 3000}),
      );
    });

    it('sends the source filter only for an admin', async () => {
      await setup({source: 'API'});
      expect(search).toHaveBeenCalledWith(expect.objectContaining({source: ''}));

      TestBed.resetTestingModule();
      await setup({source: 'API'}, {admin: true});
      expect(search).toHaveBeenCalledWith(expect.objectContaining({source: 'API'}));
    });
  });

  describe('the filter panel', () => {
    it('shows the four groups with their counts', async () => {
      const {element} = await setup();

      expect(texts(element, '.facet-title')).toEqual(['Language', 'Decade', 'Category', 'Author']);
      expect(texts(element, '.facet-option')).toEqual([
        'English 40',
        'French 7',
        '1990s 12',
        '2000s 30',
        'Fiction 20',
        'Ann Author 5',
      ]);
    });

    it('marks what the address chooses, and shows it as a chip', async () => {
      const {element} = await setup({language: 'fr', yearFrom: '1990', yearTo: '1999'});

      expect(texts(element, '.facet-option.selected')).toEqual(['French 7', '1990s 12']);
      expect(texts(element, '.filter-chip')).toEqual(['French', '1990s']);
    });

    it('is left out when the server sent no facets, and the results still show', async () => {
      const {element} = await setup({}, {facets: null});

      expect(element.querySelector('.facet-panel')).toBeNull();
      expect(element.querySelector('.filters-toggle')).toBeNull();
      expect(element.querySelectorAll('app-book-card')).toHaveLength(2);
    });

    it('keeps a chosen value the server no longer lists, so it can be removed', async () => {
      const {element} = await setup({author: 'Someone Else'});

      expect(texts(element, '.facet-option.selected')).toEqual(['Someone Else']);
      expect(texts(element, '.filter-chip')).toEqual(['Someone Else']);
    });
  });

  describe('choosing', () => {
    it('adds a value to the address and goes back to the first page', async () => {
      const {component} = await setup({page: '3', language: 'en'});

      component.toggleFacet('languages', 'fr');

      expect(navigatedTo()).toEqual({page: undefined, language: ['en', 'fr']});
    });

    it('removes a value that is already chosen', async () => {
      const {component} = await setup({language: 'en'});

      component.toggleFacet('languages', 'en');

      expect(navigatedTo()).toEqual({});
    });

    it('chooses a decade as a year range, and the same decade again clears it', async () => {
      const {component} = await setup();
      component.toggleFacet('decades', '1990');
      expect(navigatedTo()).toEqual({yearFrom: '1990', yearTo: '1999'});

      TestBed.resetTestingModule();
      const again = await setup({yearFrom: '1990', yearTo: '1999'});
      again.component.toggleFacet('decades', '1990');
      expect(navigatedTo()).toEqual({});
    });

    it('keeps the filters when a new search is made, and the search when a filter is removed', async () => {
      const {component} = await setup({q: 'war', language: 'en', author: 'Ann Author'});

      component.searchTerm.set('  peace ');
      component.submitSearch();
      expect(navigatedTo()).toEqual({q: 'peace', language: ['en'], author: ['Ann Author']});

      const chip = component.chips().find((c) => c.id === 'language:en')!;
      component.removeChip(chip);
      expect(navigatedTo()).toEqual({q: 'war', author: ['Ann Author']});
    });

    it('clears all the filters but keeps the search', async () => {
      const {component} = await setup({q: 'war', language: 'en', yearFrom: '1990', yearTo: '1999'});

      component.clearFilters();

      expect(navigatedTo()).toEqual({q: 'war'});
    });

    it('turns the page inside the same filters', async () => {
      const {component} = await setup({q: 'war', language: 'en', pageSize: '20'});

      component.onPageSizeChange(50);
      expect(navigatedTo()).toEqual({q: 'war', language: ['en'], pageSize: '50'});

      component.onPageSizeChange(1000);
      expect(router.navigate).toHaveBeenCalledTimes(1);
    });
  });

  describe('when nothing matches', () => {
    it('offers to clear the filters when some are set', async () => {
      const {element, component} = await setup({language: 'ja'}, {items: [], facets: null});

      expect(element.querySelector('.empty-card')?.textContent).toContain('with these filters');
      const clear = element.querySelector<HTMLButtonElement>('.empty-action')!;
      clear.click();

      expect(navigatedTo()).toEqual({});
      expect(component.narrowed()).toBe(true);
    });

    it('keeps the plain message when no filter is set', async () => {
      const {element} = await setup({q: 'zzzz'}, {items: [], facets: null});

      expect(element.querySelector('.empty-action')).toBeNull();
      expect(element.querySelector('.empty-card')?.textContent).toContain('No books found');
    });
  });

  describe('on a narrow screen', () => {
    it('opens the panel with the Filters button', async () => {
      const {fixture, component, element} = await setup();
      const toggle = element.querySelector<HTMLButtonElement>('.filters-toggle')!;

      expect(toggle.getAttribute('aria-expanded')).toBe('false');
      expect(element.querySelector('.facet-panel')!.classList.contains('open')).toBe(false);

      toggle.click();
      fixture.detectChanges();

      expect(component.filtersOpen()).toBe(true);
      expect(toggle.getAttribute('aria-expanded')).toBe('true');
      expect(element.querySelector('.facet-panel')!.classList.contains('open')).toBe(true);
    });

    it('shows how many filters are active on the button', async () => {
      const {element} = await setup({language: 'en', author: 'Ann Author'});

      expect(element.querySelector('.filters-toggle')!.textContent).toContain('(2)');
    });
  });

  describe.each([
    ['the server cannot be reached', () => throwError(() => new Error('offline'))],
    ['the server answers with an error', () => of({error: 'Search failed', cause: 'database'})],
  ])('when the list does not come: %s', (_case, answer) => {
    it('says so, never that there is nothing, and tries again', async () => {
      const {fixture, element} = await setup({q: 'war'}, {answer});
      expect(element.querySelector('[role="alert"]')?.textContent).toContain('The catalog cannot be reached');
      expect(element.textContent).not.toContain('No books found');
      expect(element.querySelector('.total-count')).toBeNull();
      expect(element.querySelector('app-paginator')).toBeNull();

      element.querySelector<HTMLButtonElement>('app-load-failed button')!.click();
      await fixture.whenStable();
      fixture.detectChanges();
      expect(search).toHaveBeenCalledTimes(2);
      expect(element.querySelector('app-load-failed')).toBeNull();
      expect(element.querySelectorAll('app-book-card').length).toBe(2);
    });
  });
});
