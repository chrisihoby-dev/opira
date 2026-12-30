import {TestBed} from '@angular/core/testing';
import {By} from '@angular/platform-browser';
import {ActivatedRoute, convertToParamMap, provideRouter, Router} from '@angular/router';
import {HttpErrorResponse} from '@angular/common/http';
import {of, Subject, throwError} from 'rxjs';
import {Button} from 'primeng/button';
import {BookEditComponent} from './book-edit.component';
import {BookRegistrationService} from '../../services/book-registration.service';
import {BookSearchService} from '../../services/book-search.service';
import {BookService} from '../../services/book.service';

describe('BookEditComponent', () => {
  let registerBook: ReturnType<typeof vi.fn>;
  let uploadCover: ReturnType<typeof vi.fn>;
  let searchErroneousBooks: ReturnType<typeof vi.fn>;
  let getErroneousBookById: ReturnType<typeof vi.fn>;
  let getBookById: ReturnType<typeof vi.fn>;
  let router: Router;

  const erroneousRecord = {
    id: 'rec-1',
    source: 'SCRAP',
    title: 'Maybe a Note Would Help',
    authors: ['An Author'],
    categories: ['Self-help'],
    description: 'A description',
    isbn: '9780306406157',
    detailUrl: 'https://shop.example/p/1',
    errors: [{type: 'VALIDATION', message: 'Cover Image should be provided'}],
  };

  const validBook = {
    id: 'rec-1',
    title: 'A valid book',
    authors: ['An Author'],
    categories: ['Fiction'],
    description: 'A description',
    isbn: '9780306406157',
  };

  function setup(routePath: string, state: Record<string, unknown>) {
    history.replaceState(state, '');
    TestBed.configureTestingModule({
      imports: [BookEditComponent],
      providers: [
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {paramMap: convertToParamMap({id: 'rec-1'}), routeConfig: {path: routePath}},
          },
        },
        {provide: BookSearchService, useValue: {searchErroneousBooks}},
        {provide: BookService, useValue: {getErroneousBookById, getBookById}},
        {
          provide: BookRegistrationService,
          useValue: {
            registerBook,
            uploadCover,
            isSuccess: (res: unknown) => typeof res === 'string',
            isFailure: (res: unknown) => typeof res === 'object',
            isCoverStored: (res: {path?: unknown}) => typeof res.path === 'string',
          },
        },
      ],
    });
    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
    vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    const fixture = TestBed.createComponent(BookEditComponent);
    fixture.detectChanges();
    return fixture;
  }

  function buttonLabels(fixture: ReturnType<typeof setup>): string[] {
    return fixture.debugElement.queryAll(By.directive(Button)).map((b) => b.componentInstance.label as string);
  }

  function form(fixture: ReturnType<typeof setup>): HTMLElement {
    return (fixture.nativeElement as HTMLElement).querySelector('form') as HTMLElement;
  }

  const storedPath = '/storage/v1/object/public/images/books-cover/abc.png';

  function pngFile(size = 64): File {
    const bytes = new Uint8Array(size);
    bytes.set([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);
    return new File([bytes], 'cover.png', {type: 'image/png'});
  }

  function choose(fixture: ReturnType<typeof setup>, file: File): void {
    fixture.componentInstance.onFileSelected({target: {files: [file]}} as unknown as Event);
    fixture.detectChanges();
  }

  function coverSrc(fixture: ReturnType<typeof setup>): string | null {
    return (fixture.nativeElement as HTMLElement).querySelector('img.cover-thumb')?.getAttribute('src') ?? null;
  }

  function saveButton(fixture: ReturnType<typeof setup>): Button {
    const found = fixture.debugElement
      .queryAll(By.directive(Button))
      .find((b) => b.componentInstance.label === 'Save Changes');
    return found?.componentInstance as Button;
  }

  beforeEach(() => {
    registerBook = vi.fn().mockReturnValue(of('Book registered successfully.'));
    uploadCover = vi.fn().mockReturnValue(of({path: storedPath}));
    searchErroneousBooks = vi.fn().mockReturnValue(of({items: []}));
    getErroneousBookById = vi.fn();
    getBookById = vi.fn();
  });

  afterEach(() => {
    history.replaceState(null, '');
  });

  describe('opened directly, with no page to pass the book', () => {
    const notFound = () => throwError(() => new HttpErrorResponse({status: 404}));
    const titleIn = (page: HTMLElement) => page.querySelector<HTMLInputElement>('#title')?.value;

    it('asks the server for the book, fills the form with it and saves what the button of the book page would', () => {
      getBookById.mockReturnValue(of(validBook));
      const fixture = setup('books/:id/edit', {});
      expect(getBookById).toHaveBeenCalledExactlyOnceWith('rec-1');
      expect(titleIn(fixture.nativeElement)).toBe('A valid book');
      fixture.componentInstance.onSaveChanges();
      const direct = registerBook.mock.calls[0][0];

      TestBed.resetTestingModule();
      setup('books/:id/edit', {book: validBook}).componentInstance.onSaveChanges();
      expect(direct).toEqual(registerBook.mock.calls[1][0]);
      expect(getBookById).toHaveBeenCalledTimes(1);
    });

    it('shows no form while the book is on its way: saved empty, it would erase the book', () => {
      const answer = new Subject<typeof validBook>();
      getBookById.mockReturnValue(answer);
      const fixture = setup('books/:id/edit', {});
      const page = fixture.nativeElement as HTMLElement;
      expect(page.querySelector('[role="status"]')?.textContent).toContain('Loading the book');
      expect(page.querySelector('form, input')).toBeNull();

      answer.next(validBook);
      fixture.detectChanges();
      expect(titleIn(page)).toBe('A valid book');
    });

    it('finds a record of the erroneous list, which is edited under the same address', () => {
      getBookById.mockReturnValue(notFound());
      getErroneousBookById.mockReturnValue(of(erroneousRecord));
      const fixture = setup('books/:id/edit', {});
      expect(titleIn(fixture.nativeElement)).toBe('Maybe a Note Would Help');
      expect(buttonLabels(fixture)).toContain('Skip');
    });

    it('asks only the erroneous list under its own address', () => {
      getErroneousBookById.mockReturnValue(of(erroneousRecord));
      const fixture = setup('erroneous-books/:id/edit', {});
      expect(titleIn(fixture.nativeElement)).toBe('Maybe a Note Would Help');
      expect(getBookById).not.toHaveBeenCalled();
    });

    it('says that there is no such book when neither list has it', () => {
      getBookById.mockReturnValue(notFound());
      getErroneousBookById.mockReturnValue(notFound());
      const page = setup('books/:id/edit', {}).nativeElement as HTMLElement;
      expect(page.querySelector('[role="alert"]')?.textContent).toContain('Book not found');
      expect(page.querySelector('form, input')).toBeNull();
    });

    it('says that the book cannot be loaded when the server is away, without looking elsewhere, and tries again', () => {
      getBookById.mockReturnValueOnce(throwError(() => new HttpErrorResponse({status: 0}))).mockReturnValue(of(validBook));
      const fixture = setup('books/:id/edit', {});
      const page = fixture.nativeElement as HTMLElement;
      expect(page.querySelector('[role="alert"]')?.textContent).toContain('The book cannot be loaded');
      expect(page.querySelector('form, input')).toBeNull();
      expect(getErroneousBookById).not.toHaveBeenCalled();

      page.querySelector<HTMLButtonElement>('app-load-failed button')!.click();
      fixture.detectChanges();
      expect(titleIn(page)).toBe('A valid book');
    });
  });

  describe('the origin of a proposed value', () => {
    const aiFixedBook = {
      id: 'rec-1',
      title: 'Maybe a Note Would Help',
      authors: ['An Author'],
      categories: ['Self-help'],
      description: 'A description written by a model.',
      isbn: '9780306406157',
      cover: 'https://img/c.png',
    };
    const aiFixReview = {
      fieldOrigins: {description: 'AI', cover: 'LOOKUP'},
      fieldSources: {cover: 'Opira catalog (b1)'},
    };

    it('is sent with the save while the proposal is saved as it is', () => {
      const fixture = setup('books/:id/edit', {book: erroneousRecord, aiFixedBook, aiFixReview});

      fixture.componentInstance.onSaveChanges();

      expect(registerBook).toHaveBeenCalledWith(
        expect.objectContaining({
          fieldOrigins: {description: 'AI', cover: 'LOOKUP'},
          fieldSources: {cover: 'Opira catalog (b1)'},
        }),
      );
    });

    it('is not sent for a text the admin rewrote, which is saved as theirs', () => {
      const fixture = setup('books/:id/edit', {book: erroneousRecord, aiFixedBook, aiFixReview});
      fixture.componentInstance.bookModel.update((model) => ({...model, description: 'My own words.'}));

      fixture.componentInstance.onSaveChanges();

      const sent = registerBook.mock.calls[0][0];
      expect(sent.fieldOrigins).toEqual({cover: 'LOOKUP'});
      expect(sent.description).toBe('My own words.');
    });

    it('is not sent at all when the book was not produced by a proposal', () => {
      const fixture = setup('books/:id/edit', {book: erroneousRecord});

      fixture.componentInstance.onSaveChanges();

      expect(registerBook.mock.calls[0][0].fieldOrigins).toBeUndefined();
    });
  });

  describe('uploading a cover', () => {
    it('sends the chosen image, shows the stored cover and saves the book with its path', () => {
      const fixture = setup('books/:id/edit', {book: erroneousRecord});
      const file = pngFile();

      choose(fixture, file);

      expect(uploadCover).toHaveBeenCalledWith(file);
      expect(coverSrc(fixture)).toBe(storedPath);

      fixture.componentInstance.onSaveChanges();

      expect(registerBook.mock.calls[0][0].cover).toBe(storedPath);
    });

    it('does not send a file the page already refuses, and says why', () => {
      const fixture = setup('books/:id/edit', {book: erroneousRecord});

      choose(fixture, new File(['<svg></svg>'], 'cover.svg', {type: 'image/svg+xml'}));

      expect(uploadCover).not.toHaveBeenCalled();
      expect((fixture.nativeElement as HTMLElement).querySelector('.alert.error')?.textContent).toContain('SVG is not allowed');
    });

    it('does not send a file over 5 MB', () => {
      const fixture = setup('books/:id/edit', {book: erroneousRecord});

      choose(fixture, pngFile(5 * 1024 * 1024 + 1));

      expect(uploadCover).not.toHaveBeenCalled();
      expect(fixture.componentInstance.errorMessage()).toContain('too large');
    });

    it('shows the reason the server refused the file, and keeps the cover it had', () => {
      uploadCover.mockReturnValue(of({type: 'VALIDATION_ERROR', errors: ['Please select a valid raster image file.']}));
      const fixture = setup('books/:id/edit', {book: erroneousRecord});
      const before = coverSrc(fixture);

      choose(fixture, pngFile());

      expect(fixture.componentInstance.errorMessage()).toBe('Please select a valid raster image file.');
      expect(coverSrc(fixture)).toBe(before);
      expect(fixture.componentInstance.uploadedCover()).toBeNull();
    });

    it('says so when the upload itself fails', () => {
      uploadCover.mockReturnValue(throwError(() => new Error('offline')));
      const fixture = setup('books/:id/edit', {book: erroneousRecord});

      choose(fixture, pngFile());

      expect(fixture.componentInstance.errorMessage()).toBe('The cover could not be uploaded. Try again.');
      expect(fixture.componentInstance.uploadingCover()).toBe(false);
    });

    it('cannot save the book while the cover is still uploading', () => {
      const pending = new Subject<{path: string}>();
      uploadCover.mockReturnValue(pending);
      const fixture = setup('books/:id/edit', {book: erroneousRecord});

      choose(fixture, pngFile());

      expect(saveButton(fixture).disabled).toBe(true);
      expect((fixture.nativeElement as HTMLElement).textContent).toContain('Uploading the cover');
      fixture.componentInstance.onSaveChanges();
      fixture.componentInstance.onSaveAndFixNext();
      expect(registerBook).not.toHaveBeenCalled();

      pending.next({path: storedPath});
      pending.complete();
      fixture.detectChanges();

      expect(saveButton(fixture).disabled).toBe(false);
      fixture.componentInstance.onSaveChanges();
      expect(registerBook.mock.calls[0][0].cover).toBe(storedPath);
      expect(searchErroneousBooks).not.toHaveBeenCalled();
    });
  });

  describe('after a successful save', () => {
    it('locks the form, hides Save and offers the way out', () => {
      const fixture = setup('books/:id/edit', {book: erroneousRecord});

      fixture.componentInstance.onSaveChanges();
      fixture.detectChanges();

      expect(fixture.componentInstance.saved()).toBe(true);
      expect(form(fixture).hasAttribute('inert')).toBe(true);
      expect((fixture.nativeElement as HTMLElement).querySelector('.alert.success')?.textContent).toContain(
        'Book registered successfully.',
      );
      expect(buttonLabels(fixture)).toContain('Back to the list');
      expect(buttonLabels(fixture)).toContain('Open the book');
      expect(buttonLabels(fixture)).not.toContain('Save Changes');
    });

    it('does not register the book a second time', () => {
      const fixture = setup('books/:id/edit', {book: erroneousRecord});

      fixture.componentInstance.onSaveChanges();
      fixture.componentInstance.onSaveChanges();

      expect(registerBook).toHaveBeenCalledTimes(1);
    });

    it('goes back to the erroneous list by default', () => {
      const fixture = setup('books/:id/edit', {book: erroneousRecord});

      fixture.componentInstance.onBackAfterSave();

      expect(router.navigate).toHaveBeenCalledWith(['/erroneous-books']);
    });

    it('goes back to where the user came from when the page was opened with a return address', () => {
      const fixture = setup('books/:id/edit', {book: erroneousRecord, returnTo: '/erroneous-books?page=3'});

      fixture.componentInstance.onBackAfterSave();

      expect(router.navigateByUrl).toHaveBeenCalledWith('/erroneous-books?page=3');
    });

    it('opens the saved book by its ISBN', () => {
      const fixture = setup('books/:id/edit', {book: erroneousRecord});

      fixture.componentInstance.onOpenSavedBook();

      expect(router.navigate).toHaveBeenCalledWith(['/books', '9780306406157']);
    });

    it('for a book that was already valid, goes back to that book and offers no "open" button', () => {
      const fixture = setup('books/:id/edit', {book: validBook});

      fixture.componentInstance.onSaveChanges();
      fixture.detectChanges();
      fixture.componentInstance.onBackAfterSave();

      expect(buttonLabels(fixture)).toContain('Back to the book');
      expect(buttonLabels(fixture)).not.toContain('Open the book');
      expect(router.navigate).toHaveBeenCalledWith(['/books', 'rec-1']);
    });
  });

  describe('after a failed save', () => {
    it('keeps the form editable and shows the errors', () => {
      registerBook.mockReturnValue(of({type: 'VALIDATION_ERROR', errors: ['Title should be provided']}));
      const fixture = setup('books/:id/edit', {book: erroneousRecord});

      fixture.componentInstance.onSaveChanges();
      fixture.detectChanges();

      expect(fixture.componentInstance.saved()).toBe(false);
      expect(form(fixture).hasAttribute('inert')).toBe(false);
      expect((fixture.nativeElement as HTMLElement).querySelector('.alert.error')?.textContent).toContain(
        'Title should be provided',
      );
      expect(buttonLabels(fixture)).toContain('Save Changes');
    });
  });

  describe('cancelling', () => {
    it('returns to the erroneous record, not to the page of valid books', () => {
      const fixture = setup('books/:id/edit', {book: erroneousRecord});

      fixture.componentInstance.onCancel();

      expect(router.navigate).toHaveBeenCalledWith(
        ['/erroneous-books', 'rec-1'],
        expect.objectContaining({state: expect.objectContaining({book: expect.objectContaining({id: 'rec-1'})})}),
      );
    });

    it('returns to the erroneous record when the page was opened under the erroneous route', () => {
      getErroneousBookById.mockReturnValue(of(erroneousRecord));
      const fixture = setup('erroneous-books/:id/edit', {});

      fixture.componentInstance.onCancel();

      expect(router.navigate).toHaveBeenCalledWith(['/erroneous-books', 'rec-1'], expect.anything());
    });

    it('returns to the book page when the book was already valid', () => {
      const fixture = setup('books/:id/edit', {book: validBook});

      fixture.componentInstance.onCancel();

      expect(router.navigate).toHaveBeenCalledWith(['/books', 'rec-1'], expect.anything());
    });
  });

  describe('moving on to the next book of the list', () => {
    const next = {...erroneousRecord, id: 'rec-2', title: 'The next book', isbn: ''};
    const listAddress = '/erroneous-books?missing=description&source=API';

    function whenNextExists() {
      searchErroneousBooks.mockReturnValue(of({items: [{id: 'rec-2', source: 'API', errors: []}]}));
      getErroneousBookById.mockReturnValue(of(next));
    }

    it('skipping asks for the book after this one, in the list the admin came from', () => {
      whenNextExists();
      const fixture = setup('books/:id/edit', {book: erroneousRecord, returnTo: listAddress});

      fixture.componentInstance.onSkip();

      expect(searchErroneousBooks).toHaveBeenCalledWith(
        expect.objectContaining({
          missing: ['description'],
          source: 'API',
          page: 0,
          pageSize: 1,
          afterId: 'rec-1',
        }),
      );
      expect(getErroneousBookById).toHaveBeenCalledWith('rec-2');
    });

    it('loads the next book in the form, in place, and keeps the way back to the filtered list', () => {
      whenNextExists();
      const fixture = setup('books/:id/edit', {book: erroneousRecord, returnTo: listAddress});

      fixture.componentInstance.onSkip();

      expect(fixture.componentInstance.bookId).toBe('rec-2');
      expect(fixture.componentInstance.bookModel().title).toBe('The next book');
      expect(fixture.componentInstance.saved()).toBe(false);
      expect(router.navigate).toHaveBeenCalledWith(
        ['/books', 'rec-2', 'edit'],
        {state: {book: next, returnTo: listAddress}},
      );
    });

    it('says so when no other book matches the filter', () => {
      const fixture = setup('books/:id/edit', {book: erroneousRecord, returnTo: listAddress});

      fixture.componentInstance.onSkip();
      fixture.detectChanges();

      expect(fixture.componentInstance.bookId).toBe('rec-1');
      expect((fixture.nativeElement as HTMLElement).textContent).toContain('No other book matches this filter.');
    });

    it('"Save and fix the next" saves first, then opens the first book of the filter (the saved one has left it)', () => {
      whenNextExists();
      const fixture = setup('books/:id/edit', {book: erroneousRecord, returnTo: listAddress});

      fixture.componentInstance.onSaveAndFixNext();

      expect(registerBook).toHaveBeenCalledTimes(1);
      expect(searchErroneousBooks).toHaveBeenCalledWith(
        expect.objectContaining({missing: ['description'], page: 0, pageSize: 1, afterId: undefined}),
      );
      expect(fixture.componentInstance.bookId).toBe('rec-2');
    });

    it('does not look for the next book when the save fails', () => {
      registerBook.mockReturnValue(of({type: 'VALIDATION_ERROR', errors: ['Title should be provided']}));
      const fixture = setup('books/:id/edit', {book: erroneousRecord, returnTo: listAddress});

      fixture.componentInstance.onSaveAndFixNext();

      expect(searchErroneousBooks).not.toHaveBeenCalled();
      expect(fixture.componentInstance.bookId).toBe('rec-1');
    });

    it('offers Skip and Save and fix the next for a record of the erroneous list, not for a valid book', () => {
      const erroneous = setup('books/:id/edit', {book: erroneousRecord});
      expect(buttonLabels(erroneous)).toContain('Skip');
      expect(buttonLabels(erroneous)).toContain('Save and fix the next');

      TestBed.resetTestingModule();
      const valid = setup('books/:id/edit', {book: validBook});
      expect(buttonLabels(valid)).not.toContain('Skip');
      expect(buttonLabels(valid)).not.toContain('Save and fix the next');
    });
  });
});
