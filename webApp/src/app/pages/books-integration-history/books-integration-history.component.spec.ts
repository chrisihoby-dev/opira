import {ComponentFixture, TestBed} from '@angular/core/testing';
import {By} from '@angular/platform-browser';
import {provideRouter} from '@angular/router';
import {ButtonDirective} from 'primeng/button';
import {of, Subject, throwError} from 'rxjs';
import {HttpErrorResponse, HttpStatusCode} from '@angular/common/http';
import {BooksIntegrationHistoryComponent} from './books-integration-history.component';
import {CollectionService} from '../../services/collection.service';
import {
  CollectionProgressService,
  IntegrationState,
} from '../../services/collection-progress.service';
import {
  CollectionSessionResponse,
  CollectionSessionsPagedResponse,
} from '../../services/dtos/scrapper/collection.dto';
import {CollectionSessionProgressPayload} from '../../services/dtos/scrapper/collection-progress.dto';

describe('BooksIntegrationHistoryComponent', () => {
  let component: BooksIntegrationHistoryComponent;
  let fixture: ComponentFixture<BooksIntegrationHistoryComponent>;
  let mockCollectionService: {
    getSessions: ReturnType<typeof vi.fn>;
    pauseSession: ReturnType<typeof vi.fn>;
    resumeSession: ReturnType<typeof vi.fn>;
  };
  let mockProgressService: {
    mapToIntegrationState: ReturnType<typeof vi.fn>;
    streamProgress: ReturnType<typeof vi.fn>;
    cancelSession: ReturnType<typeof vi.fn>;
  };
  let progressSubject: Subject<CollectionSessionProgressPayload>;

  const sampleSessionResponse: CollectionSessionResponse = {
    id: 'sess-running-1',
    type: 'API',
    dataSource: 'GUTENBERG',
    searchText: 'Clean Code',
    status: 'IN_PROGRESS',
    startedAt: '2026-10-04T12:00:00Z',
    endedAt: null,
    totalHarvested: 10,
    totalScraped: 5,
    totalSuccess: 5,
    totalFailure: 0,
    externalErrors: 0,
    isHarvestingComplete: true,
    concurrency: 3,
    delayMs: 200,
    canPause: true,
    canResume: false,
  };

  const sampleIntegrationState: IntegrationState = {
    id: 'sess-running-1',
    type: 'API',
    dataSource: 'GUTENBERG',
    loading: true,
    harvestedCount: 10,
    processedCount: 5,
    successCount: 5,
    failureCount: 0,
    externalErrorsCount: 0,
    isHarvestingComplete: true,
    labelSearch: 'Gutenberg',
    valueSearch: 'Clean Code',
    timestamp: new Date('2026-10-04T12:00:00Z'),
    status: 'IN_PROGRESS',
    canPause: true,
    canResume: false,
    concurrency: 3,
    delayMs: 200,
  };

  const pagedResponse: CollectionSessionsPagedResponse = {
    items: [sampleSessionResponse],
    currentPage: 0,
    pageSize: 10,
    totalCount: 1,
    totalPages: 1,
    hasNext: false,
    hasPrevious: false,
  };

  beforeEach(async () => {
    progressSubject = new Subject<CollectionSessionProgressPayload>();

    mockCollectionService = {
      getSessions: vi.fn((params) =>
        of({...pagedResponse, pageSize: params?.pageSize ?? 10}),
      ),
      pauseSession: vi.fn().mockReturnValue(of({status: 'paused'})),
      resumeSession: vi.fn().mockReturnValue(of({status: 'resuming'})),
    };

    mockProgressService = {
      mapToIntegrationState: vi.fn().mockReturnValue({...sampleIntegrationState}),
      streamProgress: vi.fn().mockReturnValue(progressSubject.asObservable()),
      cancelSession: vi.fn(),
    };

    await TestBed.configureTestingModule({
      imports: [BooksIntegrationHistoryComponent],
      providers: [
        {provide: CollectionService, useValue: mockCollectionService},
        {provide: CollectionProgressService, useValue: mockProgressService},
        provideRouter([]),
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(BooksIntegrationHistoryComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture.destroy();
  });

  it('should create and load page 0 on init', () => {
    expect(component).toBeTruthy();
    expect(mockCollectionService.getSessions).toHaveBeenCalledWith({
      page: 0,
      pageSize: 10,
      status: undefined,
      dataSource: undefined,
    });
    expect(component.sessions().length).toBe(1);
    expect(component.sessions()[0].id).toBe('sess-running-1');
    expect(mockProgressService.streamProgress).toHaveBeenCalledWith('sess-running-1');
  });

  it('should update session state when WebSocket progress arrives', () => {
    progressSubject.next({
      status: 'IN_PROGRESS',
      totalHarvested: 10,
      totalScraped: 8,
      totalSuccess: 7,
      totalFailure: 1,
      externalErrors: 0,
      isHarvestingComplete: true,
      canPause: true,
      canResume: false,
    });

    const updated = component.sessions().find((s) => s.id === 'sess-running-1');
    expect(updated?.processedCount).toBe(8);
    expect(updated?.successCount).toBe(7);
    expect(updated?.failureCount).toBe(1);
  });

  it('should take the build from the live stream, keep it when absent and clear it when null', () => {
    const base = {
      status: 'IN_PROGRESS' as const,
      totalHarvested: 10,
      totalScraped: 8,
      totalSuccess: 7,
      totalFailure: 1,
      externalErrors: 0,
      isHarvestingComplete: true,
    };
    const current = () => component.sessions().find((s) => s.id === 'sess-running-1');

    progressSubject.next({...base, build: 'eddc036f'});
    expect(current()?.build).toBe('eddc036f');

    progressSubject.next({...base, totalScraped: 9});
    expect(current()?.processedCount).toBe(9);
    expect(current()?.build).toBe('eddc036f');

    progressSubject.next({...base, build: null});
    expect(current()?.build).toBeNull();
  });

  it('should show which build ran each session when known, and nothing when it is not', () => {
    component.sessions.set([
      {...sampleIntegrationState, build: 'eddc036f (dirty)'},
    ]);
    fixture.detectChanges();
    const origin = fixture.nativeElement.querySelector('[data-testid="run-origin"]');
    expect(origin).not.toBeNull();
    expect(origin.textContent).toContain('eddc036f (dirty)');

    component.sessions.set([{...sampleIntegrationState, build: null}]);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('[data-testid="run-origin"]')).toBeNull();
  });

  // PrimeNG loads the look of its buttons with the first of them: a class alone leaves a bare link on a page without one.
  it('draws the link to a new integration as a button, also when no session is there', () => {
    const buttonLinks = () => fixture.debugElement
      .queryAll(By.directive(ButtonDirective))
      .map(({nativeElement}) => `${nativeElement.getAttribute('href')} ${nativeElement.textContent.trim()}`);
    expect(buttonLinks()).toEqual(['/books-integration New Integration']);

    component.sessions.set([]);
    fixture.detectChanges();

    expect(buttonLinks()).toEqual(['/books-integration New Integration', '/books-integration Launch New Integration']);
  });

  it('names the buttons that only show an icon, each with its session', () => {
    const names = () => Array.from<HTMLElement>(fixture.nativeElement.querySelectorAll('.action-buttons button'))
      .map((button) => button.getAttribute('aria-label') ?? button.textContent?.trim());
    expect(names()).toEqual(['Pause', 'Cancel Session sess-run']);

    component.sessions.set([{...sampleIntegrationState, status: 'PAUSED', loading: false}]);
    fixture.detectChanges();
    expect(names()).toEqual(['Resume', 'Cancel Session sess-run']);

    component.sessions.set([{...sampleIntegrationState, status: 'COMPLETED', loading: false}]);
    fixture.detectChanges();
    expect(names()).toEqual(['Delete Log of Session sess-run']);
  });

  it('names the close button of the resume dialog', async () => {
    component.openResumeDialog({...sampleIntegrationState, status: 'PAUSED'});
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(document.querySelector('.p-dialog-close-button')?.getAttribute('aria-label')).toBe('Close');
  });

  it('says which status is chosen, not only by its colour', () => {
    component.setStatusFilter('PAUSED');
    fixture.detectChanges();

    const pressed = Array.from<HTMLElement>(fixture.nativeElement.querySelectorAll('.status-tab-btn[aria-pressed="true"]'));
    expect(pressed.map((button) => button.textContent?.trim())).toEqual(['Paused']);
  });

  it('says that the sessions could not be loaded, never that none ran, and tries the same page again', () => {
    const page = fixture.nativeElement as HTMLElement;
    const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => undefined);
    mockCollectionService.getSessions.mockReturnValueOnce(throwError(() => new Error('offline')));
    component.loadPage(2);
    fixture.detectChanges();
    errorSpy.mockRestore();

    expect(page.querySelector('[role="alert"]')?.textContent).toContain('The sessions cannot be loaded');
    expect(page.textContent).not.toContain('No Integration Sessions Found');
    expect(page.querySelector('.kpi-strip')).toBeNull();
    expect(component.sessions()).toEqual([]);

    page.querySelector<HTMLButtonElement>('app-load-failed button')!.click();
    fixture.detectChanges();
    expect(mockCollectionService.getSessions).toHaveBeenLastCalledWith(expect.objectContaining({page: 2}));
    expect(page.querySelector('app-load-failed')).toBeNull();
    expect(page.querySelector('.kpi-strip')).not.toBeNull();
    expect(component.sessions().length).toBe(1);
  });

  it('should reload with status filter when setStatusFilter is called', () => {
    component.setStatusFilter('PAUSED');

    expect(component.selectedStatus()).toBe('PAUSED');
    expect(mockCollectionService.getSessions).toHaveBeenCalledWith({
      page: 0,
      pageSize: 10,
      status: 'PAUSED',
      dataSource: undefined,
    });
  });

  it('should reload with dataSource filter when setDataSourceFilter is called', () => {
    component.setDataSourceFilter('GUTENBERG');

    expect(component.selectedDataSource()).toBe('GUTENBERG');
    expect(mockCollectionService.getSessions).toHaveBeenCalledWith({
      page: 0,
      pageSize: 10,
      status: undefined,
      dataSource: 'GUTENBERG',
    });
  });

  it('should show the status a session kept when its pause lost the race (409)', () => {
    mockCollectionService.pauseSession.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: HttpStatusCode.Conflict,
            error: {error: 'The session completed before the pause was applied', status: 'COMPLETED'},
          }),
      ),
    );
    const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => undefined);

    component.pause('sess-running-1');

    const kept = component.sessions().find((s) => s.id === 'sess-running-1');
    expect(kept?.status).toBe('COMPLETED');
    expect(kept?.canPause).toBe(false);
    expect(kept?.canResume).toBe(false);
    expect(errorSpy).not.toHaveBeenCalled();
    errorSpy.mockRestore();
  });

  it('should leave the session as it was when the pause fails for another reason', () => {
    mockCollectionService.pauseSession.mockReturnValue(
      throwError(() => new HttpErrorResponse({status: HttpStatusCode.InternalServerError})),
    );
    const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => undefined);
    const before = component.sessions().find((s) => s.id === 'sess-running-1');

    component.pause('sess-running-1');

    expect(component.sessions().find((s) => s.id === 'sess-running-1')).toEqual(before);
    expect(errorSpy).toHaveBeenCalled();
    errorSpy.mockRestore();
  });

  it('should pause an in-progress session', () => {
    component.pause('sess-running-1');

    expect(mockCollectionService.pauseSession).toHaveBeenCalledWith('sess-running-1');
    const paused = component.sessions().find((s) => s.id === 'sess-running-1');
    expect(paused?.status).toBe('PAUSED');
    expect(paused?.loading).toBe(false);
    expect(paused?.canResume).toBe(true);
  });

  it('should open resume dialog, set presets, and confirm resume', () => {
    const pausedSession: IntegrationState = {
      ...sampleIntegrationState,
      status: 'PAUSED',
      loading: false,
      canResume: true,
      canPause: false,
      concurrency: 1,
      delayMs: 1500,
    };

    component.openResumeDialog(pausedSession);
    expect(component.sessionResuming()).toEqual(pausedSession);
    expect(component.overrideConcurrency()).toBe(1);
    expect(component.overrideDelayMs()).toBe(1500);

    // Apply Turbo preset: a Gutenberg session runs at most 3 requests at once, and the field offers no more
    expect(component.resumeMaxConcurrency()).toBe(3);
    component.setResumePreset(5, 0);
    expect(component.overrideConcurrency()).toBe(3);
    expect(component.overrideDelayMs()).toBe(0);

    component.confirmResume();

    expect(mockCollectionService.resumeSession).toHaveBeenCalledWith('sess-running-1', {
      concurrency: 3,
      delayMs: 0,
    });
    expect(component.sessionResuming()).toBeNull();
  });

  it('shows the pace the service will run after a resume, not a pace above the source limits', () => {
    const pausedSession: IntegrationState = {
      ...sampleIntegrationState,
      status: 'PAUSED',
      loading: false,
      canResume: true,
      canPause: false,
    };
    component.sessions.set([pausedSession]);

    component.openResumeDialog(pausedSession);
    component.overrideConcurrency.set(8); // typed into the field, above Gutenberg's limit
    component.confirmResume();

    expect(mockCollectionService.resumeSession).toHaveBeenCalledWith('sess-running-1', {concurrency: 3, delayMs: 200});
    expect(component.sessions().find((s) => s.id === 'sess-running-1')?.concurrency).toBe(3);
  });

  it('should handle cancel and delete', () => {
    component.cancel('sess-running-1');
    expect(mockProgressService.cancelSession).toHaveBeenCalledWith('sess-running-1');
    expect(component.sessions()[0].status).toBe('FAILED');

    component.delete('sess-running-1');
    expect(component.sessions().length).toBe(0);
  });

  it('should handle page size change and reload', () => {
    component.onPageSizeChange(25);

    expect(component.pageSize()).toBe(25);
    expect(mockCollectionService.getSessions).toHaveBeenCalledWith({
      page: 0,
      pageSize: 25,
      status: undefined,
      dataSource: undefined,
    });
  });

  describe('Executive KPI Analytics', () => {
    it('should compute KPI totals from loaded sessions correctly', () => {
      expect(component.totalProcessedBooks()).toBe(5);
      expect(component.totalSuccessBooks()).toBe(5);
      expect(component.activeWorkflowsCount()).toBe(1);
      expect(component.pausedSessionsCount()).toBe(0);
      expect(component.totalFailuresCount()).toBe(0);

      // Add a paused and failed session
      const secondSession: IntegrationState = {
        ...sampleIntegrationState,
        id: 'sess-paused-2',
        status: 'PAUSED',
        loading: false,
        processedCount: 20,
        successCount: 18,
        failureCount: 2,
      };

      component.sessions.set([component.sessions()[0], secondSession]);

      expect(component.totalProcessedBooks()).toBe(25);
      expect(component.totalSuccessBooks()).toBe(23);
      expect(component.activeWorkflowsCount()).toBe(1);
      expect(component.pausedSessionsCount()).toBe(1);
      expect(component.totalFailuresCount()).toBe(2);
    });
  });

  describe('Search Query Filtering', () => {
    it('should filter sessions dynamically based on query string', () => {
      expect(component.filteredSessions().length).toBe(1);

      // Match by ID
      component.searchQuery.set('running-1');
      expect(component.filteredSessions().length).toBe(1);

      // Match by search value
      component.searchQuery.set('clean');
      expect(component.filteredSessions().length).toBe(1);

      // No match
      component.searchQuery.set('NonExistentTerm');
      expect(component.filteredSessions().length).toBe(0);

      // Clear search
      component.clearSearch();
      expect(component.searchQuery()).toBe('');
      expect(component.filteredSessions().length).toBe(1);
    });
  });

  describe('Live Telemetry Stream Tracking', () => {
    it('should track active stream count reactively', () => {
      expect(component.activeStreamCount()).toBe(1);

      // When session is paused, subscription is removed and count decrements
      component.pause('sess-running-1');
      expect(component.activeStreamCount()).toBe(0);
    });
  });
});
