import {TestBed} from '@angular/core/testing';
import {ActivatedRoute, convertToParamMap, ParamMap, provideRouter, Router} from '@angular/router';
import {BehaviorSubject, Observable, of, throwError} from 'rxjs';
import {ErroneousBooksComponent} from './erroneous-books.component';
import {BookSearchService} from '../../services/book-search.service';
import {ErroneousBookSearchItemDto} from '../../services/dtos/book-search/book-search.dto';

describe('ErroneousBooksComponent', () => {
  let search: ReturnType<typeof vi.fn>;
  let router: Router;

  const item = (id: string, missingFields: ErroneousBookSearchItemDto['missingFields']): ErroneousBookSearchItemDto => ({
    id,
    source: 'API',
    title: `Title ${id}`,
    authors: ['An Author'],
    isbn: '9780306406157',
    errors: [],
    missingFields,
  });

  async function setup(query: Record<string, string | string[]> = {}, items: ErroneousBookSearchItemDto[] = [], totalCount = items.length, answer?: () => Observable<unknown>) {
    const params$ = new BehaviorSubject<ParamMap>(convertToParamMap(query));
    search = vi.fn().mockReturnValue(
      of({items, currentPage: 0, pageSize: 10, totalCount, totalPages: items.length ? 1 : 0, hasNext: false, hasPrevious: false}),
    );
    if (answer) search.mockImplementationOnce(answer);
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: {queryParamMap: params$.asObservable(), snapshot: {queryParamMap: params$.value}},
        },
        {provide: BookSearchService, useValue: {searchErroneousBooks: search}},
      ],
    });
    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);

    const fixture = TestBed.createComponent(ErroneousBooksComponent);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return {fixture, component: fixture.componentInstance, element: fixture.nativeElement as HTMLElement, params$};
  }

  // The test environment has no usable localStorage: an in-memory one stands in for it.
  const stored = new Map<string, string>();

  beforeEach(() => {
    stored.clear();
    vi.stubGlobal('localStorage', {
      getItem: (key: string) => stored.get(key) ?? null,
      setItem: (key: string, value: string) => void stored.set(key, value),
      removeItem: (key: string) => void stored.delete(key),
    });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('describes only what the page offers: no re-scrape, which lives on the detail page', async () => {
    const {element} = await setup();

    const subtitle = element.querySelector('.subtitle')?.textContent ?? '';
    expect(subtitle).toContain('AI assistance');
    expect(subtitle.toLowerCase()).not.toContain('re-scrape');
  });

  it('offers no AI action in the list, in either view: it is started from the detail page', async () => {
    const {fixture, component, element} = await setup({}, [item('1', ['description'])]);

    expect(element.querySelector('app-book-card')).toBeTruthy();
    expect(element.textContent).not.toContain('AI Process');

    component.onViewChange('table');
    fixture.detectChanges();

    expect(element.querySelector('.erroneous-table')).toBeTruthy();
    expect(element.textContent).not.toContain('AI Process');
  });

  it('opens the detail page from a book, keeping where to come back to', async () => {
    const {component} = await setup({}, [item('1', ['description'])]);

    component.onView(item('1', ['description']));

    expect(router.navigate).toHaveBeenCalledWith(
      ['/erroneous-books', '1'],
      expect.objectContaining({state: expect.objectContaining({book: expect.objectContaining({id: '1'})})}),
    );
  });

  describe('the filter lives in the address', () => {
    it('asks the API for the filter that is in the address', async () => {
      await setup({
        q: 'kotlin',
        source: 'api',
        page: '2',
        size: '20',
        missing: ['description', 'cover'],
        present: ['isbn'],
      });

      expect(search).toHaveBeenCalledWith({
        searchTerm: 'kotlin',
        page: 2,
        pageSize: 20,
        source: 'API',
        missing: ['description', 'cover'],
        present: ['isbn'],
      });
    });

    it('changes the address, not a hidden state, when a filter changes, and starts on the first page', async () => {
      const {component} = await setup({page: '3', missing: ['description']});

      component.onSourceChange('API');

      expect(router.navigate).toHaveBeenCalledWith(
        [],
        expect.objectContaining({queryParams: {source: 'API', missing: ['description']}}),
      );
    });

    it('keeps the other filters when the page changes', async () => {
      const {component} = await setup({page: '1', missing: ['isbn']});

      component.firstPage();

      expect(router.navigate).toHaveBeenCalledWith([], expect.objectContaining({queryParams: {missing: ['isbn']}}));
    });

    it('turns the search box into a parameter', async () => {
      const {component} = await setup();

      component.searchInput.set('  dune ');
      component.submitSearch();

      expect(router.navigate).toHaveBeenCalledWith([], expect.objectContaining({queryParams: {q: 'dune'}}));
    });

    it('a field cannot be both asked missing and asked present', async () => {
      const {component} = await setup({present: ['isbn']});

      component.onMissingChange(['isbn']);

      expect(router.navigate).toHaveBeenCalledWith([], expect.objectContaining({queryParams: {missing: ['isbn']}}));
    });
  });

  describe('the quick filters', () => {
    const presetButton = (element: HTMLElement, label: string) =>
      Array.from(element.querySelectorAll<HTMLButtonElement>('.preset')).find((b) => b.textContent?.trim() === label)!;

    it('set the lacks and has filters in one click, starting on the first page', async () => {
      const {element} = await setup({page: '2', source: 'API'});

      presetButton(element, 'Needs a description').click();

      expect(router.navigate).toHaveBeenCalledWith(
        [],
        expect.objectContaining({
          queryParams: {source: 'API', missing: ['description'], present: ['title', 'authors', 'isbn']},
        }),
      );
    });

    it('show which one is on, and lift it when chosen again', async () => {
      const {element} = await setup({missing: ['cover']});

      expect(presetButton(element, 'No cover').getAttribute('aria-pressed')).toBe('true');
      expect(presetButton(element, 'No ISBN').getAttribute('aria-pressed')).toBe('false');

      presetButton(element, 'No cover').click();

      expect(router.navigate).toHaveBeenCalledWith([], expect.objectContaining({queryParams: {}}));
    });

    it('replace the filters of another preset rather than add to them', async () => {
      const {element} = await setup({missing: ['cover']});

      presetButton(element, 'No ISBN').click();

      expect(router.navigate).toHaveBeenCalledWith([], expect.objectContaining({queryParams: {missing: ['isbn']}}));
    });
  });

  describe('opening a book from the table', () => {
    const books = [item('a', ['description'])];

    async function tableSetup() {
      const ready = await setup({}, books);
      ready.component.onViewChange('table');
      ready.fixture.detectChanges();
      return ready;
    }
    const opened = () => (router.navigate as ReturnType<typeof vi.fn>).mock.calls.filter((c) => c[0][0] === '/erroneous-books');

    it('happens when the row is clicked', async () => {
      const {element} = await tableSetup();

      (element.querySelector('tbody tr .book-title') as HTMLElement).click();

      expect(opened()).toHaveLength(1);
    });

    it('happens once, not twice, when the View button is clicked', async () => {
      const {element} = await tableSetup();

      (element.querySelector('tbody tr .cell-actions button') as HTMLElement).click();

      expect(opened()).toHaveLength(1);
    });
  });

  describe('the active filters', () => {
    it('are shown as chips that can be removed one by one', async () => {
      const {component, element} = await setup({source: 'API', missing: ['description'], present: ['isbn']});

      const chips = Array.from(element.querySelectorAll('.filter-chip')).map((c) => c.textContent?.trim());
      expect(chips).toEqual(['Source: API', 'Lacks: Description', 'Has: ISBN']);

      component
        .activeChips()
        .filter((c) => c.id === 'missing-description')
        .forEach((c) => component.removeChip(c));

      expect(router.navigate).toHaveBeenCalledWith(
        [],
        expect.objectContaining({queryParams: {source: 'API', present: ['isbn']}}),
      );
    });

    it('can all be cleared at once, keeping the page size', async () => {
      const {component} = await setup({size: '20', source: 'API', missing: ['cover'], q: 'x'});

      component.clearFilters();

      expect(router.navigate).toHaveBeenCalledWith([], expect.objectContaining({queryParams: {size: '20'}}));
    });

    it('are not shown when there are none', async () => {
      const {element} = await setup();

      expect(element.querySelector('.chips-row')).toBeNull();
    });
  });

  describe('the count', () => {
    it('shows how many books are left to fix', async () => {
      const {element} = await setup({}, [item('a', ['description'])], 205296);

      expect(element.querySelector('.total-count')?.textContent?.replace(/\s+/g, ' ').trim()).toBe('205,296 books to fix');
    });

    it('says when it counts a filter', async () => {
      const {element} = await setup({missing: ['title']}, [item('a', ['title'])], 30);

      expect(element.querySelector('.total-count')?.textContent?.replace(/\s+/g, ' ').trim()).toBe(
        '30 books to fix with these filters',
      );
    });
  });

  describe('the "Lacks" and "Has" filters on a narrow screen', () => {
    it('are folded behind a button that says how many are on', async () => {
      const {fixture, element} = await setup({missing: ['description', 'isbn'], present: ['cover']}, []);
      const button = element.querySelector<HTMLButtonElement>('.filters-toggle')!;
      const panel = element.querySelector(`#${button.getAttribute('aria-controls')}`)!;
      expect(button.textContent?.trim()).toBe('Filters (3)');
      expect(button.getAttribute('aria-expanded')).toBe('false');
      expect(panel.classList).not.toContain('open');

      button.click();
      fixture.detectChanges();

      expect(button.getAttribute('aria-expanded')).toBe('true');
      expect(panel.classList).toContain('open');
      expect(panel.textContent).toContain('Lacks');
      expect(panel.textContent).toContain('Has');
    });

    it('show no number when none is on', async () => {
      const {element} = await setup({}, []);

      expect(element.querySelector('.filters-toggle')?.textContent?.trim()).toBe('Filters');
    });
  });

  describe('the table view', () => {
    const books = [item('a', ['description', 'isbn']), item('b', ['authors'])];

    it('shows each book with what it lacks, once the table is chosen', async () => {
      const {fixture, component, element} = await setup({}, books);
      expect(element.querySelector('table.erroneous-table')).toBeNull();

      component.onViewChange('table');
      fixture.detectChanges();

      const rows = Array.from(element.querySelectorAll('table.erroneous-table tbody tr'));
      expect(rows).toHaveLength(2);
      expect(rows[0].textContent).toContain('Title a');
      expect(Array.from(rows[0].querySelectorAll('.missing-chip')).map((c) => c.textContent?.trim())).toEqual([
        'Description',
        'ISBN',
      ]);
      expect(rows[1].textContent).toContain('Authors');
    });

    it('names the column of each fact, for the cards it becomes on a phone', async () => {
      const {fixture, component, element} = await setup({}, books);
      component.onViewChange('table');
      fixture.detectChanges();

      const columns = Array.from(element.querySelectorAll('thead th')).map((th) => th.textContent?.trim());
      const cells = Array.from(element.querySelectorAll<HTMLElement>('tbody tr:first-child td'));
      expect(columns).toEqual(['Book', 'Source', 'ISBN', 'Lacks', 'Actions']);
      expect(cells.map((td) => td.dataset['label'])).toEqual([undefined, 'Source', 'ISBN', 'Lacks', undefined]);
      expect(cells[0].classList).toContain('row-title');
      expect(cells[4].classList).toContain('row-action');
    });

    it('is remembered for the next visit', async () => {
      const first = await setup({}, books);
      first.component.onViewChange('table');
      TestBed.resetTestingModule();

      const second = await setup({}, books);

      expect(second.component.view()).toBe('table');
      expect(second.element.querySelector('table.erroneous-table')).not.toBeNull();
    });
  });

  it('passes the address of the filtered list to the book it opens, so the way back keeps the filter', async () => {
    const {component} = await setup({missing: ['description']}, [item('a', ['description'])]);
    vi.spyOn(router, 'url', 'get').mockReturnValue('/erroneous-books?missing=description');

    component.onView(item('a', ['description']));

    expect(router.navigate).toHaveBeenCalledWith(
      ['/erroneous-books', 'a'],
      {state: {book: expect.objectContaining({id: 'a'}), returnTo: '/erroneous-books?missing=description'}},
    );
  });

  describe.each([
    ['the server cannot be reached', () => throwError(() => new Error('offline'))],
    ['the server answers with an error', () => of({error: 'Search failed', cause: 'database'})],
  ])('when the list does not come: %s', (_case, answer) => {
    it('says so, never that there is nothing, and tries again', async () => {
      const {fixture, element} = await setup({}, [item('1', ['cover'])], 1, answer);
      expect(element.querySelector('[role="alert"]')?.textContent).toContain('The erroneous books cannot be loaded');
      expect(element.textContent).not.toContain('No erroneous books found');
      expect(element.textContent).not.toMatch(/\b0 (books|matching)/);

      element.querySelector<HTMLButtonElement>('app-load-failed button')!.click();
      await fixture.whenStable();
      fixture.detectChanges();
      expect(search).toHaveBeenCalledTimes(2);
      expect(element.querySelector('app-load-failed')).toBeNull();
      expect(element.textContent).toContain('Title 1');
    });
  });
});
