import {ChangeDetectionStrategy, ChangeDetectorRef, Component, inject, OnInit} from '@angular/core';
import {CommonModule} from '@angular/common';
import {ActivatedRoute, Router, RouterLink} from '@angular/router';
import {ErroneousBookDto, ErroneousBookSearchItemDto, BookErrorDetailDto} from '../../services/dtos/book-search/book-search.dto';
import {AiFixedBook, BookErrorRequest} from '../../services/dtos/book-errors/book-errors.dto';
import {Card} from 'primeng/card';
import {Button} from 'primeng/button';
import {MessageModule} from 'primeng/message';
import {BookErrorsService} from '../../services/book-errors.service';
import {CollectionService} from '../../services/collection.service';
import {BookService} from '../../services/book.service';
import {ScrapedBookDTO, ScrapPageErrorDTO, ScrapProcessErrorDTO} from '../../services/dtos/scrapper/scrapper.dto';
import {firstValueFrom} from 'rxjs';
import {toSafeExternalUrl} from '../../utils/security.utils';

export type ErroneousBookEntry = ErroneousBookDto | ErroneousBookSearchItemDto;

const HTTP_NOT_FOUND = 404;
const ALREADY_FIXED_MESSAGE = 'This book was already fixed or no longer exists. It is not in the erroneous list any more.';

@Component({
  selector: 'app-erroneous-book-detail',
  standalone: true,
  imports: [CommonModule, RouterLink, Card, Button, MessageModule],
  templateUrl: './erroneous-book-detail.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['./erroneous-book-detail.component.css'],
})
export class ErroneousBookDetailComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly bookErrorsService = inject(BookErrorsService);
  private readonly collectionService = inject(CollectionService);
  private readonly bookService = inject(BookService);
  private readonly cdr = inject(ChangeDetectorRef);

  readonly defaultCover =
    'data:image/svg+xml;utf8,' +
    encodeURIComponent(
      `<?xml version="1.0" encoding="UTF-8"?><svg xmlns="http://www.w3.org/2000/svg" width="200" height="300" viewBox="0 0 200 300"><defs><linearGradient id="g" x1="0" x2="0" y1="0" y2="1"><stop offset="0%" stop-color="#eef2ff"/><stop offset="100%" stop-color="#e0e7ff"/></linearGradient></defs><rect width="200" height="300" fill="url(#g)"/><g fill="#94a3b8"><rect x="36" y="50" width="128" height="12" rx="6"/><rect x="36" y="76" width="100" height="10" rx="5"/><rect x="36" y="98" width="120" height="10" rx="5"/><rect x="36" y="120" width="108" height="10" rx="5"/></g><g fill="#cbd5e1"><rect x="36" y="162" width="128" height="8" rx="4"/><rect x="36" y="180" width="118" height="8" rx="4"/><rect x="36" y="198" width="110" height="8" rx="4"/><rect x="36" y="216" width="124" height="8" rx="4"/></g></svg>`,
    );

  bookId: string | null = this.route.snapshot.paramMap.get('id');

  // Prefer state passed via navigation for instant load (avoid deprecated Router.getCurrentNavigation)
  book: ErroneousBookEntry | null = ((): ErroneousBookEntry | null => {
    const fromHistory = history.state?.['book'];
    return fromHistory ?? null;
  })();

  get isInfrastructureError(): boolean {
    return !!this.book && 'type' in this.book && this.book.type === 'InfrastructureErrorDto';
  }

  get displayBook(): ErroneousBookEntry | null {
    return this.book;
  }

  get bookErrors(): BookErrorDetailDto[] {
    return this.book && 'errors' in this.book ? this.book.errors : [];
  }

  get bookTitle(): string | null {
    const b = this.book;
    return b && 'title' in b ? (b as {title?: string | null}).title ?? null : null;
  }

  get bookCover(): string | null {
    const b = this.book;
    return b && 'cover' in b ? (b as {cover?: string | null}).cover ?? null : null;
  }

  get bookAuthors(): string[] {
    const b = this.book;
    return b && 'authors' in b ? (b as {authors?: string[]}).authors ?? [] : [];
  }

  get bookCategories(): string[] {
    const b = this.book;
    return b && 'categories' in b ? (b as {categories?: string[]}).categories ?? [] : [];
  }

  get bookLanguage(): string | null {
    const b = this.book;
    return b && 'language' in b ? (b as {language?: string | null}).language ?? null : null;
  }

  get bookIsbn(): string | null {
    const b = this.book;
    return b && 'isbn' in b ? (b as {isbn?: string | null}).isbn ?? null : null;
  }

  get bookPageCount(): number | null {
    const b = this.book;
    return b && 'pageCount' in b ? (b as {pageCount?: number | null}).pageCount ?? null : null;
  }

  get bookPublishedDate(): string | null {
    const b = this.book;
    return b && 'publishedDate' in b ? (b as {publishedDate?: string | null}).publishedDate ?? null : null;
  }

  get bookDescription(): string | null {
    const b = this.book;
    return b && 'description' in b ? (b as {description?: string | null}).description ?? null : null;
  }

  get bookDetailUrl(): string | null {
    const b = this.book;
    const raw = b && 'detailUrl' in b ? (b as {detailUrl?: string | null}).detailUrl ?? null : null;
    return toSafeExternalUrl(raw);
  }

  // UI state (use simple class fields for snappy updates)
  aiProcessing = false;
  scrapingProcessing = false;
  errorMessage: string | null = null;

  /** The record is not in the erroneous list (any more): typically it was fixed since the link was made. */
  notFound = false;

  ngOnInit(): void {
    if (this.bookId) {
      if (this.router.url.includes('/books/')) {
        this.bookService.getBookById(this.bookId).subscribe({
          next: (fullBook) => {
            this.book = { ...this.book, ...fullBook } as unknown as ErroneousBookDto;
            this.cdr.detectChanges();
          },
          error: (err) => {
            console.error('Failed to fetch full book details', err);
            this.errorMessage = 'Failed to fetch full book details.';
            this.cdr.detectChanges();
          }
        });
      } else if (this.router.url.includes('/erroneous-books/')) {
        this.bookService.getErroneousBookById(this.bookId).subscribe({
          next: (fullBook) => {
            this.book = fullBook;
            this.cdr.detectChanges();
          },
          error: (err) => {
            if (err?.status === HTTP_NOT_FOUND) {
              this.notFound = true;
              this.errorMessage = ALREADY_FIXED_MESSAGE;
            } else {
              console.error('Failed to fetch full erroneous book details', err);
              this.errorMessage = 'Failed to fetch full erroneous book details.';
            }
            this.cdr.detectChanges();
          }
        });
      }
    }
  }

  onBack(): void {
    const returnTo = history.state?.['returnTo'] as string | undefined;
    if (returnTo) {
      this.router.navigateByUrl(returnTo);
    } else {
      this.router.navigate(['/erroneous-books']);
    }
  }

  onEdit(): void {
    // Navigate to edit page, passing current book via navigation state
    if (this.bookId) {
      this.router.navigate(['/books', this.bookId, 'edit'], {
        state: {book: this.book, returnTo: history.state?.['returnTo']},
      });
    } else {
      this.router.navigate(['/erroneous-books']);
    }
  }

  async onAiProcess(): Promise<void> {
    this.errorMessage = null;

    const b = this.book;
    if (!this.bookId || !b || this.isInfrastructureError) {
      this.errorMessage = 'No book data available to process.';
      this.cdr.detectChanges();
      return;
    }

    const payload: BookErrorRequest = {
      id: b.id,
      errors: this.bookErrors.map(e => e.message),
    };
    this.aiProcessing = true;
    this.cdr.detectChanges();
    try {
      const res = await firstValueFrom(this.bookErrorsService.fixBookErrors(payload));
      if ('fixedBook' in res) {
        // Success
        this.aiProcessing = false; // stop immediately for responsiveness
        this.cdr.detectChanges();
        await this.router.navigate(['/books', this.bookId, 'edit'], {
          state: {
            aiFixedBook: res.fixedBook,
            aiFixReview: {
              fieldOrigins: res.fieldOrigins,
              fieldSources: res.fieldSources,
              stillMissing: res.stillMissing,
              warnings: res.warnings,
            },
            book: this.book,
            returnTo: history.state?.['returnTo'],
          },
        });
      } else {
        // Failure response
        this.errorMessage = (res.error ?? '').toString().trim() || 'AI processing failed.';
        this.aiProcessing = false;
        this.cdr.detectChanges();
      }
    } catch (err: unknown) {
      this.aiProcessing = false;
      this.errorMessage = this.getErrorMessage(err, 'Unexpected error during AI processing');
      this.cdr.detectChanges();
    }
  }

  async onRetryScrap(): Promise<void> {
    this.errorMessage = null;
    const b = this.book;
    if (!b || !b.detailUrl) {
      this.errorMessage = 'No URL available to scrap.';
      this.cdr.detectChanges();
      return;
    }

    this.scrapingProcessing = true;
    this.cdr.detectChanges();
    try {
      const results = await firstValueFrom(
        this.collectionService.collectUrls({urls: [b.detailUrl]}),
      );
      this.scrapingProcessing = false;

      if (results && results.length > 0) {
        const first = results[0];
        if ('error' in first) {
          this.errorMessage = (first as ScrapPageErrorDTO | ScrapProcessErrorDTO).error;
        } else if ('id' in first) {
          // It's a ScrapedBookDTO
          const scraped = first as ScrapedBookDTO;
          const aiFixedBook: AiFixedBook = {
            id: b.id, // Use original book id to ensure consistency when saving
            authors: scraped.authors ?? [],
            categories: scraped.category ? [scraped.category] : [],
            title: scraped.title,
            cover: scraped.cover,
            description: scraped.description,
            isbn: scraped.isbn,
            language: scraped.language,
            pageCount: scraped.pageCount,
            publishedDate: scraped.publishedDate,
          };

          await this.router.navigate(['/books', this.bookId, 'edit'], {
            state: {aiFixedBook, book: this.book, returnTo: history.state?.['returnTo']},
          });
        } else {
          this.errorMessage = 'Unexpected response from scrapper.';
        }
      } else {
        this.errorMessage = 'No results returned from scrapper.';
      }
      this.cdr.detectChanges();
    } catch (err: unknown) {
      this.scrapingProcessing = false;
      this.errorMessage = this.getErrorMessage(err, 'Failed to retry scrap.');
      this.cdr.detectChanges();
    }
  }

  private getErrorMessage(err: unknown, fallback: string): string {
    const e = err && typeof err === 'object' && 'error' in err ? err.error : err;
    if (typeof e === 'string') {
      return e;
    }
    if (e && typeof e === 'object') {
      if ('message' in e && typeof e.message === 'string') {
        return e.message;
      }
      if ('error' in e && typeof e.error === 'string') {
        return e.error;
      }
    }
    return fallback;
  }
}
