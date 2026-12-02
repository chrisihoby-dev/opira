import {TestBed} from '@angular/core/testing';
import {provideHttpClient} from '@angular/common/http';
import {HttpTestingController, provideHttpClientTesting} from '@angular/common/http/testing';
import {BookErrorsService} from './book-errors.service';
import {environment} from '../../environments/environment';
import {AiFixFailureResponse, BookErrorRequest} from './dtos/book-errors/book-errors.dto';

describe('BookErrorsService', () => {
  let service: BookErrorsService;
  let httpMock: HttpTestingController;
  const url = `${environment.apiBaseUrl}/books/errors/ai-fix`;
  const payload: BookErrorRequest = {id: 'book-1', errors: ['Description should be provided']};

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [BookErrorsService, provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(BookErrorsService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('should POST the request and emit the proposed fix on success', () => {
    const success = {fixedBook: {id: 'book-1', description: 'Filled in.'}};
    let received: unknown;

    service.fixBookErrors(payload).subscribe((res) => (received = res));

    const req = httpMock.expectOne(url);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual(payload);
    req.flush(success);

    expect(received).toEqual(success);
  });

  it.each([400, 404, 422, 429, 500])('should emit the failure body via next for HTTP %i', (status) => {
    const failure: AiFixFailureResponse = {failureType: 'SOME_ERROR', error: 'Something went wrong'};
    let received: unknown;
    let errored = false;

    service.fixBookErrors(payload).subscribe({
      next: (res) => (received = res),
      error: () => (errored = true),
    });

    httpMock.expectOne(url).flush(failure, {status, statusText: 'error'});

    expect(errored).toBe(false);
    expect(received).toEqual(failure);
  });

  it('should keep other HTTP errors on the error channel', () => {
    let status: number | undefined;

    service.fixBookErrors(payload).subscribe({error: (err) => (status = err.status)});

    httpMock.expectOne(url).flush({}, {status: 403, statusText: 'Forbidden'});

    expect(status).toBe(403);
  });
});
