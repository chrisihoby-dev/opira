import {TestBed} from '@angular/core/testing';
import {provideHttpClient} from '@angular/common/http';
import {HttpTestingController, provideHttpClientTesting} from '@angular/common/http/testing';
import {UsersService} from './users.service';
import {environment} from '../../environments/environment';

describe('UsersService, repair of the profiles', () => {
  let service: UsersService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({providers: [provideHttpClient(), provideHttpClientTesting()]});
    service = TestBed.inject(UsersService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('starts a repair and gives what it did', () => {
    const next = vi.fn();
    service.repairProfiles().subscribe(next);

    http.expectOne({method: 'POST', url: `${environment.apiBaseUrl}/admin/users/repair`}).flush({repaired: 1, failed: 0, conflicts: []});

    expect(next).toHaveBeenCalledWith({repaired: 1, failed: 0, conflicts: []});
  });

  it("gives the server's own message when the repair could not run", () => {
    const next = vi.fn();
    service.repairProfiles().subscribe(next);
    const error = {code: 503, errorMessages: ['Try again later.']};

    http.expectOne(`${environment.apiBaseUrl}/admin/users/repair`).flush(error, {status: 503, statusText: 'Service Unavailable'});

    expect(next).toHaveBeenCalledWith(error);
  });

  it('reads the conflicts, and fails when they do not come: an empty list would hide them', () => {
    const next = vi.fn();
    const error = vi.fn();
    service.getEmailConflicts().subscribe({next, error});

    http
      .expectOne({method: 'GET', url: `${environment.apiBaseUrl}/admin/users/conflicts`})
      .flush({code: 403, errorMessages: ['Forbidden']}, {status: 403, statusText: 'Forbidden'});

    expect(next).not.toHaveBeenCalled();
    expect(error).toHaveBeenCalledTimes(1);
  });
});
