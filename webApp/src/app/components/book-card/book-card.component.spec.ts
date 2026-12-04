import {TestBed} from '@angular/core/testing';
import {signal} from '@angular/core';
import {BookCardComponent} from './book-card.component';
import {SupabaseService} from '../../services/supabase.service';
import {BookSearchItemDto, ErroneousBookSearchItemDto} from '../../services/dtos/book-search/book-search.dto';

describe('BookCardComponent', () => {
  const searchItem: BookSearchItemDto = {
    id: 'book-1',
    source: 'API',
    title: 'Dune Messiah',
    cover: null,
    categories: ['Science Fiction'],
    isbn: '9780441172696',
    authors: ['Frank Herbert'],
  };

  let isAdmin = signal(false);

  beforeEach(async () => {
    isAdmin = signal(false);
    await TestBed.configureTestingModule({
      imports: [BookCardComponent],
      providers: [{provide: SupabaseService, useValue: {isAdmin}}],
    }).compileComponents();
  });

  /** The text of the "Language" line of a card showing [book]. */
  function languageShown(book: BookSearchItemDto): string {
    const fixture = TestBed.createComponent(BookCardComponent);
    fixture.componentRef.setInput('book', book);
    fixture.componentRef.setInput('showErrors', false);
    fixture.detectChanges();
    const pill = (fixture.nativeElement as HTMLElement).querySelector('.lang-pill');
    return pill?.textContent?.trim() ?? '';
  }

  /** The rendered card of [book]. */
  function render(book: BookSearchItemDto | ErroneousBookSearchItemDto): HTMLElement {
    const fixture = TestBed.createComponent(BookCardComponent);
    fixture.componentRef.setInput('book', book);
    fixture.componentRef.setInput('showErrors', false);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it("falls back to the source's own link when a copied cover fails, then to the placeholder", () => {
    const copy = '/storage/v1/object/public/images/books-cover/a.png';
    const link = 'https://www.gutenberg.org/cache/epub/345/pg345.cover.medium.jpg';
    const img = render({...searchItem, cover: copy, originalCover: link}).querySelector('img.cover-image') as HTMLImageElement;

    expect(img.getAttribute('src')).toBe(copy);
    img.dispatchEvent(new Event('error'));
    expect(img.src).toBe(link);
    img.dispatchEvent(new Event('error'));
    expect(img.src).toContain('data:image/svg+xml');
  });

  it('shows the placeholder at once when a cover fails and there is no original', () => {
    const img = render({...searchItem, cover: 'https://img.example/gone.jpg'}).querySelector('img.cover-image') as HTMLImageElement;

    img.dispatchEvent(new Event('error'));
    expect(img.src).toContain('data:image/svg+xml');
  });

  const erroneous: ErroneousBookSearchItemDto = {
    id: 'bad-1',
    source: 'SCRAP',
    title: 'A Broken Record',
    authors: ['An Author'],
    errors: [{type: 'VALIDATION', message: 'Description is missing'}],
    missingFields: ['description', 'cover'],
  };

  describe('opening the book', () => {
    function opened(click: (card: HTMLElement) => void, book: BookSearchItemDto | ErroneousBookSearchItemDto = erroneous): number {
      const fixture = TestBed.createComponent(BookCardComponent);
      fixture.componentRef.setInput('book', book);
      fixture.componentRef.setInput('showErrors', true);
      const emitted = vi.fn();
      fixture.componentInstance.view.subscribe(emitted);
      fixture.detectChanges();
      click(fixture.nativeElement as HTMLElement);
      return emitted.mock.calls.length;
    }

    it('happens when the card is clicked anywhere', () => {
      expect(opened((card) => (card.querySelector('.book-title') as HTMLElement).click())).toBe(1);
    });

    it('happens once, not twice, when the button is clicked', () => {
      expect(opened((card) => (card.querySelector('.actions button') as HTMLElement).click())).toBe(1);
    });

    it('does not happen on the errors fold-out, which has its own action', () => {
      expect(opened((card) => (card.querySelector('.errors-summary') as HTMLElement).click())).toBe(0);
    });

    it('does not happen on the link to the original page', () => {
      const withLink = {...erroneous, detailUrl: 'https://example.com/book'};
      const fixture = TestBed.createComponent(BookCardComponent);
      fixture.componentRef.setInput('book', withLink);
      isAdmin.set(true);
      const emitted = vi.fn();
      fixture.componentInstance.view.subscribe(emitted);
      fixture.detectChanges();

      const link = (fixture.nativeElement as HTMLElement).querySelector('.source-link') as HTMLElement;
      link.addEventListener('click', (e) => e.preventDefault());
      link.click();

      expect(emitted).not.toHaveBeenCalled();
    });
  });

  it('has no AI action: the card only opens the book', () => {
    for (const book of [searchItem, erroneous]) {
      const card = render(book);
      expect(card.textContent).not.toContain('AI Process');
      expect(card.textContent).toContain('View Details');
    }
  });

  it('says at a glance what an erroneous record lacks, named as on the list page', () => {
    const chips = Array.from(render(erroneous).querySelectorAll('.missing-chip')).map((c) => c.textContent?.trim());

    expect(chips).toEqual(['Description', 'Cover']);
    expect(render(searchItem).querySelector('.missing-chip')).toBeNull();
  });

  it('does not show a language row for an erroneous record, which has none, but keeps it for a valid book', () => {
    const labels = (card: HTMLElement) => Array.from(card.querySelectorAll('.label')).map((l) => l.textContent?.trim());

    expect(labels(render(erroneous))).not.toContain('Language');
    expect(labels(render({...searchItem, language: 'en'}))).toContain('Language');
  });

  it('shows the language a search result carries', () => {
    expect(languageShown({...searchItem, language: 'en'})).toBe('en');
    expect(languageShown({...searchItem, language: 'fr'})).toBe('fr');
  });

  it('shows a dash, not a guess, when the language is not known', () => {
    expect(languageShown(searchItem)).toBe('-');
    expect(languageShown({...searchItem, language: null})).toBe('-');
    expect(languageShown({...searchItem, language: ''})).toBe('-');
  });
});
