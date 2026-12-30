import {ChangeDetectionStrategy, Component, inject, input, output} from '@angular/core';
import {CommonModule} from '@angular/common';
import {Card} from 'primeng/card';
import {Button} from 'primeng/button';
import {BookSearchItemDto, ErroneousBookDto, ErroneousBookSearchItemDto, BookErrorDetailDto, MissingFieldKey} from '../../services/dtos/book-search/book-search.dto';
import {BookDto} from '../../services/dtos/book/book.dto';
import {SupabaseService} from '../../services/supabase.service';
import {fieldLabel} from '../../utils/erroneous-filter.utils';
import {isOnInteractiveElement} from '../../utils/click.utils';
import {nextCoverSource, toSafeExternalUrl} from '../../utils/security.utils';
import {DEFAULT_COVER} from '../../utils/default-cover';

export type AnyBookItem = BookDto | BookSearchItemDto | ErroneousBookDto | ErroneousBookSearchItemDto;

@Component({
  selector: 'app-book-card',
  standalone: true,
  imports: [CommonModule, Card, Button],
  templateUrl: './book-card.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['./book-card.component.css'],
})
export class BookCardComponent {
  private readonly supabase = inject(SupabaseService);
  readonly isAdmin = this.supabase.isAdmin;

  readonly book = input.required<AnyBookItem>();
  readonly showErrors = input<boolean>(true);

  readonly view = output<AnyBookItem>();

  /** An erroneous record (it has a list of errors); these have no language to show. */
  get isErroneousRecord(): boolean {
    return 'errors' in this.book();
  }

  /** What an erroneous record lacks, named as on the list page, so the card says it at a glance. */
  get missingFieldLabels(): string[] {
    const b = this.book();
    const keys = 'missingFields' in b ? ((b as {missingFields?: MissingFieldKey[]}).missingFields ?? []) : [];
    return keys.map(fieldLabel);
  }

  get isInfrastructureError(): boolean {
    const b = this.book();
    return 'type' in b && b.type === 'InfrastructureErrorDto';
  }

  get hasErrors(): boolean {
    const b = this.book();
    return 'errors' in b && Array.isArray(b.errors) && b.errors.length > 0;
  }

  get bookErrors(): BookErrorDetailDto[] {
    const b = this.book();
    return 'errors' in b ? b.errors : [];
  }

  get bookSource(): 'API' | 'SCRAP' | null {
    const b = this.book();
    if ('source' in b) {
      return (b as BookSearchItemDto | ErroneousBookSearchItemDto).source.toUpperCase() === 'API' ? 'API' : 'SCRAP';
    }
    if ('type' in b) {
      const type = (b as BookDto | ErroneousBookDto).type;
      if (type === 'apiBookDto') return 'API';
      if (type === 'scrapedBookDto') return 'SCRAP';
    }
    return null;
  }

  get bookTitle(): string | null {
    const b = this.book();
    return 'title' in b ? (b as {title?: string | null}).title ?? null : null;
  }

  get bookCover(): string | null {
    const b = this.book();
    return 'cover' in b ? (b as {cover?: string | null}).cover ?? null : null;
  }

  /** The source's own cover link, kept when the cover is a copy on the stack's storage. */
  get bookOriginalCover(): string | null {
    const b = this.book();
    return 'originalCover' in b ? (b as {originalCover?: string | null}).originalCover ?? null : null;
  }

  get bookAuthors(): string[] {
    const b = this.book();
    return 'authors' in b ? (b as {authors?: string[]}).authors ?? [] : [];
  }

  get bookCategories(): string[] {
    const b = this.book();
    return 'categories' in b ? (b as {categories?: string[]}).categories ?? [] : [];
  }

  get bookLanguage(): string | null {
    const b = this.book();
    return 'language' in b ? (b as {language?: string | null}).language ?? null : null;
  }

  get bookDetailUrl(): string | null {
    const b = this.book();
    const raw = 'detailUrl' in b ? (b as {detailUrl?: string | null}).detailUrl ?? null : null;
    return toSafeExternalUrl(raw);
  }

  get hasDownloadLinks(): boolean {
    const b = this.book();
    if (!('downloadLinks' in b)) return false;
    const links = (b as {downloadLinks?: Record<string, string> | null}).downloadLinks;
    return !!links && typeof links === 'object' && Object.keys(links).length > 0;
  }

  get displayBook(): AnyBookItem {
    return this.book();
  }

  // tiny inline SVG placeholder for missing images
  readonly defaultCover = DEFAULT_COVER;

  /** A cover that fails falls back to the source's own link, when the book keeps one, then to the placeholder. */
  onImgError(e: Event): void {
    const img = e.target as HTMLImageElement | null;
    const next = img ? nextCoverSource(img.src, this.bookOriginalCover, this.defaultCover) : null;
    if (img && next) {
      img.src = next;
    }
  }

  onViewClick(): void {
    this.view.emit(this.book());
  }

  /** A click anywhere on the card opens the book, unless it landed on a link, a button or the errors fold-out. */
  onCardClick(event: Event): void {
    if (!isOnInteractiveElement(event)) {
      this.onViewClick();
    }
  }

}
