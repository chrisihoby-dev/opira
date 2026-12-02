import {TestBed} from '@angular/core/testing';
import {provideHttpClient} from '@angular/common/http';
import {HttpTestingController, provideHttpClientTesting} from '@angular/common/http/testing';
import {BookSearchService} from './book-search.service';
import {environment} from '../../environments/environment';

describe('BookSearchService', () => {
  let service: BookSearchService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [BookSearchService, provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(BookSearchService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  describe('searchErroneousBooks', () => {
    it('sends each problem once for every value, and the other parameters once', () => {
      service
        .searchErroneousBooks({
          searchTerm: 'kotlin',
          page: 2,
          pageSize: 20,
          source: 'API',
          missing: ['description', 'cover'],
          present: ['isbn'],
          afterId: 'rec-9',
        })
        .subscribe();

      const req = httpMock.expectOne((r) => r.url === `${environment.apiBaseUrl}/search/erroneous-books`);
      expect(req.request.params.getAll('missing')).toEqual(['description', 'cover']);
      expect(req.request.params.getAll('present')).toEqual(['isbn']);
      expect(req.request.params.get('afterId')).toBe('rec-9');
      expect(req.request.params.get('searchTerm')).toBe('kotlin');
      expect(req.request.params.get('page')).toBe('2');
      expect(req.request.params.get('pageSize')).toBe('20');
      expect(req.request.params.get('source')).toBe('API');
      req.flush({items: []});
    });

    it('sends nothing for what is not asked', () => {
      service.searchErroneousBooks({searchTerm: '', source: ''}).subscribe();

      const req = httpMock.expectOne((r) => r.url === `${environment.apiBaseUrl}/search/erroneous-books`);
      expect(req.request.params.keys()).toEqual([]);
      req.flush({items: []});
    });
  });

  describe('searchBooks', () => {
    it('still sends the plain search parameters', () => {
      service.searchBooks({searchTerm: 'dune', page: 0, pageSize: 10, source: 'SCRAP'}).subscribe();

      const req = httpMock.expectOne((r) => r.url === `${environment.apiBaseUrl}/search/books`);
      expect(req.request.params.get('searchTerm')).toBe('dune');
      expect(req.request.params.get('source')).toBe('SCRAP');
      expect(req.request.params.keys().sort()).toEqual(['page', 'pageSize', 'searchTerm', 'source']);
      req.flush({items: []});
    });

    it('sends each filter value once, the year range, and the request for facets', () => {
      service
        .searchBooks({
          searchTerm: 'war',
          languages: ['en', 'fr'],
          categories: ['fiction'],
          authors: ['Stephen King', 'Ann Author'],
          yearFrom: 1990,
          yearTo: 1999,
          facets: true,
        })
        .subscribe();

      const req = httpMock.expectOne((r) => r.url === `${environment.apiBaseUrl}/search/books`);
      expect(req.request.params.getAll('language')).toEqual(['en', 'fr']);
      expect(req.request.params.getAll('category')).toEqual(['fiction']);
      expect(req.request.params.getAll('author')).toEqual(['Stephen King', 'Ann Author']);
      expect(req.request.params.get('yearFrom')).toBe('1990');
      expect(req.request.params.get('yearTo')).toBe('1999');
      expect(req.request.params.get('facets')).toBe('true');
      req.flush({items: []});
    });

    it('sends nothing for a filter that is not set', () => {
      service
        .searchBooks({languages: [], categories: [], authors: [], yearFrom: null, yearTo: null, facets: false})
        .subscribe();

      const req = httpMock.expectOne((r) => r.url === `${environment.apiBaseUrl}/search/books`);
      expect(req.request.params.keys()).toEqual([]);
      req.flush({items: []});
    });
  });
});
