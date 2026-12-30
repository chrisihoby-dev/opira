import {ChangeDetectionStrategy, Component, computed, ElementRef, inject, signal, viewChild,} from '@angular/core';
import {CommonModule} from '@angular/common';
import {HttpErrorResponse} from '@angular/common/http';
import {ActivatedRoute, Router, RouterLink} from '@angular/router';
import {form, FormField, required} from '@angular/forms/signals';
import {FormsModule} from '@angular/forms';
import {Card} from 'primeng/card';
import {Button} from 'primeng/button';
import {InputText} from 'primeng/inputtext';
import {DatePicker} from 'primeng/datepicker';
import {BookDto} from '../../services/dtos/book/book.dto';
import {AiFixedBook, AiFixReview} from '../../services/dtos/book-errors/book-errors.dto';
import {ErroneousBookDto, ErroneousBookSearchItemDto} from '../../services/dtos/book-search/book-search.dto';
import {BookInfosRequest} from '../../services/dtos/book-registration/book-registration.dto';
import {BookRegistrationService} from '../../services/book-registration.service';
import {BookSearchService} from '../../services/book-search.service';
import {BookService} from '../../services/book.service';
import {filterFromUrl, toBookQuery} from '../../utils/erroneous-filter.utils';
import {Observable, throwError} from 'rxjs';
import {catchError, finalize} from 'rxjs/operators';
import {LoadFailedComponent} from '../../components/load-failed/load-failed.component';
import {validateRasterImageFile} from '../../utils/security.utils';
import {
  fieldProvenance,
  FieldProvenance,
  provenanceToSave,
  reviewWarnings,
  stillMissingText,
} from '../../utils/ai-fix-review.utils';
import {DEFAULT_COVER} from '../../utils/default-cover';

const NOT_FOUND = 404;

type LoadState = 'ready' | 'loading' | 'missing' | 'error';

const isNotFound = (err: unknown): boolean => err instanceof HttpErrorResponse && err.status === NOT_FOUND;

@Component({
  selector: 'app-erroneous-book-edit',
  standalone: true,
  imports: [CommonModule, FormsModule, FormField, RouterLink, Card, Button, InputText, DatePicker, LoadFailedComponent],
  templateUrl: './book-edit.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['./book-edit.component.css'],
})
export class BookEditComponent {
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly bookRegistration = inject(BookRegistrationService);
  private readonly bookSearch = inject(BookSearchService);
  private readonly bookService = inject(BookService);

  // Hidden file input ref for cover selection
  private readonly coverInput = viewChild<ElementRef<HTMLInputElement>>('coverInput');

  /**
   * The id of the record being edited. It changes when the next record is opened: the router reuses this component
   * between two edit addresses, so the record is loaded in place and not read once at creation.
   */
  bookId: string | null = this.route.snapshot.paramMap.get('id');

  private readonly fromErroneousRoute = this.route.snapshot.routeConfig?.path?.startsWith('erroneous-books') ?? false;

  /**
   * True when this page edits a record of the erroneous list, as opposed to a book that is already valid. The
   * erroneous list opens this page under `/books/:id/edit` too, so the record is checked as well: a record of the
   * erroneous list carries its `errors`.
   */
  readonly editsErroneousBook = computed(() => {
    const record = this.initialBook();
    return this.fromErroneousRoute || (!!record && 'errors' in record);
  });

  // The book passed by the page that opened this one; without it, the server is asked (see `load`)
  readonly initialBook = signal<BookDto | ErroneousBookDto | ErroneousBookSearchItemDto | null>(
    ((): BookDto | ErroneousBookDto | ErroneousBookSearchItemDto | null => {
      const fromHistory = history.state?.['book'] as BookDto | ErroneousBookDto | ErroneousBookSearchItemDto | undefined;
      return fromHistory ?? null;
    })(),
  );

  // AI-fixed book passed from ErroneousBookDetail after AI processing
  readonly aiFixedBook = signal<AiFixedBook | null>(
    ((): AiFixedBook | null => {
      const fixed = history.state?.['aiFixedBook'] as AiFixedBook | undefined;
      return fixed ?? null;
    })(),
  );

  // Provenance, warnings and missing fields of the proposal; absent when the book was not produced by the fixer
  readonly aiFixReview = signal<AiFixReview | null>(
    ((): AiFixReview | null => {
      const review = history.state?.['aiFixReview'] as AiFixReview | undefined;
      return review ?? null;
    })(),
  );
  readonly reviewWarnings = computed(() => reviewWarnings(this.aiFixReview()));
  readonly stillMissingText = computed(() => stillMissingText(this.aiFixReview()));

  /** Where the proposed value of `field` comes from, or null when the proposal left it unchanged. */
  provenance(field: string): FieldProvenance | null {
    return fieldProvenance(this.aiFixReview(), field);
  }

  // Writable Signal representing the form data model
  readonly bookModel = signal({
    title: '',
    authors: [] as string[],
    category: '',
    language: '',
    isbn: '',
    pageCount: null as number | null,
    publishedDate: null as Date | null,
    description: '',
  });

  // Signal Form definition
  readonly bookForm = form(this.bookModel, (fields) => {
    required(fields.title, {message: 'Book Title is required.'});
  });

  readonly defaultCover = DEFAULT_COVER;

  /**
   * The cover the admin uploaded: its path on the stack's storage, which the book is saved with. It takes precedence
   * over the incoming covers.
   */
  readonly uploadedCover = signal<string | null>(null);

  /** True while an uploaded cover is being stored: the book cannot be saved meanwhile, or it would keep the old one. */
  readonly uploadingCover = signal(false);

  readonly coverUrl = computed(
    () => {
      const b = this.initialBook();
      const bCover = b && 'cover' in b ? (b as {cover?: string | null}).cover : null;
      return (
        this.uploadedCover() ||
        this.aiFixedBook()?.cover ||
        bCover ||
        this.defaultCover
      );
    },
  );

  // UI State
  /** The form shows only when it holds its book: an empty one, saved, would replace the book with nothing. */
  readonly loadState = signal<LoadState>('ready');
  readonly saving = signal(false);

  /**
   * Set by a successful save. The record is gone from the erroneous list at that point, so saving again would register
   * the book a second time without its stored origin (source, page, download links): the form is locked instead.
   */
  readonly saved = signal(false);

  /** True while the next record of the list is being looked for, and the message when there is none to open. */
  readonly findingNext = signal(false);
  readonly nextMessage = signal<string | null>(null);

  /** Set by "Save and fix the next": once the save went through, the next record is opened. */
  private openNextAfterSave = false;
  readonly successMessage = signal<string | null>(null);
  readonly errorMessage = signal<string | null>(null);

  constructor() {
    const fixed = this.aiFixedBook();
    const b = this.initialBook();
    if (fixed) {
      this.bookModel.set(this.initialModelFromAiFixed(fixed));
    } else if (b) {
      this.bookModel.set(this.initialModelFromBook(b));
    } else {
      this.load();
    }
  }

  /** Asks the server for the book: the address was opened directly, from a bookmark or in a new tab. */
  load(): void {
    const id = this.bookId;
    if (!id) return;
    this.loadState.set('loading');
    this.findRecord(id).subscribe({
      next: (record) => {
        this.showRecord(id, record);
        this.loadState.set('ready');
      },
      error: (err: unknown) => this.loadState.set(isNotFound(err) ? 'missing' : 'error'),
    });
  }

  /** The two lists share the address `/books/:id/edit`: a book the catalog does not have is looked for in the other. */
  private findRecord(id: string): Observable<BookDto | ErroneousBookDto> {
    if (this.fromErroneousRoute) return this.bookService.getErroneousBookById(id);
    return this.bookService
      .getBookById(id)
      .pipe(
        catchError((err: unknown) =>
          isNotFound(err) ? this.bookService.getErroneousBookById(id) : throwError(() => err),
        ),
      );
  }

  private initialModelFromAiFixed(fixed: AiFixedBook) {
    return {
      title: fixed.title ?? '',
      authors: fixed.authors ?? [],
      category: fixed.categories?.[0] ?? '',
      language: this.toLangCode(fixed.language) ?? '',
      isbn: fixed.isbn ?? '',
      pageCount: fixed.pageCount ?? null,
      publishedDate: this.parseDate(fixed.publishedDate ?? undefined),
      description: fixed.description ?? '',
    };
  }

  private initialModelFromBook(b: BookDto | ErroneousBookDto | ErroneousBookSearchItemDto) {
    const raw = b as unknown as Record<string, unknown>;
    const categories = Array.isArray(raw['categories']) ? (raw['categories'] as string[]) : [];
    return {
      title: typeof raw['title'] === 'string' ? raw['title'] : '',
      authors: Array.isArray(raw['authors']) ? (raw['authors'] as string[]) : [],
      category: categories[0] ?? '',
      language: this.toLangCode(typeof raw['language'] === 'string' ? raw['language'] : null) ?? '',
      isbn: typeof raw['isbn'] === 'string' ? raw['isbn'] : '',
      pageCount: typeof raw['pageCount'] === 'number' ? raw['pageCount'] : null,
      publishedDate: this.parseDate(typeof raw['publishedDate'] === 'string' ? raw['publishedDate'] : undefined),
      description: typeof raw['description'] === 'string' ? raw['description'] : '',
    };
  }

  onDateChange(newDate: Date | null): void {
    this.bookModel.update((model) => ({...model, publishedDate: newDate}));
  }

  private parseDate(input?: string | null): Date | null {
    if (!input) return null;
    const trimmed = String(input).trim();

    // 4-digit year -> construct a safe local date (Jan 1 at noon) to avoid TZ/DST shifting the year
    const yearOnly = /^(\d{4})$/.exec(trimmed);
    if (yearOnly) {
      const y = Number(yearOnly[1]);
      return new Date(y, 0, 1, 12, 0, 0, 0);
    }

    // yyyy-mm or yyyy/mm -> first day of that month at noon local
    const yearMonth = /^(\d{4})[-/](\d{1,2})$/.exec(trimmed);
    if (yearMonth) {
      const y = Number(yearMonth[1]);
      const m = Math.max(1, Math.min(12, Number(yearMonth[2])));
      return new Date(y, m - 1, 1, 12, 0, 0, 0);
    }

    // yyyy-mm-dd or yyyy/mm/dd (optionally followed by time part) -> preserve exact day at noon local
    const ymd = /^(\d{4})[-/](\d{1,2})[-/](\d{1,2})(?:[T\s].*)?$/.exec(trimmed);
    if (ymd) {
      const y = Number(ymd[1]);
      const m = Math.max(1, Math.min(12, Number(ymd[2])));
      const day = Math.max(1, Math.min(31, Number(ymd[3])));
      const dt = new Date(y, m - 1, day);
      if (!Number.isNaN(dt.getTime())) {
        dt.setHours(12, 0, 0, 0);
        return dt;
      }
    }

    // Fallback: let Date parse, then preserve local Y-M-D (set time to noon to avoid TZ edge cases)
    const d = new Date(trimmed);
    if (!Number.isNaN(d.getTime())) {
      return new Date(d.getFullYear(), d.getMonth(), d.getDate(), 12, 0, 0, 0);
    }
    return null;
  }

  private toLangCode(language?: string | null): string | null {
    if (!language) return null;
    const startIdx = language.indexOf('(');
    const endIdx = language.indexOf(')', startIdx);
    if (startIdx !== -1 && endIdx !== -1 && endIdx > startIdx + 1) {
      return language.substring(startIdx + 1, endIdx);
    }
    return language;
  }

  onAuthorsInput(value: string): void {
    const arr = value
      .split(',')
      .map((s) => s.trim())
      .filter((s) => !!s);
    this.bookModel.update((model) => ({...model, authors: arr}));
  }

  /** Back to where the edit started: the record's page in the erroneous list, or the page of the valid book. */
  onCancel(): void {
    const returnTo = history.state?.['returnTo'] as string | undefined;
    if (this.bookId) {
      const detailRoot = this.editsErroneousBook() ? '/erroneous-books' : '/books';
      this.router.navigate([detailRoot, this.bookId], {
        state: {book: this.initialBook(), returnTo},
      });
    } else {
      if (returnTo) this.router.navigateByUrl(returnTo);
      else this.router.navigate(['/erroneous-books']);
    }
  }

  /** After a successful save: back to the erroneous list (or where the user came from), or to the valid book. */
  onBackAfterSave(): void {
    const returnTo = history.state?.['returnTo'] as string | undefined;
    if (returnTo) {
      this.router.navigateByUrl(returnTo);
    } else if (this.editsErroneousBook() || !this.bookId) {
      this.router.navigate(['/erroneous-books']);
    } else {
      this.router.navigate(['/books', this.bookId]);
    }
  }

  /** Opens the book that was just saved. Books are found by ISBN, which is what was saved. */
  onOpenSavedBook(): void {
    const isbn = this.bookModel().isbn?.trim();
    if (isbn) this.router.navigate(['/books', isbn]);
  }

  /** Saves, and when that works opens the next record of the list the admin came from. */
  onSaveAndFixNext(): void {
    if (this.uploadingCover()) return;
    this.openNextAfterSave = true;
    this.onSaveChanges();
  }

  /** Leaves this record as it is and opens the one after it in the list the admin came from. */
  onSkip(): void {
    this.openNext(this.bookId ?? undefined);
  }

  /** The record after the one just saved: it has left the list, so the first record of the same filter is the next. */
  onFixNext(): void {
    this.openNext();
  }

  private openNext(afterId?: string): void {
    const returnTo = history.state?.['returnTo'] as string | undefined;
    this.findingNext.set(true);
    this.nextMessage.set(null);
    this.bookSearch
      .searchErroneousBooks({...toBookQuery(filterFromUrl(returnTo)), page: 0, pageSize: 1, afterId})
      .pipe(finalize(() => this.findingNext.set(false)))
      .subscribe({
        next: (res) => {
          const next = 'items' in res ? res.items[0] : undefined;
          if (next) this.openRecord(next.id, returnTo);
          else this.nextMessage.set('No other book matches this filter.');
        },
        error: () => this.nextMessage.set('Could not look for the next book.'),
      });
  }

  private openRecord(id: string, returnTo?: string): void {
    this.bookService.getErroneousBookById(id).subscribe({
      next: (record) => {
        this.showRecord(id, record);
        void this.router.navigate(['/books', id, 'edit'], {state: {book: record, returnTo}});
      },
      error: () => this.nextMessage.set('Could not open the next book.'),
    });
  }

  /** Puts a record in the form, as if the page had just been opened on it. */
  private showRecord(id: string, record: BookDto | ErroneousBookDto): void {
    this.bookId = id;
    this.initialBook.set(record);
    this.aiFixedBook.set(null);
    this.aiFixReview.set(null);
    this.bookModel.set(this.initialModelFromBook(record));
    this.uploadedCover.set(null);
    this.saved.set(false);
    this.successMessage.set(null);
    this.errorMessage.set(null);
    this.nextMessage.set(null);
  }

  onSaveChanges(): void {
    if (this.saved() || this.saving() || this.uploadingCover()) return;
    this.successMessage.set(null);
    this.errorMessage.set(null);

    const payload = this.buildRegisterPayload();
    if (!payload) {
      this.errorMessage.set('Missing book id.');
      return;
    }

    this.saving.set(true);
    this.bookRegistration
      .registerBook(payload)
      .pipe(finalize(() => this.saving.set(false)))
      .subscribe({
        next: (res) => {
          if (this.bookRegistration.isSuccess(res)) {
            this.successMessage.set(res);
            this.saved.set(true);
            if (this.openNextAfterSave) {
              this.openNextAfterSave = false;
              this.onFixNext();
            }
          } else {
            this.openNextAfterSave = false;
            const detail = res.errors?.length ? res.errors.join('; ') : 'Unknown error';
            this.errorMessage.set(`Errors: ${detail}`);
          }
        },
        error: (err) => {
          this.openNextAfterSave = false;
          const msg = err?.message ?? 'Unexpected error';
          this.errorMessage.set(msg);
        },
      });
  }

  private buildRegisterPayload(): BookInfosRequest | null {
    const base = this.initialBook();
    const fixed = this.aiFixedBook();
    const id = fixed?.id ?? base?.id ?? this.bookId ?? undefined;
    if (!id) return null;

    const formVal = this.bookModel();
    const authors = formVal.authors;

    const categories: string[] = [];
    if (formVal.category && String(formVal.category).trim() !== '') {
      categories.push(String(formVal.category).trim());
    } else if (fixed?.categories?.length) {
      categories.push(...fixed.categories);
    } else if (base && 'categories' in base && Array.isArray(base.categories)) {
      categories.push(...base.categories);
    }

    const d: Date | null = formVal.publishedDate;
    const publishedDateStr = d ? this.toDateOnlyString(d) : undefined;
    const publishedYearNum = d ? d.getFullYear() : undefined;
    const baseCover = base && 'cover' in base ? (base as {cover?: string | null}).cover : undefined;

    const request: BookInfosRequest = {
      id,
      authors,
      categories,
      title: formVal.title || undefined,
      cover: this.uploadedCover() ?? fixed?.cover ?? baseCover ?? undefined,
      description: formVal.description || undefined,
      isbn: formVal.isbn || undefined,
      language: formVal.language || undefined,
      pageCount: formVal.pageCount ?? undefined,
      publishedDate: publishedDateStr,
      publishedYear: publishedYearNum,
      previewLink: undefined,
      price: undefined,
    };
    return this.withProvenance(request, fixed);
  }

  /**
   * Keeps the origin (AI or catalog) of a proposed value only while it is still the value being saved. What the admin
   * typed or uploaded is theirs: it is saved without a mark, so a text they rewrote is never labelled as AI-written.
   */
  private withProvenance(request: BookInfosRequest, fixed: AiFixedBook | null): BookInfosRequest {
    if (!fixed) return request;
    const {fieldOrigins, fieldSources} = provenanceToSave(
      this.aiFixReview(),
      {title: fixed.title, cover: fixed.cover, description: fixed.description, isbn: fixed.isbn, authors: fixed.authors},
      {
        title: request.title,
        cover: request.cover,
        description: request.description,
        isbn: request.isbn,
        authors: request.authors,
      },
    );
    return Object.keys(fieldOrigins).length > 0 ? {...request, fieldOrigins, fieldSources} : request;
  }

  onChangeCover(): void {
    const input = this.coverInput()?.nativeElement;
    if (input) {
      input.value = '';
      input.click();
    }
  }

  private toDateOnlyString(date: Date): string {
    const y = date.getFullYear();
    const m = (date.getMonth() + 1).toString().padStart(2, '0');
    const d = date.getDate().toString().padStart(2, '0');
    return `${y}-${m}-${d}`;
  }

  onFileSelected(event: Event): void {
    const input = event.target as HTMLInputElement | null;
    const file = input?.files && input.files.length ? input.files[0] : undefined;
    if (file) this.processImageFile(file);
  }

  onDrop(event: DragEvent): void {
    event.preventDefault();
    event.stopPropagation();
    const file =
      event.dataTransfer?.files && event.dataTransfer.files.length
        ? event.dataTransfer.files[0]
        : undefined;
    if (file) this.processImageFile(file);
  }

  onDragOver(event: DragEvent): void {
    event.preventDefault();
  }

  /**
   * Checks the file here first (type and the 5 MB limit, for a quick answer), then stores it on the server, which
   * checks it again from its bytes. The stored path becomes the cover the book is saved with.
   */
  private processImageFile(file: File): void {
    if (this.saved() || this.uploadingCover()) return;
    this.successMessage.set(null);
    this.errorMessage.set(null);

    const maxSize = 5 * 1024 * 1024; // 5MB
    const validation = validateRasterImageFile(file, maxSize, '5 MB');
    if (!validation.valid) {
      this.errorMessage.set(validation.error ?? 'Invalid cover image file.');
      return;
    }

    this.uploadingCover.set(true);
    this.bookRegistration
      .uploadCover(file)
      .pipe(finalize(() => this.uploadingCover.set(false)))
      .subscribe({
        next: (res) => {
          if (this.bookRegistration.isCoverStored(res)) {
            this.uploadedCover.set(res.path);
          } else {
            this.errorMessage.set(res.errors.join(' ') || 'The cover could not be uploaded.');
          }
        },
        error: () => this.errorMessage.set('The cover could not be uploaded. Try again.'),
      });
  }
}
