import {HttpErrorResponse} from '@angular/common/http';
import {TestBed} from '@angular/core/testing';
import {provideRouter} from '@angular/router';
import {RouterTestingHarness} from '@angular/router/testing';
import {throwError} from 'rxjs';
import {ErroneousBookDetailComponent} from './erroneous-book-detail.component';
import {BookErrorsService} from '../../services/book-errors.service';
import {BookService} from '../../services/book.service';
import {CollectionService} from '../../services/collection.service';

describe('ErroneousBookDetailComponent', () => {
  let getErroneousBookById: ReturnType<typeof vi.fn>;

  const record = {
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

  async function open(): Promise<HTMLElement> {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{path: 'erroneous-books/:id', component: ErroneousBookDetailComponent}]),
        {provide: BookService, useValue: {getErroneousBookById, getBookById: vi.fn()}},
        {provide: BookErrorsService, useValue: {fixBookErrors: vi.fn()}},
        {provide: CollectionService, useValue: {collectUrls: vi.fn()}},
      ],
    });
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/erroneous-books/rec-1', ErroneousBookDetailComponent);
    harness.detectChanges();
    await harness.fixture.whenStable();
    harness.detectChanges();
    return harness.routeNativeElement as HTMLElement;
  }

  beforeEach(() => {
    getErroneousBookById = vi.fn();
  });

  afterEach(() => {
    history.replaceState(null, '');
  });

  it('says the book was already fixed when a link points to a record that is gone (404)', async () => {
    getErroneousBookById.mockReturnValue(throwError(() => new HttpErrorResponse({status: 404})));

    const page = await open();

    expect(getErroneousBookById).toHaveBeenCalledWith('rec-1');
    expect(page.textContent).toContain('Book not found in the erroneous list');
    expect(page.textContent).toContain('already fixed');
    expect(page.querySelector('a[href="/erroneous-books"]')).not.toBeNull();
  });

  it('also says so when the page was opened from the list and the record was fixed meanwhile', async () => {
    history.replaceState({book: record}, '');
    getErroneousBookById.mockReturnValue(throwError(() => new HttpErrorResponse({status: 404})));

    const page = await open();

    expect(page.textContent).toContain('Maybe a Note Would Help');
    expect(page.textContent).toContain('already fixed');
  });

  it('keeps the generic message for any other failure', async () => {
    history.replaceState({book: record}, '');
    getErroneousBookById.mockReturnValue(throwError(() => new HttpErrorResponse({status: 500})));
    vi.spyOn(console, 'error').mockImplementation(() => undefined);

    const page = await open();

    expect(page.textContent).toContain('Failed to fetch full erroneous book details.');
    expect(page.textContent).not.toContain('already fixed');
  });
});
