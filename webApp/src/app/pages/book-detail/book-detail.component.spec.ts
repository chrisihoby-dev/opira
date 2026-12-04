import {TestBed} from '@angular/core/testing';
import {provideRouter, Router} from '@angular/router';
import {signal} from '@angular/core';
import {of} from 'rxjs';
import {BookDetailComponent} from './book-detail.component';
import {BookService} from '../../services/book.service';
import {SupabaseService} from '../../services/supabase.service';
import {BookDto} from '../../services/dtos/book/book.dto';

describe('BookDetailComponent', () => {
  let mockBookService: {
    getBookById: ReturnType<typeof vi.fn>;
  };
  let isAdminSignal: ReturnType<typeof signal<boolean>>;
  let mockSupabase: {
    isAdmin: typeof isAdminSignal;
  };
  let router: Router;

  const mockBook: BookDto = {
    id: 'book-123',
    title: 'Dune Messiah',
    authors: ['Frank Herbert'],
    categories: ['Science Fiction'],
    description: 'A sci-fi masterpiece continuation of Dune.',
    cover: 'https://images.example.com/dune.jpg',
    isbn: '9780441172696',
    language: 'en',
    pageCount: 256,
    publishedDate: '1969',
    type: 'apiBookDto',
    previewLink: 'https://books.google.com/preview/dune',
  };

  beforeEach(async () => {
    mockBookService = {
      getBookById: vi.fn().mockReturnValue(of(mockBook)),
    };
    isAdminSignal = signal<boolean>(false);
    mockSupabase = {
      isAdmin: isAdminSignal,
    };

    await TestBed.configureTestingModule({
      imports: [BookDetailComponent],
      providers: [
        {provide: BookService, useValue: mockBookService},
        {provide: SupabaseService, useValue: mockSupabase},
        provideRouter([]),
      ],
    }).compileComponents();

    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockImplementation(async () => true);
    vi.spyOn(router, 'navigateByUrl').mockImplementation(async () => true);
  });

  it('should create the component', () => {
    const fixture = TestBed.createComponent(BookDetailComponent);
    const component = fixture.componentInstance;
    expect(component).toBeTruthy();
  });

  it('should render book details for public users', async () => {
    const fixture = TestBed.createComponent(BookDetailComponent);
    fixture.componentInstance['bookResource']['set']?.(mockBook);
    fixture.detectChanges();
    await fixture.whenStable();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('.book-title')?.textContent).toContain('Dune Messiah');
    expect(compiled.querySelector('.byline')?.textContent).toContain('Frank Herbert');
    expect(compiled.querySelector('.category-pill')?.textContent).toContain('Science Fiction');
    expect(compiled.querySelector('.synopsis-content')?.textContent).toContain(
      'A sci-fi masterpiece',
    );
    expect(compiled.querySelector('.preview-action-btn')).toBeTruthy();
  });

  it('shows a cover stored on the stack from its path, and the placeholder for a cover it cannot show', async () => {
    const stored =
      '/storage/v1/object/public/images/books-cover/ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad.png';
    const coverOf = async (cover: string) => {
      const fixture = TestBed.createComponent(BookDetailComponent);
      fixture.componentInstance['bookResource']['set']?.({...mockBook, cover});
      fixture.detectChanges();
      await fixture.whenStable();
      return (fixture.nativeElement as HTMLElement).querySelector('.cover-image')?.getAttribute('src');
    };

    expect(await coverOf(stored)).toBe(stored);
    expect(await coverOf('data:image/png;base64,iVBORw0KGgo=')).toContain('data:image/svg+xml');
  });

  it("falls back to the source's own link when a copied cover fails, then to the placeholder", async () => {
    const copy =
      '/storage/v1/object/public/images/books-cover/ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad.png';
    const link = 'https://www.gutenberg.org/cache/epub/345/pg345.cover.medium.jpg';
    const fixture = TestBed.createComponent(BookDetailComponent);
    fixture.componentInstance['bookResource']['set']?.({...mockBook, cover: copy, originalCover: link});
    fixture.detectChanges();
    await fixture.whenStable();
    const img = (fixture.nativeElement as HTMLElement).querySelector('.cover-image') as HTMLImageElement;

    expect(img.getAttribute('src')).toBe(copy);
    img.dispatchEvent(new Event('error'));
    expect(img.src).toBe(link);
    img.dispatchEvent(new Event('error'));
    expect(img.src).toContain('data:image/svg+xml');
  });

  it('labels a synopsis written by AI, and only that', async () => {
    const aiBook: BookDto = {...mockBook, descriptionAiWritten: true};
    const fixture = TestBed.createComponent(BookDetailComponent);
    fixture.componentInstance['bookResource']['set']?.(aiBook);
    fixture.detectChanges();
    await fixture.whenStable();

    const note = (fixture.nativeElement as HTMLElement).querySelector('.ai-note');
    expect(note?.textContent).toContain('Summary written by AI, not verified');
    expect(note?.getAttribute('role')).toBe('note');
  });

  it('shows no label for a synopsis a person or a catalog wrote', async () => {
    const fixture = TestBed.createComponent(BookDetailComponent);
    fixture.componentInstance['bookResource']['set']?.(mockBook);
    fixture.detectChanges();
    await fixture.whenStable();

    expect((fixture.nativeElement as HTMLElement).querySelector('.ai-note')).toBeNull();
  });

  it('shows no label when there is no synopsis to label', async () => {
    const fixture = TestBed.createComponent(BookDetailComponent);
    fixture.componentInstance['bookResource']['set']?.({...mockBook, description: null, descriptionAiWritten: true});
    fixture.detectChanges();
    await fixture.whenStable();

    expect((fixture.nativeElement as HTMLElement).querySelector('.ai-note')).toBeNull();
  });

  it('shows the language of the book, and a dash instead of a guessed English when there is none', async () => {
    const languageShown = async (book: BookDto): Promise<string> => {
      const fixture = TestBed.createComponent(BookDetailComponent);
      fixture.componentInstance['bookResource']['set']?.(book);
      fixture.detectChanges();
      await fixture.whenStable();
      return (fixture.nativeElement as HTMLElement).querySelector('.lang-pill')?.textContent?.trim() ?? '';
    };

    expect(await languageShown(mockBook)).toBe('en');
    expect(await languageShown({...mockBook, language: 'fr'})).toBe('fr');
    expect(await languageShown({...mockBook, language: null})).toBe('-');
    expect(await languageShown({...mockBook, language: undefined})).toBe('-');
  });

  it('should hide edit button and admin strip for non-admin users', async () => {
    isAdminSignal.set(false);
    const fixture = TestBed.createComponent(BookDetailComponent);
    fixture.componentInstance['bookResource']['set']?.(mockBook);
    fixture.detectChanges();
    await fixture.whenStable();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('.edit-btn')).toBeNull();
    expect(compiled.querySelector('.admin-strip')).toBeNull();
  });

  it('should display edit button and admin strip for admin users', async () => {
    isAdminSignal.set(true);
    const fixture = TestBed.createComponent(BookDetailComponent);
    fixture.componentInstance['bookResource']['set']?.(mockBook);
    fixture.detectChanges();
    await fixture.whenStable();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('.edit-btn')).toBeTruthy();
    expect(compiled.querySelector('.admin-strip')).toBeTruthy();
  });

  it('should navigate back to /search when onBack is called without returnTo state', () => {
    const fixture = TestBed.createComponent(BookDetailComponent);
    const component = fixture.componentInstance;
    component.onBack();
    expect(router.navigate).toHaveBeenCalledWith(['/search']);
  });

  it('should render download formats for simple users when downloadLinks are available', async () => {
    isAdminSignal.set(false);
    const bookWithDownloads: BookDto = {
      ...mockBook,
      downloadLinks: {
        EPUB3: 'https://example.com/books/dune.epub',
        Kindle: 'https://example.com/books/dune.mobi',
        PDF: 'https://example.com/books/dune.pdf',
      },
    };

    const fixture = TestBed.createComponent(BookDetailComponent);
    fixture.componentInstance['bookResource']['set']?.(bookWithDownloads);
    fixture.detectChanges();
    await fixture.whenStable();

    const compiled = fixture.nativeElement as HTMLElement;
    const downloadSection = compiled.querySelector('.downloads-section');
    expect(downloadSection).toBeTruthy();

    const pills = compiled.querySelectorAll('.download-pill');
    expect(pills.length).toBe(3);
    expect(pills[0].textContent).toContain('EPUB3');
    expect(pills[1].textContent).toContain('Kindle');
    expect(pills[2].textContent).toContain('PDF');

    // Assert safe attributes
    expect(pills[0].getAttribute('href')).toBe('https://example.com/books/dune.epub');
    expect(pills[0].getAttribute('target')).toBe('_blank');
    expect(pills[0].getAttribute('rel')).toBe('noopener noreferrer');
  });

  it('should hide download section when downloadLinks is absent or empty', async () => {
    const fixture = TestBed.createComponent(BookDetailComponent);
    fixture.componentInstance['bookResource']['set']?.(mockBook); // mockBook has no downloadLinks
    fixture.detectChanges();
    await fixture.whenStable();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('.downloads-section')).toBeNull();
  });

  it('should sanitize unsafe download links to prevent javascript injection', async () => {
    const bookWithXss: BookDto = {
      ...mockBook,
      downloadLinks: {
        'Malicious Link': 'javascript:alert(1)',
        'Safe PDF': 'https://example.com/book.pdf',
      },
    };

    const fixture = TestBed.createComponent(BookDetailComponent);
    fixture.componentInstance['bookResource']['set']?.(bookWithXss);
    fixture.detectChanges();
    await fixture.whenStable();

    const compiled = fixture.nativeElement as HTMLElement;
    const pills = compiled.querySelectorAll('.download-pill');
    // Only the safe PDF should be rendered
    expect(pills.length).toBe(1);
    expect(pills[0].textContent).toContain('Safe PDF');
    expect(pills[0].getAttribute('href')).toBe('https://example.com/book.pdf');
  });

  it('lists the four download formats of a Project Gutenberg book in a fixed order, each with its own icon', async () => {
    const gutenbergBook: BookDto = {
      ...mockBook,
      title: 'Pride and Prejudice',
      // In the order the book API returns them, which is not the order they are shown in.
      downloadLinks: {
        'Plain text': 'https://www.gutenberg.org/ebooks/1342.txt.utf-8',
        EPUB: 'https://www.gutenberg.org/ebooks/1342.epub3.images',
        HTML: 'https://www.gutenberg.org/ebooks/1342.html.images',
        Kindle: 'https://www.gutenberg.org/ebooks/1342.kf8.images',
      },
    };
    const fixture = TestBed.createComponent(BookDetailComponent);
    fixture.componentInstance['bookResource']['set']?.(gutenbergBook);
    fixture.detectChanges();
    await fixture.whenStable();

    const pills = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.download-pill'),
    );
    expect(pills.map((pill) => pill.querySelector('.format-label')?.textContent?.trim())).toEqual([
      'EPUB',
      'Kindle',
      'HTML',
      'Plain text',
    ]);
    expect(pills.map((pill) => pill.querySelector('i')?.className)).toEqual([
      'pi pi-book',
      'pi pi-tablet',
      'pi pi-globe',
      'pi pi-align-left',
    ]);
    expect(pills[0].getAttribute('href')).toBe('https://www.gutenberg.org/ebooks/1342.epub3.images');
  });
});
