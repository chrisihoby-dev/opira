import {inject, Injectable, signal} from '@angular/core';
import {Observable, Subscription, tap} from 'rxjs';
import {toObservable} from '@angular/core/rxjs-interop';
import {environment} from '../../environments/environment';
import {SupabaseService} from './supabase.service';
import {CollectionSessionProgressPayload} from './dtos/scrapper/collection-progress.dto';
import {CollectionSessionResponse, CollectionSessionsPagedResponse,} from './dtos/scrapper/collection.dto';
import {CollectionService} from './collection.service';

export interface IntegrationState {
  id: string;
  type: string; // 'SCRAPE' | 'API'
  dataSource: string; // 'BOOKS_TO_SCRAPE' | 'GUTENBERG' | 'CROSSREF' | 'GOOGLE_BOOKS'
  loading: boolean;
  harvestedCount: number;
  processedCount: number;
  successCount: number;
  failureCount: number;
  externalErrorsCount: number;
  isHarvestingComplete: boolean;
  labelSearch: string;
  valueSearch: string;
  timestamp: Date;
  status: string;
  pauseReason?: string | null;
  harvestError?: string | null;
  build?: string | null;
  canPause?: boolean;
  canResume?: boolean;
  concurrency?: number | null;
  delayMs?: number | null;
  optimisticUntil?: number;
}

@Injectable({
  providedIn: 'root',
})
export class CollectionProgressService {
  private readonly wsBaseUrl = environment.scrapperWsBaseUrl;
  private readonly supabase = inject(SupabaseService);
  private readonly collectionService = inject(CollectionService);

  private readonly sessions = signal<IntegrationState[]>([]);
  readonly activeSessions = this.sessions.asReadonly();
  private readonly activeSubscriptions = new Map<string, Subscription>();

  constructor() {
    toObservable(this.supabase.session).subscribe((session) => {
      if (session === null) {
        console.log('[CollectionProgressService] User logged out. Cleaning up sessions.');
        this.clearAndCancelAll();
      }
    });
  }

  /**
   * WS /collection/session/{sessionId}/progress
   *
   * Connects to the WebSocket endpoint and streams CollectionSessionProgressPayload messages
   * until the server closes the connection or the client unsubscribes.
   */
  streamProgress(sessionId: string): Observable<CollectionSessionProgressPayload> {
    return new Observable<CollectionSessionProgressPayload>((subscriber) => {
      const token = this.supabase.session()?.access_token;
      let wsUrl = `${this.wsBaseUrl}/collection/session/${sessionId}/progress`;
      if (token) {
        wsUrl += `?token=${encodeURIComponent(token)}`;
      }
      console.log('[CollectionProgressService] Connecting to', wsUrl);
      const ws = new WebSocket(wsUrl);

      ws.onmessage = (event) => {
        console.log('[CollectionProgressService] Raw message received:', event.data);
        try {
          const data: CollectionSessionProgressPayload = JSON.parse(event.data);
          console.log('[CollectionProgressService] Parsed message:', data);
          subscriber.next(data);
        } catch (e) {
          console.error('[CollectionProgressService] Failed to parse message:', e);
          subscriber.error(e);
        }
      };

      ws.onerror = (event) => {
        console.error('[CollectionProgressService] Error event:', event);
        subscriber.error(new Error('WebSocket connection error'));
      };

      ws.onclose = (event) => {
        console.log(
          '[CollectionProgressService] Connection closed — code:',
          event.code,
          'reason:',
          event.reason,
          'wasClean:',
          event.wasClean,
        );
        subscriber.complete();
      };

      return () => {
        console.log('[CollectionProgressService] Teardown — closing WebSocket');
        if (ws.readyState === WebSocket.OPEN || ws.readyState === WebSocket.CONNECTING) {
          ws.close();
        }
      };
    });
  }

  /**
   * Helper to map a CollectionSessionResponse DTO from the server to IntegrationState
   */
  mapToIntegrationState(session: CollectionSessionResponse): IntegrationState {
    return {
      id: session.id,
      type: session.type,
      dataSource: session.dataSource,
      loading: !['COMPLETED', 'PARTIALLY_COMPLETED', 'PAUSED', 'FAILED'].includes(session.status),
      harvestedCount: session.totalHarvested,
      processedCount: session.totalScraped,
      successCount: session.totalSuccess,
      failureCount: session.totalFailure,
      externalErrorsCount: session.externalErrors,
      isHarvestingComplete: session.isHarvestingComplete ?? true,
      labelSearch: session.searchLabel || session.dataSource || '',
      valueSearch: session.searchText || session.searchValue || '',
      timestamp: new Date(session.startedAt),
      status: session.status,
      pauseReason: session.pauseReason,
      harvestError: session.harvestError,
      build: session.build,
      canPause: session.canPause ?? ['IN_PROGRESS', 'HARVESTING', 'INITIALIZING', 'CREATED', 'PENDING'].includes(session.status),
      canResume: session.canResume ?? (session.status === 'PAUSED'),
      concurrency: session.concurrency,
      delayMs: session.delayMs,
    };
  }

  /**
   * Helper to subscribe to progress updates via WebSocket for a session.
   */
  subscribeToProgress(sessionId: string): void {
    if (this.activeSubscriptions.has(sessionId)) {
      return;
    }

    console.log(
      `[CollectionProgressService] Subscribing to WebSocket progress for session: ${sessionId}`,
    );

    const sub = this.streamProgress(sessionId).subscribe({
      next: (progress) => {
        this.sessions.update((list) =>
          list.map((item) => {
            if (item.id === sessionId) {
              const isOptimistic = item.optimisticUntil && Date.now() < item.optimisticUntil;
              // Ignore stale PAUSED messages immediately after we click Resume
              if (isOptimistic && progress.status === 'PAUSED') {
                console.log(`[CollectionProgressService] [${sessionId}] Ignoring stale PAUSED message during optimistic window`);
                return item;
              }
              
              // Clear optimistic flag if we get a real update (non-PAUSED)
              const newOptimisticUntil = progress.status !== 'PAUSED' ? undefined : item.optimisticUntil;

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
                // Absent means an older server: keep what we know. An explicit null means the location is unknown now.
                build: progress.build === undefined ? item.build : progress.build,
                canPause: progress.canPause ?? ['IN_PROGRESS', 'HARVESTING', 'INITIALIZING', 'CREATED', 'PENDING'].includes(progress.status),
                canResume: progress.canResume ?? (progress.status === 'PAUSED'),
                loading: !['COMPLETED', 'PARTIALLY_COMPLETED', 'PAUSED', 'FAILED'].includes(progress.status),
                optimisticUntil: newOptimisticUntil,
              };
            }
            return item;
          }),
        );
      },
      error: (err) => {
        console.error(`[CollectionProgressService] [${sessionId}] Connection error:`, err);
        this.sessions.update((list) =>
          list.map((item) => {
            if (item.id === sessionId) {
              const isOptimistic = item.optimisticUntil && Date.now() < item.optimisticUntil;
              if (isOptimistic) return item; // Don't fail it yet, we will retry
              return {...item, loading: false, status: 'FAILED'};
            }
            return item;
          }),
        );
        this.activeSubscriptions.delete(sessionId);
        this.checkAndReconnectOptimistic(sessionId);
      },
      complete: () => {
        console.log(`[CollectionProgressService] [${sessionId}] Stream completed.`);
        this.sessions.update((list) =>
          list.map((item) => {
            if (item.id === sessionId) {
              const isOptimistic = item.optimisticUntil && Date.now() < item.optimisticUntil;
              if (isOptimistic) return item; // Preserve optimistic UI state
              return {...item, loading: false};
            }
            return item;
          }),
        );
        this.activeSubscriptions.delete(sessionId);
        this.checkAndReconnectOptimistic(sessionId);
      },
    });

    this.activeSubscriptions.set(sessionId, sub);
  }

  private checkAndReconnectOptimistic(sessionId: string): void {
    const session = this.sessions().find(s => s.id === sessionId);
    if (session?.optimisticUntil && Date.now() < session.optimisticUntil) {
      console.log(`[CollectionProgressService] [${sessionId}] WS closed during optimistic window, reconnecting in 1s...`);
      setTimeout(() => {
        // Double check it hasn't expired before retrying
        const currentSession = this.sessions().find(s => s.id === sessionId);
        if (currentSession?.optimisticUntil && Date.now() < currentSession.optimisticUntil) {
          this.subscribeToProgress(sessionId);
        }
      }, 1000);
    }
  }

  trackSession(
    sessionId: string,
    type: string,
    dataSource: string,
    labelSearch: string,
    valueSearch: string,
    concurrency?: number | null,
    delayMs?: number | null,
  ): void {
    const newState: IntegrationState = {
      id: sessionId,
      type,
      dataSource,
      loading: true,
      harvestedCount: 0,
      processedCount: 0,
      successCount: 0,
      failureCount: 0,
      externalErrorsCount: 0,
      isHarvestingComplete: false,
      labelSearch,
      valueSearch,
      timestamp: new Date(),
      status: 'PENDING',
      canPause: true,
      canResume: false,
      concurrency,
      delayMs,
    };

    // Prepend new tracking job to the list
    this.sessions.update((list) => [newState, ...list]);

    this.subscribeToProgress(sessionId);
  }

  /**
   * Load historical sessions from the API and merge them with tracked sessions.
   * Connects WS stream for active/paused sessions.
   */
  loadHistoricalSessions(page = 0, pageSize = 50): Observable<CollectionSessionsPagedResponse> {
    return this.collectionService.getSessions({page, pageSize}).pipe(
      tap((response) => {
        response.items.forEach((session) => {
          const state = this.mapToIntegrationState(session);
          const existingIndex = this.sessions().findIndex((s) => s.id === session.id);

          if (existingIndex === -1) {
            // Append to list (history is appended, new ones are prepended)
            this.sessions.update((list) => [...list, state]);
          } else {
            // Update details if it's already there
            this.updateExistingSession(session.id, state);
          }

          // Subscribe to WS if active/paused
          if (state.loading) {
            this.subscribeToProgress(session.id);
          }
        });
      }),
    );
  }

  /**
   * Cancels progress stream tracking for a session.
   */
  cancelSession(sessionId: string): void {
    const sub = this.activeSubscriptions.get(sessionId);
    if (sub) {
      console.log(`[CollectionProgressService] Cancelling tracking for session: ${sessionId}`);
      sub.unsubscribe();
      this.activeSubscriptions.delete(sessionId);
    }
    this.sessions.update((list) =>
      list.map((item) => {
        if (item.id === sessionId) {
          return {...item, loading: false, status: 'FAILED'};
        }
        return item;
      }),
    );
  }

  /**
   * Deletes session record and cancels tracking if active.
   */
  deleteSession(sessionId: string): void {
    this.cancelSession(sessionId);
    this.sessions.update((list) => list.filter((item) => item.id !== sessionId));
  }

  /**
   * Clears finished sessions from history.
   */
  clearCompletedHistory(): void {
    this.sessions.update((list) => list.filter((item) => item.loading));
  }

  /**
   * Cleans up all connections and clears state.
   */
  clearAndCancelAll(): void {
    this.activeSubscriptions.forEach((sub) => sub.unsubscribe());
    this.activeSubscriptions.clear();
    this.sessions.set([]);
  }

  updateSessionSpeed(id: string, concurrency: number, delayMs: number): void {
    this.sessions.update((list) =>
      list.map((s) => (s.id === id ? {...s, concurrency, delayMs} : s)),
    );
  }

  resumeSessionTracking(id: string, concurrency?: number | null, delayMs?: number | null): void {
    this.sessions.update((list) =>
      list.map((s) =>
        s.id === id
          ? {
              ...s,
              status: 'IN_PROGRESS',
              loading: true,
              canPause: true,
              canResume: false,
              pauseReason: null,
              concurrency: concurrency !== undefined ? concurrency : s.concurrency,
              delayMs: delayMs !== undefined ? delayMs : s.delayMs,
              optimisticUntil: Date.now() + 6000,
            }
          : s,
      ),
    );
    this.subscribeToProgress(id);
  }

  private updateExistingSession(id: string, state: IntegrationState): void {
    this.sessions.update((list) =>
      list.map((s) => (s.id === id ? {...s, ...state} : s)),
    );
  }
}
