import {TestBed} from '@angular/core/testing';
import {provideHttpClient} from '@angular/common/http';
import {HttpTestingController, provideHttpClientTesting} from '@angular/common/http/testing';
import {CollectionService} from './collection.service';
import {environment} from '../../environments/environment';
import {
  BooksCollectionRequest,
  CollectionSessionResponse,
  CollectionSessionsPagedResponse,
} from './dtos/scrapper/collection.dto';

describe('CollectionService', () => {
  let service: CollectionService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [CollectionService, provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(CollectionService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('should be created', () => {
    expect(service).toBeTruthy();
  });

  describe('collectUrls', () => {
    it('should POST url and return scrap items', () => {
      const mockResponse = [{id: '1', title: 'Book 1'}];
      const payload = {urls: ['http://example.com']};

      service.collectUrls(payload).subscribe((response) => {
        expect(response as unknown).toEqual(mockResponse);
      });

      const req = httpMock.expectOne(`${environment.scrapperApiBaseUrl}/collection/urls`);
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual(payload);
      req.flush(mockResponse);
    });
  });

  describe('startSession', () => {
    it('should POST start payload and return record with session id', () => {
      const mockResponse = {sessionId: 'session-123'};
      const payload: BooksCollectionRequest = {
        type: 'API',
        dataSource: 'GUTENBERG',
        query: 'Refactoring',
      };

      service.startSession(payload).subscribe((response) => {
        expect(response).toEqual(mockResponse);
      });

      const req = httpMock.expectOne(`${environment.scrapperApiBaseUrl}/collection/session/start`);
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual(payload);
      req.flush(mockResponse);
    });
  });

  describe('pauseSession', () => {
    it('should POST to pause session', () => {
      const mockResponse = {status: 'PAUSED'};
      const sessionId = 'session-123';

      service.pauseSession(sessionId).subscribe((response) => {
        expect(response).toEqual(mockResponse);
      });

      const req = httpMock.expectOne(
        `${environment.scrapperApiBaseUrl}/collection/session/session-123/pause`,
      );
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toBeNull();
      req.flush(mockResponse);
    });
  });

  describe('resumeSession', () => {
    it('should POST to resume session', () => {
      const mockResponse = {status: 'RESUMED'};
      const sessionId = 'session-123';

      service.resumeSession(sessionId).subscribe((response) => {
        expect(response).toEqual(mockResponse);
      });

      const req = httpMock.expectOne(
        `${environment.scrapperApiBaseUrl}/collection/session/session-123/resume`,
      );
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toBeNull();
      req.flush(mockResponse);
    });
  });

  describe('getSession', () => {
    it('should GET a specific session by id', () => {
      const mockResponse: CollectionSessionResponse = {
        id: 'session-123',
        type: 'API',
        dataSource: 'GUTENBERG',
        status: 'IN_PROGRESS',
        startedAt: '2026-06-11T20:00:00Z',
        totalHarvested: 10,
        totalScraped: 5,
        totalSuccess: 4,
        totalFailure: 1,
        externalErrors: 0,
        isHarvestingComplete: true,
      };

      service.getSession('session-123').subscribe((response) => {
        expect(response).toEqual(mockResponse);
      });

      const req = httpMock.expectOne(
        `${environment.scrapperApiBaseUrl}/collection/session/session-123`,
      );
      expect(req.request.method).toBe('GET');
      req.flush(mockResponse);
    });
  });

  describe('getSessions', () => {
    it('should GET paged sessions with correct HttpParams', () => {
      const mockResponse: CollectionSessionsPagedResponse = {
        items: [
          {
            id: 'session-123',
            type: 'API',
            dataSource: 'GUTENBERG',
            status: 'COMPLETED',
            startedAt: '2026-06-11T20:00:00Z',
            totalHarvested: 10,
            totalScraped: 10,
            totalSuccess: 10,
            totalFailure: 0,
            externalErrors: 0,
            isHarvestingComplete: true,
          },
        ],
        currentPage: 0,
        pageSize: 10,
        totalCount: 1,
        totalPages: 1,
        hasNext: false,
        hasPrevious: false,
      };

      const params = {
        page: 0,
        pageSize: 10,
        status: 'COMPLETED',
        type: 'SCRAPE',
        startDate: '2026-06-11T00:00:00Z',
        endDate: '2026-06-11T23:59:59Z',
      };

      service.getSessions(params).subscribe((response) => {
        expect(response).toEqual(mockResponse);
      });

      const req = httpMock.expectOne((request) => {
        const urlMatch = request.url === `${environment.scrapperApiBaseUrl}/collection/sessions`;
        const pageMatch = request.params.get('page') === '0';
        const pageSizeMatch = request.params.get('pageSize') === '10';
        const statusMatch = request.params.get('status') === 'COMPLETED';
        const typeMatch = request.params.get('type') === 'SCRAPE';
        const startDateMatch = request.params.get('startDate') === '2026-06-11T00:00:00Z';
        const endDateMatch = request.params.get('endDate') === '2026-06-11T23:59:59Z';
        return (
          urlMatch &&
          pageMatch &&
          pageSizeMatch &&
          statusMatch &&
          typeMatch &&
          startDateMatch &&
          endDateMatch
        );
      });

      expect(req.request.method).toBe('GET');
      req.flush(mockResponse);
    });

    it('should GET paged sessions with no query parameters if empty params provided', () => {
      const mockResponse: CollectionSessionsPagedResponse = {
        items: [],
        currentPage: 0,
        pageSize: 10,
        totalCount: 0,
        totalPages: 0,
        hasNext: false,
        hasPrevious: false,
      };

      service.getSessions().subscribe((response) => {
        expect(response).toEqual(mockResponse);
      });

      const req = httpMock.expectOne((request) => {
        const urlMatch = request.url === `${environment.scrapperApiBaseUrl}/collection/sessions`;
        const hasParams = request.params.keys().length === 0;
        return urlMatch && hasParams;
      });

      expect(req.request.method).toBe('GET');
      req.flush(mockResponse);
    });
  });
});
