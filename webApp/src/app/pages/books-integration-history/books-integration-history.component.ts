import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  OnDestroy,
  OnInit,
  signal,
} from '@angular/core';
import {CommonModule} from '@angular/common';
import {FormsModule} from '@angular/forms';
import {RouterLink} from '@angular/router';
import {ButtonModule} from 'primeng/button';
import {CardModule} from 'primeng/card';
import {InputTextModule} from 'primeng/inputtext';
import {Dialog} from 'primeng/dialog';
import {CollectionService} from '../../services/collection.service';
import {
  CollectionProgressService,
  IntegrationState,
} from '../../services/collection-progress.service';
import {LoadFailedComponent} from '../../components/load-failed/load-failed.component';
import {PaginatorComponent} from '../../components/paginator/paginator.component';
import {ResumeSessionRequest} from '../../services/dtos/scrapper/collection.dto';
import {maxConcurrencyFor, withinSourcePace} from '../../utils/collection-pace.utils';
import {Subscription} from 'rxjs';
import {HttpErrorResponse, HttpStatusCode} from '@angular/common/http';

/** The status a session kept when its pause lost the race (409 Conflict), or null for any other error. */
function pauseConflictStatus(err: unknown): string | null {
  if (!(err instanceof HttpErrorResponse) || err.status !== HttpStatusCode.Conflict) return null;
  const body: unknown = err.error;
  if (typeof body !== 'object' || body === null || !('status' in body)) return null;
  return typeof body.status === 'string' ? body.status : null;
}

@Component({
  selector: 'app-books-integration-history',
  standalone: true,
  imports: [
    CommonModule,
    FormsModule,
    RouterLink,
    ButtonModule,
    CardModule,
    InputTextModule,
    Dialog,
    LoadFailedComponent,
    PaginatorComponent,
  ],
  templateUrl: './books-integration-history.component.html',
  styleUrls: ['./books-integration-history.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BooksIntegrationHistoryComponent implements OnInit, OnDestroy {
  private readonly collectionService = inject(CollectionService);
  private readonly progressService = inject(CollectionProgressService);

  // Filter signals
  readonly selectedStatus = signal<string>('ALL');
  readonly selectedDataSource = signal<string>('ALL');
  readonly searchQuery = signal<string>('');

  // Paged sessions
  readonly sessions = signal<IntegrationState[]>([]);
  readonly loading = signal<boolean>(false);
  /** The last request got no list: never shown as "no session". */
  readonly failed = signal<boolean>(false);

  // Active WebSocket subscriptions for currently displayed page
  private readonly pageSubscriptions = new Map<string, Subscription>();
  readonly activeStreamCount = signal<number>(0);

  // Filtered sessions by keyword search
  readonly filteredSessions = computed<IntegrationState[]>(() => {
    const query = this.searchQuery().trim().toLowerCase();
    const list = this.sessions();
    if (!query) return list;
    return list.filter((s) => {
      const idMatch = s.id?.toLowerCase().includes(query) ?? false;
      const valueMatch = s.valueSearch?.toLowerCase().includes(query) ?? false;
      const labelMatch = s.labelSearch?.toLowerCase().includes(query) ?? false;
      const dsMatch = s.dataSource?.toLowerCase().includes(query) ?? false;
      const statusMatch = s.status?.toLowerCase().includes(query) ?? false;
      return idMatch || valueMatch || labelMatch || dsMatch || statusMatch;
    });
  });

  // KPI Summary Metrics
  readonly totalProcessedBooks = computed<number>(() =>
    this.sessions().reduce((sum, s) => sum + (s.processedCount || 0), 0),
  );

  readonly totalSuccessBooks = computed<number>(() =>
    this.sessions().reduce((sum, s) => sum + (s.successCount || 0), 0),
  );

  readonly activeWorkflowsCount = computed<number>(() =>
    this.sessions().filter((s) => s.loading && s.status !== 'PAUSED').length,
  );

  readonly pausedSessionsCount = computed<number>(() =>
    this.sessions().filter((s) => s.status === 'PAUSED').length,
  );

  readonly totalFailuresCount = computed<number>(() =>
    this.sessions().reduce((sum, s) => sum + (s.failureCount || 0), 0),
  );

  clearSearch(): void {
    this.searchQuery.set('');
  }

  // Pagination signals
  readonly currentPage = signal<number>(0);
  readonly pageSize = signal<number>(10);
  readonly totalCount = signal<number>(0);
  readonly totalPages = signal<number>(0);
  readonly hasNext = signal<boolean>(false);
  readonly hasPrevious = signal<boolean>(false);

  // Resume dialog state
  readonly sessionResuming = signal<IntegrationState | null>(null);
  readonly overrideConcurrency = signal<number>(3);
  readonly overrideDelayMs = signal<number>(0);

  readonly statusOptions = [
    {label: 'All Sessions', value: 'ALL', icon: 'pi-list'},
    {label: 'Running', value: 'IN_PROGRESS', icon: 'pi-spin pi-spinner'},
    {label: 'Paused', value: 'PAUSED', icon: 'pi-pause'},
    {label: 'Failed', value: 'FAILED', icon: 'pi-exclamation-triangle'},
    {label: 'Completed', value: 'COMPLETED', icon: 'pi-check'},
  ];

  readonly dataSourceOptions = [
    {label: 'All Sources', value: 'ALL'},
    {label: 'Books to Scrape', value: 'BOOKS_TO_SCRAPE'},
    {label: 'Gutenberg', value: 'GUTENBERG'},
    {label: 'Crossref', value: 'CROSSREF'},
    {label: 'Google Books', value: 'GOOGLE_BOOKS'},
  ];

  ngOnInit(): void {
    this.loadPage(0);
  }

  ngOnDestroy(): void {
    this.clearSubscriptions();
  }

  setStatusFilter(status: string): void {
    if (this.selectedStatus() !== status) {
      this.selectedStatus.set(status);
      this.loadPage(0);
    }
  }

  setDataSourceFilter(dataSource: string): void {
    if (this.selectedDataSource() !== dataSource) {
      this.selectedDataSource.set(dataSource);
      this.loadPage(0);
    }
  }

  loadPage(page: number): void {
    this.loading.set(true);
    this.clearSubscriptions();

    const statusParam =
      this.selectedStatus() === 'ALL' ? undefined : this.selectedStatus();
    const dsParam =
      this.selectedDataSource() === 'ALL' ? undefined : this.selectedDataSource();

    this.collectionService
      .getSessions({
        page,
        pageSize: this.pageSize(),
        status: statusParam,
        dataSource: dsParam,
      })
      .subscribe({
        next: (res) => {
          const mappedItems = res.items.map((session) =>
            this.progressService.mapToIntegrationState(session),
          );

          this.sessions.set(mappedItems);
          this.currentPage.set(res.currentPage);
          this.pageSize.set(res.pageSize);
          this.totalCount.set(res.totalCount);
          this.totalPages.set(res.totalPages);
          this.hasNext.set(res.hasNext);
          this.hasPrevious.set(res.hasPrevious);
          this.loading.set(false);
          this.failed.set(false);

          // Stream progress for any active sessions on this page
          mappedItems.forEach((item) => {
            if (item.loading) {
              this.subscribeToSessionProgress(item.id);
            }
          });
        },
        error: (err) => {
          console.error('[BooksIntegrationHistory] Failed to load sessions:', err);
          // The sessions of another page or filter would not be what was asked.
          this.sessions.set([]);
          this.currentPage.set(page);
          this.loading.set(false);
          this.failed.set(true);
        },
      });
  }

  private subscribeToSessionProgress(sessionId: string): void {
    if (this.pageSubscriptions.has(sessionId)) return;

    const sub = this.progressService.streamProgress(sessionId).subscribe({
      next: (progress) => {
        this.sessions.update((list) =>
          list.map((item) => {
            if (item.id === sessionId) {
              const isOptimistic =
                item.optimisticUntil && Date.now() < item.optimisticUntil;
              if (isOptimistic && progress.status === 'PAUSED') {
                return item;
              }
              const newOptimisticUntil =
                progress.status !== 'PAUSED' ? undefined : item.optimisticUntil;

              return {
                ...item,
                status: progress.status,
                harvestedCount: progress.totalHarvested,
                processedCount: progress.totalScraped,
                successCount: progress.totalSuccess,
                failureCount: progress.totalFailure,
                externalErrorsCount: progress.externalErrors,
                isHarvestingComplete: progress.isHarvestingComplete,
                pauseReason: progress.pauseReason,
                harvestError: progress.harvestError,
                build: progress.build === undefined ? item.build : progress.build,
                canPause:
                  progress.canPause ??
                  [
                    'IN_PROGRESS',
                    'HARVESTING',
                    'INITIALIZING',
                    'CREATED',
                    'PENDING',
                  ].includes(progress.status),
                canResume:
                  progress.canResume ?? progress.status === 'PAUSED',
                loading: ![
                  'COMPLETED',
                  'PARTIALLY_COMPLETED',
                  'PAUSED',
                  'FAILED',
                ].includes(progress.status),
                optimisticUntil: newOptimisticUntil,
              };
            }
            return item;
          }),
        );
      },
      error: () => {
        this.pageSubscriptions.delete(sessionId);
        this.activeStreamCount.set(this.pageSubscriptions.size);
      },
      complete: () => {
        this.pageSubscriptions.delete(sessionId);
        this.activeStreamCount.set(this.pageSubscriptions.size);
      },
    });

    this.pageSubscriptions.set(sessionId, sub);
    this.activeStreamCount.set(this.pageSubscriptions.size);
  }

  private clearSubscriptions(): void {
    this.pageSubscriptions.forEach((sub) => sub.unsubscribe());
    this.pageSubscriptions.clear();
    this.activeStreamCount.set(0);
  }

  pause(id: string): void {
    this.collectionService.pauseSession(id).subscribe({
      next: () => this.showStoppedSession(id, 'PAUSED'),
      error: (err: unknown) => {
        // 409: the session completed, failed or was paused by the engine before the pause applied; show what it kept.
        const keptStatus = pauseConflictStatus(err);
        if (keptStatus) {
          this.showStoppedSession(id, keptStatus);
        } else {
          console.error('[BooksIntegrationHistory] Failed to pause session:', err);
        }
      },
    });
  }

  /** Shows a session that is no longer running in [status], and stops following its progress. */
  private showStoppedSession(id: string, status: string): void {
    this.sessions.update((list) =>
      list.map((item) =>
        item.id === id
          ? {
              ...item,
              status,
              loading: false,
              canPause: false,
              canResume: status === 'PAUSED',
            }
          : item,
      ),
    );
    const sub = this.pageSubscriptions.get(id);
    if (sub) {
      sub.unsubscribe();
      this.pageSubscriptions.delete(id);
      this.activeStreamCount.set(this.pageSubscriptions.size);
    }
  }

  /** The most requests at once the collection service runs for the session being resumed. */
  readonly resumeMaxConcurrency = computed(() => maxConcurrencyFor(this.sessionResuming()?.dataSource));

  openResumeDialog(integration: IntegrationState): void {
    this.overrideConcurrency.set(integration.concurrency ?? 3);
    this.overrideDelayMs.set(integration.delayMs ?? 0);
    this.sessionResuming.set(integration);
  }

  closeResumeDialog(): void {
    this.sessionResuming.set(null);
  }

  setResumePreset(concurrency: number, delayMs: number): void {
    this.overrideConcurrency.set(withinSourcePace(this.sessionResuming()?.dataSource, concurrency));
    this.overrideDelayMs.set(delayMs);
  }

  confirmResume(): void {
    const session = this.sessionResuming();
    if (!session) return;

    // The pace the service will run, so the list shows the real one before the next refresh.
    const concurrency = withinSourcePace(session.dataSource, this.overrideConcurrency());
    const payload: ResumeSessionRequest = {
      concurrency,
      delayMs: this.overrideDelayMs(),
    };

    this.collectionService.resumeSession(session.id, payload).subscribe({
      next: () => {
        this.sessions.update((list) =>
          list.map((item) =>
            item.id === session.id
              ? {
                  ...item,
                  status: 'IN_PROGRESS',
                  loading: true,
                  canPause: true,
                  canResume: false,
                  pauseReason: null,
                  concurrency,
                  delayMs: this.overrideDelayMs(),
                  optimisticUntil: Date.now() + 6000,
                }
              : item,
          ),
        );
        this.closeResumeDialog();
        this.subscribeToSessionProgress(session.id);
      },
      error: (err) => {
        console.error('[BooksIntegrationHistory] Failed to resume session:', err);
        this.closeResumeDialog();
      },
    });
  }

  cancel(id: string): void {
    this.progressService.cancelSession(id);
    this.sessions.update((list) =>
      list.map((item) =>
        item.id === id ? {...item, status: 'FAILED', loading: false} : item,
      ),
    );
    const sub = this.pageSubscriptions.get(id);
    if (sub) {
      sub.unsubscribe();
      this.pageSubscriptions.delete(id);
      this.activeStreamCount.set(this.pageSubscriptions.size);
    }
  }

  delete(id: string): void {
    this.cancel(id);
    this.sessions.update((list) => list.filter((item) => item.id !== id));
  }

  // Paginator events
  firstPage(): void {
    this.loadPage(0);
  }

  prevPage(): void {
    if (this.hasPrevious()) {
      this.loadPage(this.currentPage() - 1);
    }
  }

  nextPage(): void {
    if (this.hasNext()) {
      this.loadPage(this.currentPage() + 1);
    }
  }

  lastPage(): void {
    const last = this.totalPages() - 1;
    if (last >= 0) {
      this.loadPage(last);
    }
  }

  onPageSizeChange(newSize: number): void {
    this.pageSize.set(newSize);
    this.loadPage(0);
  }
}
