import {ComponentFixture, TestBed} from '@angular/core/testing';
import {provideRouter} from '@angular/router';
import {Signal, signal, WritableSignal} from '@angular/core';
import {of, throwError} from 'rxjs';
import {BooksIntegrationComponent} from './books-integration.component';
import {BookRegistrationService} from '../../services/book-registration.service';
import {CopiedCoverSource} from '../../services/dtos/book-registration/book-registration.dto';
import {CollectionService} from '../../services/collection.service';
import {
  CollectionProgressService,
  IntegrationState,
} from '../../services/collection-progress.service';
import {NgForm} from '@angular/forms';
import {environment} from '../../../environments/environment';

describe('BooksIntegrationComponent', () => {
  let component: BooksIntegrationComponent;
  let fixture: ComponentFixture<BooksIntegrationComponent>;
  let mockCollectionService: {
    startSession: ReturnType<typeof vi.fn>;
    pauseSession: ReturnType<typeof vi.fn>;
  };
  let activeSessionsSignal: WritableSignal<IntegrationState[]>;
  /** What the book API answers for the sources whose covers this stack copies; none by default, as copying is off. */
  let copiedSources: CopiedCoverSource[];
  let mockProgressService: {
    trackSession: ReturnType<typeof vi.fn>;
    cancelSession: ReturnType<typeof vi.fn>;
    activeSessions: Signal<IntegrationState[]>;
  };

  beforeEach(async () => {
    activeSessionsSignal = signal<IntegrationState[]>([]);
    copiedSources = [];

    mockCollectionService = {
      startSession: vi.fn().mockReturnValue(of({sessionId: 'sess-abc-123'})),
      pauseSession: vi.fn().mockReturnValue(of({status: 'paused'})),
    };

    mockProgressService = {
      trackSession: vi.fn(),
      cancelSession: vi.fn(),
      activeSessions: activeSessionsSignal.asReadonly(),
    };

    await TestBed.configureTestingModule({
      imports: [BooksIntegrationComponent],
      providers: [
        {provide: CollectionService, useValue: mockCollectionService},
        {provide: CollectionProgressService, useValue: mockProgressService},
        {provide: BookRegistrationService, useValue: {copiedCoverSources: vi.fn(() => of(copiedSources))}},
        provideRouter([]),
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(BooksIntegrationComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  describe('cover copy notice', () => {
    /** The notice of a page opened while the book API answers [sources], or null when there is none. */
    function noticeFor(sources: CopiedCoverSource[]): HTMLElement | null {
      copiedSources = sources;
      const page = TestBed.createComponent(BooksIntegrationComponent);
      page.detectChanges();
      return (page.nativeElement as HTMLElement).querySelector('.cover-copy-notice');
    }

    it('is not shown while every copy switch is off, as by default', () => {
      expect(noticeFor([])).toBeNull();
    });

    it('names each source copied, with a link to its terms, while any switch is on', () => {
      const notice = noticeFor([
        {name: 'gutenberg', host: 'gutenberg.org', termsUrl: 'https://www.gutenberg.org/policy/robot_access.html'},
        {name: 'open-library', host: 'covers.openlibrary.org', termsUrl: 'javascript:alert(1)'},
      ]);

      expect(notice).not.toBeNull();
      expect(notice!.textContent).toContain('COVER_COPY_SOURCES');
      expect(Array.from(notice!.querySelectorAll('.cover-copy-host')).map((h) => h.textContent?.trim())).toEqual([
        'gutenberg.org',
        'covers.openlibrary.org',
      ]);
      const links = Array.from(notice!.querySelectorAll('a')).map((a) => a.getAttribute('href'));
      expect(links).toEqual(['https://www.gutenberg.org/policy/robot_access.html']);
    });
  });

  describe('source switcher', () => {
    const sourceLabels = (f: ComponentFixture<BooksIntegrationComponent>): string[] =>
      Array.from((f.nativeElement as HTMLElement).querySelectorAll('.switcher-btn')).map((b) =>
        (b.textContent ?? '').trim(),
      );

    afterEach(() => {
      environment.googleBooksEnabled = true;
    });

    it('offers the four sources by default', () => {
      expect(sourceLabels(fixture)).toEqual(['Books to Scrape', 'Project Gutenberg API', 'Crossref API', 'Google Books API']);
    });

    it('does not offer Google Books when the collection service has no API key, as Google would refuse every request', () => {
      environment.googleBooksEnabled = false;
      const withoutGoogle = TestBed.createComponent(BooksIntegrationComponent);
      withoutGoogle.detectChanges();

      expect(sourceLabels(withoutGoogle)).toEqual(['Books to Scrape', 'Project Gutenberg API', 'Crossref API']);
    });
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });

  describe('canSubmit validation', () => {
    it('should open on Books to Scrape and be valid once a category is named', () => {
      expect(component.selectedDataSource()).toBe('BOOKS_TO_SCRAPE');
      component.booksToScrapeCategory = 'Mystery';
      expect(component.canSubmit).toBe(true);

      component.booksToScrapeCategory = '   ';
      expect(component.canSubmit).toBe(false);
    });

    it('should be valid for GOOGLE_BOOKS when labelSearch is non-empty', () => {
      component.selectedDataSource.set('GOOGLE_BOOKS');
      component.labelSearch = 'intitle';
      expect(component.canSubmit).toBe(true);

      component.labelSearch = '';
      expect(component.canSubmit).toBe(false);
    });

    it('should be valid for GUTENBERG when query is non-empty', () => {
      component.selectedDataSource.set('GUTENBERG');
      component.gutenbergQuery = 'Pride and Prejudice';
      expect(component.canSubmit).toBe(true);

      component.gutenbergQuery = '';
      expect(component.canSubmit).toBe(false);
    });

    it('should be valid for CROSSREF when query is non-empty', () => {
      component.selectedDataSource.set('CROSSREF');
      component.crossrefQuery = 'functional programming';
      expect(component.canSubmit).toBe(true);

      component.crossrefQuery = '  ';
      expect(component.canSubmit).toBe(false);
    });

  });

  describe('submit', () => {
    it('should launch session and track it on successful submit', () => {
      component.selectedDataSource.set('GUTENBERG');
      component.gutenbergQuery = 'Pride and Prejudice';
      component.concurrency = 3;
      component.delayMs = 200;

      const dummyForm = {
        resetForm: vi.fn(),
      } as unknown as NgForm;

      component.submit(dummyForm);

      expect(mockCollectionService.startSession).toHaveBeenCalledWith({
        type: 'API',
        dataSource: 'GUTENBERG',
        query: 'Pride and Prejudice',
        concurrency: 3,
        delayMs: 200,
      });

      expect(mockProgressService.trackSession).toHaveBeenCalledWith(
        'sess-abc-123',
        'API',
        'GUTENBERG',
        'Gutenberg',
        'Pride and Prejudice',
        3,
        200,
      );

      expect(component.lastStartedSession()).toEqual({
        id: 'sess-abc-123',
        dataSource: 'GUTENBERG',
      });
      expect(component.isStarting()).toBe(false);
    });

    it('should send a Crossref collection as a plain-text API query', () => {
      component.selectedDataSource.set('CROSSREF');
      component.crossrefQuery = ' functional programming ';

      component.submit({resetForm: vi.fn()} as unknown as NgForm);

      expect(mockCollectionService.startSession).toHaveBeenCalledWith({
        type: 'API',
        dataSource: 'CROSSREF',
        query: 'functional programming',
        concurrency: 3,
        delayMs: 0,
      });
    });

    it('should send the category of a Books to Scrape collection as its search text', () => {
      component.selectedDataSource.set('BOOKS_TO_SCRAPE');
      component.booksToScrapeCategory = ' Mystery ';

      component.submit({resetForm: vi.fn()} as unknown as NgForm);

      expect(mockCollectionService.startSession).toHaveBeenCalledWith({
        type: 'SCRAPE',
        dataSource: 'BOOKS_TO_SCRAPE',
        searchText: 'Mystery',
        concurrency: 3,
        delayMs: 0,
      });
      expect(mockProgressService.trackSession).toHaveBeenCalledWith(
        'sess-abc-123',
        'SCRAPE',
        'BOOKS_TO_SCRAPE',
        'Books to Scrape',
        'Mystery',
        3,
        0,
      );
    });

    it('should handle start session error gracefully', () => {
      mockCollectionService.startSession.mockReturnValue(
        throwError(() => new Error('Server unavailable')),
      );

      component.selectedDataSource.set('GUTENBERG');
      component.gutenbergQuery = 'Pride and Prejudice';

      const dummyForm = {
        resetForm: vi.fn(),
      } as unknown as NgForm;

      component.submit(dummyForm);

      expect(component.isStarting()).toBe(false);
      expect(component.startError()).toBe('Server unavailable');
      expect(component.lastStartedSession()).toBeNull();
    });

    it("should show the server's reason when a start is rejected", () => {
      mockCollectionService.startSession.mockReturnValue(
        throwError(() => ({
          status: 422,
          message: 'Http failure response: 422 Unprocessable Entity',
          error: {error: "books.toscrape.com has no category matching 'Austen'."},
        })),
      );

      component.selectedDataSource.set('BOOKS_TO_SCRAPE');
      component.booksToScrapeCategory = 'Austen';

      component.submit({resetForm: vi.fn()} as unknown as NgForm);

      expect(component.startError()).toBe("books.toscrape.com has no category matching 'Austen'.");
      expect(component.lastStartedSession()).toBeNull();
    });
  });

  describe('presets', () => {
    it('should set start preset concurrency and delay', () => {
      component.setStartPreset(5, 0);
      expect(component.concurrency).toBe(5);
      expect(component.delayMs).toBe(0);
    });

    it('keeps a preset within the limits of the selected source, and the field offers no more than that', () => {
      component.selectedDataSource.set('GUTENBERG');
      component.setStartPreset(5, 0);
      expect(component.concurrency).toBe(3);
      expect(component.maxConcurrency()).toBe(3);

      component.selectedDataSource.set('BOOKS_TO_SCRAPE');
      expect(component.maxConcurrency()).toBe(10);
    });
  });

  describe('in-cockpit live progress monitoring', () => {
    const dummyState: IntegrationState = {
      id: 'sess-abc-123',
      type: 'API',
      dataSource: 'GUTENBERG',
      loading: true,
      harvestedCount: 15,
      processedCount: 10,
      successCount: 9,
      failureCount: 1,
      externalErrorsCount: 0,
      isHarvestingComplete: true,
      labelSearch: 'Gutenberg',
      valueSearch: 'Pride and Prejudice',
      timestamp: new Date(),
      status: 'IN_PROGRESS',
      canPause: true,
      canResume: false,
    };

    it('should resolve currentActiveSession from progressService activeSessions', () => {
      expect(component.currentActiveSession()).toBeNull();

      component.lastStartedSession.set({id: 'sess-abc-123', dataSource: 'GUTENBERG'});
      expect(component.currentActiveSession()).toBeNull();

      activeSessionsSignal.set([dummyState]);
      expect(component.currentActiveSession()).toEqual(dummyState);
    });

    it('should pause active session when pauseCurrentSession is called', () => {
      activeSessionsSignal.set([dummyState]);
      component.lastStartedSession.set({id: 'sess-abc-123', dataSource: 'GUTENBERG'});

      component.pauseCurrentSession();

      expect(mockCollectionService.pauseSession).toHaveBeenCalledWith('sess-abc-123');
    });

    it('should cancel active session tracking when cancelCurrentSession is called', () => {
      activeSessionsSignal.set([dummyState]);
      component.lastStartedSession.set({id: 'sess-abc-123', dataSource: 'GUTENBERG'});

      component.cancelCurrentSession();

      expect(mockProgressService.cancelSession).toHaveBeenCalledWith('sess-abc-123');
    });

    it('should show which build runs the session once it is known', () => {
      component.lastStartedSession.set({id: 'sess-abc-123', dataSource: 'GUTENBERG'});
      activeSessionsSignal.set([
        {...dummyState, build: 'eddc036f (dirty)'},
      ]);
      fixture.detectChanges();

      const origin = fixture.nativeElement.querySelector('[data-testid="run-origin"]');
      expect(origin).not.toBeNull();
      expect(origin.textContent).toContain('eddc036f (dirty)');
    });

    it('should show nothing while the build is unknown', () => {
      component.lastStartedSession.set({id: 'sess-abc-123', dataSource: 'GUTENBERG'});

      activeSessionsSignal.set([{...dummyState, build: null}]);
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector('[data-testid="run-origin"]')).toBeNull();
    });

    it('should clear lastStartedSession when dismissCurrentSession is called', () => {
      component.lastStartedSession.set({id: 'sess-abc-123', dataSource: 'GUTENBERG'});
      expect(component.lastStartedSession()).not.toBeNull();

      component.dismissCurrentSession();
      expect(component.lastStartedSession()).toBeNull();
      expect(component.currentActiveSession()).toBeNull();
    });
  });
});

