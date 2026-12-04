import {TestBed} from '@angular/core/testing';
import {provideHttpClient} from '@angular/common/http';
import {HttpTestingController, provideHttpClientTesting} from '@angular/common/http/testing';
import {BookRegistrationService} from './book-registration.service';
import {environment} from '../../environments/environment';
import {BookRegisterFailureResponse} from './dtos/book-registration/book-registration.dto';

describe('BookRegistrationService', () => {
  let service: BookRegistrationService;
  let httpMock: HttpTestingController;
  const coversUrl = `${environment.apiBaseUrl}/books/covers`;
  const file = new File([new Uint8Array([0x89, 0x50, 0x4e, 0x47])], 'cover.png', {type: 'image/png'});

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [BookRegistrationService, provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(BookRegistrationService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  describe('uploadCover', () => {
    it('POSTs the file itself as the body and emits the stored path', () => {
      let received: unknown;

      service.uploadCover(file).subscribe((res) => (received = res));

      const req = httpMock.expectOne(coversUrl);
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toBe(file);
      req.flush({path: '/storage/v1/object/public/images/books-cover/abc.png'});

      expect(received).toEqual({path: '/storage/v1/object/public/images/books-cover/abc.png'});
      expect(service.isCoverStored(received as {path: string})).toBe(true);
    });

    it.each([400, 413, 500])('emits the failure body via next for HTTP %i', (status) => {
      const failure: BookRegisterFailureResponse = {type: 'SOME_ERROR', errors: ['Image is too large (max 5 MB).']};
      let received: unknown;
      let errored = false;

      service.uploadCover(file).subscribe({next: (res) => (received = res), error: () => (errored = true)});
      httpMock.expectOne(coversUrl).flush(failure, {status, statusText: 'error'});

      expect(errored).toBe(false);
      expect(received).toEqual(failure);
      expect(service.isCoverStored(received as BookRegisterFailureResponse)).toBe(false);
    });

    it('keeps other errors, and a 413 without our failure body, on the error channel', () => {
      const statuses: number[] = [];

      service.uploadCover(file).subscribe({error: (err) => statuses.push(err.status)});
      httpMock.expectOne(coversUrl).flush('Forbidden', {status: 403, statusText: 'Forbidden'});
      service.uploadCover(file).subscribe({error: (err) => statuses.push(err.status)});
      httpMock.expectOne(coversUrl).flush('<html>413 Request Entity Too Large</html>', {status: 413, statusText: 'Too Large'});

      expect(statuses).toEqual([403, 413]);
    });
  });

  describe('copiedCoverSources', () => {
    const url = `${environment.apiBaseUrl}/books/covers/copied-sources`;
    const gutenberg = {
      name: 'gutenberg',
      host: 'gutenberg.org',
      termsUrl: 'https://www.gutenberg.org/policy/robot_access.html',
    };

    it('GETs the sources this stack copies covers from', () => {
      let received: unknown;

      service.copiedCoverSources().subscribe((sources) => (received = sources));

      const req = httpMock.expectOne(url);
      expect(req.request.method).toBe('GET');
      req.flush({sources: [gutenberg]});

      expect(received).toEqual([gutenberg]);
    });

    it('emits no source when the answer cannot be read, so the notice stays hidden', () => {
      const received: unknown[] = [];

      service.copiedCoverSources().subscribe((sources) => received.push(sources));
      httpMock.expectOne(url).flush('Forbidden', {status: 403, statusText: 'Forbidden'});

      expect(received).toEqual([[]]);
    });
  });
});
