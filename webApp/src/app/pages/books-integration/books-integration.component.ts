import {ChangeDetectionStrategy, Component, computed, inject, signal} from '@angular/core';
import {CommonModule} from '@angular/common';
import {toSignal} from '@angular/core/rxjs-interop';
import {FormsModule, NgForm} from '@angular/forms';
import {RouterLink} from '@angular/router';
import {BookRegistrationService} from '../../services/book-registration.service';
import {CollectionService} from '../../services/collection.service';
import {environment} from '../../../environments/environment';
import {
  CollectionProgressService,
  IntegrationState,
} from '../../services/collection-progress.service';
import {BooksCollectionRequest} from '../../services/dtos/scrapper/collection.dto';
import {maxConcurrencyFor, withinSourcePace} from '../../utils/collection-pace.utils';
import {toSafeExternalUrl} from '../../utils/security.utils';
import {InputTextModule} from 'primeng/inputtext';
import {ButtonModule} from 'primeng/button';
import {CardModule} from 'primeng/card';
import {MessageModule} from 'primeng/message';

@Component({
  selector: 'app-books-integration',
  standalone: true,
  imports: [
    CommonModule,
    FormsModule,
    RouterLink,
    InputTextModule,
    ButtonModule,
    CardModule,
    MessageModule,
  ],
  templateUrl: './books-integration.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['./books-integration.component.css'],
})
export class BooksIntegrationComponent {
  private readonly collectionService = inject(CollectionService);
  private readonly progressService = inject(CollectionProgressService);
  private readonly bookRegistration = inject(BookRegistrationService);

  /**
   * The sources whose collected covers this stack copies into its own storage, for the notice shown while any is
   * switched on (only admins reach this page, and only they may read the list). Each terms link is shown only when it
   * is an http(s) link.
   */
  private readonly copiedCoverSourceList = toSignal(this.bookRegistration.copiedCoverSources(), {initialValue: []});
  readonly copiedCoverSources = computed(() =>
    this.copiedCoverSourceList().map((source) => ({...source, termsUrl: toSafeExternalUrl(source.termsUrl)})),
  );

  // Switcher state
  readonly selectedDataSource = signal<'BOOKS_TO_SCRAPE' | 'GUTENBERG' | 'CROSSREF' | 'GOOGLE_BOOKS'>('BOOKS_TO_SCRAPE');

  /** Off when the collection service has no Google Books API key: Google would answer every request with a 429. */
  readonly googleBooksEnabled = environment.googleBooksEnabled;

  // Form fields
  labelSearch = 'intitle';
  valueSearch = '';
  booksToScrapeCategory = '';
  gutenbergQuery = '';
  crossrefQuery = '';

  // Advanced Web settings
  concurrency = 3;
  delayMs = 0;
  /** The most requests at once the collection service runs for the selected source. */
  readonly maxConcurrency = computed(() => maxConcurrencyFor(this.selectedDataSource()));
  readonly showAdvancedSettings = signal<boolean>(false);

  // Submission state
  readonly isStarting = signal<boolean>(false);
  readonly startError = signal<string | null>(null);
  readonly lastStartedSession = signal<{id: string; dataSource: string} | null>(null);

  // Live active session tracked via WebSocket
  readonly currentActiveSession = computed<IntegrationState | null>(() => {
    const last = this.lastStartedSession();
    if (!last) return null;
    return this.progressService.activeSessions().find((s) => s.id === last.id) ?? null;
  });

  get canSubmit(): boolean {
    const ds = this.selectedDataSource();
    if (ds === 'GOOGLE_BOOKS') {
      return (this.labelSearch || '').trim().length > 0;
    } else if (ds === 'BOOKS_TO_SCRAPE') {
      return (this.booksToScrapeCategory || '').trim().length > 0;
    } else if (ds === 'GUTENBERG') {
      return (this.gutenbergQuery || '').trim().length > 0;
    } else if (ds === 'CROSSREF') {
      return (this.crossrefQuery || '').trim().length > 0;
    }
    return false;
  }

  setStartPreset(concurrency: number, delayMs: number): void {
    this.concurrency = withinSourcePace(this.selectedDataSource(), concurrency);
    this.delayMs = delayMs;
  }

  submit(form: NgForm): void {
    if (!this.canSubmit || this.isStarting()) return;

    this.isStarting.set(true);
    this.startError.set(null);

    let payload: BooksCollectionRequest;
    let labelForLog = '';
    let valueForLog = '';
    const ds = this.selectedDataSource();
    let type: 'SCRAPE' | 'API' = 'SCRAPE';

    if (ds === 'GOOGLE_BOOKS') {
      type = 'API';
      const label = (this.labelSearch || '').trim();
      const query = (this.valueSearch || '').trim();
      payload = {
        type: 'API',
        dataSource: 'GOOGLE_BOOKS',
        label,
        query: query || null,
        concurrency: this.concurrency,
        delayMs: this.delayMs,
      };
      labelForLog = label;
      valueForLog = query;
    } else if (ds === 'BOOKS_TO_SCRAPE') {
      type = 'SCRAPE';
      const category = (this.booksToScrapeCategory || '').trim();
      payload = {
        type: 'SCRAPE',
        dataSource: 'BOOKS_TO_SCRAPE',
        searchText: category || null,
        concurrency: this.concurrency,
        delayMs: this.delayMs,
      };
      labelForLog = 'Books to Scrape';
      valueForLog = category;
    } else if (ds === 'GUTENBERG') {
      type = 'API';
      const text = (this.gutenbergQuery || '').trim();
      payload = {
        type: 'API',
        dataSource: 'GUTENBERG',
        query: text || null,
        concurrency: this.concurrency,
        delayMs: this.delayMs,
      };
      labelForLog = 'Gutenberg';
      valueForLog = text;
    } else if (ds === 'CROSSREF') {
      type = 'API';
      const text = (this.crossrefQuery || '').trim();
      payload = {
        type: 'API',
        dataSource: 'CROSSREF',
        query: text || null,
        concurrency: this.concurrency,
        delayMs: this.delayMs,
      };
      labelForLog = 'Crossref';
      valueForLog = text;
    } else {
      this.isStarting.set(false);
      return;
    }

    this.collectionService.startSession(payload).subscribe({
      next: (res) => {
        this.isStarting.set(false);
        const sessionId = res['sessionId'];
        if (sessionId) {
          this.lastStartedSession.set({id: sessionId, dataSource: ds});
          this.progressService.trackSession(
            sessionId,
            type,
            ds,
            labelForLog,
            valueForLog,
            payload.concurrency,
            payload.delayMs,
          );
        }
        this.reset(form);
      },
      error: (err) => {
        this.isStarting.set(false);
        this.startError.set(err?.error?.error || err?.message || 'Failed to start integration session.');
        console.error('[BooksIntegrationComponent] Failed to start collection session:', err);
      },
    });
  }

  reset(form?: NgForm): void {
    this.labelSearch = 'intitle';
    this.valueSearch = '';
    this.booksToScrapeCategory = '';
    this.gutenbergQuery = '';
    this.concurrency = 3;
    this.delayMs = 0;
    this.showAdvancedSettings.set(false);
    if (form) {
      form.resetForm({
        labelSearch: 'intitle',
        valueSearch: '',
        booksToScrapeCategory: '',
        gutenbergQuery: '',
        concurrency: 3,
        delayMs: 0,
      });
    }
  }

  pauseCurrentSession(): void {
    const session = this.currentActiveSession();
    if (!session?.id) return;
    this.collectionService.pauseSession(session.id).subscribe({
      next: () => {
        // Backend confirms pause and WebSocket streams progress update
      },
      error: (err) => {
        console.error('[BooksIntegrationComponent] Failed to pause session:', err);
      },
    });
  }

  cancelCurrentSession(): void {
    const session = this.currentActiveSession();
    if (!session?.id) return;
    this.progressService.cancelSession(session.id);
  }

  dismissCurrentSession(): void {
    this.lastStartedSession.set(null);
  }
}
