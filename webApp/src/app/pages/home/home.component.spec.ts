import {ViewportScroller} from '@angular/common';
import {ComponentFixture, TestBed} from '@angular/core/testing';
import {ActivatedRoute, NavigationEnd, provideRouter, Router, Scroll} from '@angular/router';
import {NEVER, Observable, of, Subject, throwError} from 'rxjs';
import {HomeComponent} from './home.component';
import {BookSearchService} from '../../services/book-search.service';
import {BookSearchItemDto} from '../../services/dtos/book-search/book-search.dto';

const book = (id: string, more: Partial<BookSearchItemDto> = {}): BookSearchItemDto => ({
  id,
  source: 'API',
  title: `Title ${id}`,
  categories: ['Fiction'],
  authors: ['Ann Author'],
  ...more,
});

const subjects = ['Novels', 'Adventure', 'Crime', 'Poetry', 'Essays', 'Romance'].map((label, index) => ({
  value: label.toLowerCase(),
  label,
  count: 30 - index,
}));

const answer = (items: BookSearchItemDto[], facets: object | null = {languages: [], decades: [], authors: [], categories: subjects}) => ({
  items,
  currentPage: 0,
  pageSize: 12,
  totalCount: items.length ? 36 : 0,
  totalPages: items.length ? 3 : 0,
  hasNext: items.length > 0,
  hasPrevious: false,
  facets,
});

describe('HomeComponent', () => {
  let search: ReturnType<typeof vi.fn>;
  let navigate: ReturnType<typeof vi.spyOn>;
  const jump = vi.fn();

  async function setup(response: Observable<unknown>, queryParams: Record<string, string> = {}) {
    search = vi.fn().mockReturnValue(response);
    jump.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {provide: ActivatedRoute, useValue: {snapshot: {queryParams}}},
        {provide: BookSearchService, useValue: {searchBooks: search}},
        {provide: ViewportScroller, useValue: {scrollToAnchor: jump}},
      ],
    });
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const fixture = TestBed.createComponent(HomeComponent);
    fixture.detectChanges();
    const isWaiting = response === NEVER || response instanceof Subject;
    if (!isWaiting) await fixture.whenStable();
    fixture.detectChanges();
    return {fixture, page: fixture.nativeElement as HTMLElement};
  }

  const texts = (page: HTMLElement, selector: string) =>
    [...page.querySelectorAll(selector)].map((e) => e.textContent?.replace(/\s+/g, ' ').trim());

  it('fills the page with one request: the books, the subjects and the total', async () => {
    const {page} = await setup(of(answer([book('1'), book('2')])));

    expect(search).toHaveBeenCalledTimes(1);
    expect(search).toHaveBeenCalledWith({page: 0, pageSize: 12, facets: true});
    expect(texts(page, '.book-title')).toEqual(['Title 1', 'Title 2']);
    expect(texts(page, 'a.subject')).toEqual(['Novels 30', 'Adventure 29', 'Crime 28', 'Poetry 27', 'Essays 26']);
    expect(texts(page, '.section-head a')).toEqual(['See all 36 books']);
  });

  it('offers no "See all" when the page already shows every book', async () => {
    const {page} = await setup(of({...answer([book('1')]), totalCount: 1}));

    expect(texts(page, '.book-title')).toEqual(['Title 1']);
    expect(page.querySelector('.section-head a')).toBeNull();
  });

  it('links a book to its page and a subject to the search on that subject', async () => {
    const {page} = await setup(of(answer([book('1')])));

    expect(page.querySelector('a.book')?.getAttribute('href')).toBe('/books/1');
    expect(page.querySelector('a.subject')?.getAttribute('href')).toBe('/search?category=novels');
  });

  it('says "Free download" only for a book that has a file', async () => {
    const {page} = await setup(
      of(answer([book('1', {downloadLinks: {EPUB: 'https://books.example/1.epub'}}), book('2', {downloadLinks: {}}), book('3')])),
    );

    expect([...page.querySelectorAll('a.book')].map((card) => card.querySelector('.download') !== null)).toEqual([true, false, false]);
  });

  it('shows the books without subjects when the server could not count them', async () => {
    const {page} = await setup(of(answer([book('1')], null)));

    expect(texts(page, '.book-title')).toEqual(['Title 1']);
    expect(page.querySelector('.subjects')).toBeNull();
  });

  it('shows that it is loading until the answer comes', async () => {
    const {page} = await setup(NEVER);

    expect(page.querySelector('[aria-busy="true"]')).not.toBeNull();
    expect(texts(page, '[role=status]')).toEqual(['Loading the books']);
  });

  it('says that the catalog is empty when it is', async () => {
    const {page} = await setup(of(answer([])));

    expect(texts(page, '.message h3')).toEqual(['No books yet']);
    expect(page.querySelector('.message button')).toBeNull();
  });

  it.each([
    ['the server cannot be reached', throwError(() => new Error('offline'))],
    ['the server answers with an error', of({error: 'Search failed', cause: 'database'})],
    ['the error has no body', of(null)],
  ])('never calls the catalog empty when %s', async (_case, response) => {
    const {page} = await setup(response);

    expect(texts(page, '[role=alert] h3')).toEqual(['The catalog cannot be reached']);
    expect(page.textContent).not.toContain('No books yet');
  });

  it('asks again with "Try again", and then shows the books', async () => {
    const {fixture, page} = await setup(throwError(() => new Error('offline')));
    search.mockReturnValue(of(answer([book('1')])));

    page.querySelector<HTMLButtonElement>('.message button')?.click();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(search).toHaveBeenCalledTimes(2);
    expect(texts(page, '.book-title')).toEqual(['Title 1']);
  });

  it.each([
    ['  jane austen ', {q: 'jane austen'}],
    ['   ', {}],
  ])('opens the search with what was typed (%j)', async (typed, queryParams) => {
    const {page} = await setup(of(answer([book('1')])));
    const input = page.querySelector('input') as HTMLInputElement;
    input.value = typed;
    input.dispatchEvent(new Event('input'));

    page.querySelector('form')?.dispatchEvent(new Event('submit', {cancelable: true}));

    expect(navigate).toHaveBeenCalledWith(['/search'], {queryParams});
  });

  it("falls back to the source's own cover, then to the placeholder", async () => {
    const original = 'https://www.gutenberg.org/cache/epub/345/pg345.cover.medium.jpg';
    const {page} = await setup(of(answer([book('1', {cover: `/storage/v1/object/public/images/books-cover/${'a'.repeat(64)}.png`, originalCover: original})])));
    const img = page.querySelector('.cover img') as HTMLImageElement;

    img.dispatchEvent(new Event('error'));
    expect(img.src).toBe(original);
    img.dispatchEvent(new Event('error'));
    expect(img.src).toContain('data:image/svg+xml');
  });

  it('shows the placeholder for a cover address that is not a picture link', async () => {
    const {page} = await setup(of(answer([book('1', {cover: 'javascript:alert(1)'}), book('2')])));

    for (const img of page.querySelectorAll<HTMLImageElement>('.cover img')) {
      expect(img.src).toContain('data:image/svg+xml');
    }
  });

  describe('when a link leads to one of its sections', () => {
    afterEach(() => vi.useRealTimers());

    /** What the router says once it has jumped to [section]. */
    const jumpTo = (section: string, fixture: ComponentFixture<unknown>) => {
      const end = new NavigationEnd(1, '/home', '/home');
      (TestBed.inject(Router).events as Subject<unknown>).next(new Scroll(end, null, section));
      fixture.detectChanges();
    };
    const outlined = (page: HTMLElement) => [...page.querySelectorAll('.landed')].map((section) => section.id);

    it('outlines that section for a moment', async () => {
      const {fixture, page} = await setup(of(answer([book('1')])));
      vi.useFakeTimers();
      expect(outlined(page)).toEqual([]);

      jumpTo('how-it-works', fixture);
      expect(outlined(page)).toEqual(['how-it-works']);
      jumpTo('contacts', fixture);
      expect(outlined(page)).toEqual(['contacts']);

      vi.advanceTimersByTime(2500);
      fixture.detectChanges();
      expect(outlined(page)).toEqual([]);
    });

    it('goes there again when the books arrive just after and push it down', async () => {
      const books = new Subject<unknown>();
      const {fixture} = await setup(books);

      jumpTo('contacts', fixture);
      expect(jump).not.toHaveBeenCalled();
      books.next(answer([book('1')]));
      await vi.waitFor(() => {
        fixture.detectChanges();
        expect(jump.mock.calls).toEqual([['contacts']]);
      });
    });

    it('leaves the page where it is when nobody asked for a section', async () => {
      await setup(of(answer([book('1')])));

      expect(jump).not.toHaveBeenCalled();
    });
  });

  it('says where to write', async () => {
    const {page} = await setup(of(answer([])));

    expect(texts(page, '#contacts h2')).toEqual(['Contact']);
    expect(page.querySelector('#contacts a')?.getAttribute('href')).toBe('https://github.com/chrisihoby-dev/opira/issues');
  });

  it('sends a failed Google sign-in to the login page', async () => {
    await setup(of(answer([])), {error: 'access_denied', error_description: 'Access denied'});

    expect(navigate).toHaveBeenCalledWith(['/login'], {queryParams: {oauthError: 'Authentication failed. Please try signing in again.'}, replaceUrl: true});
  });
});
