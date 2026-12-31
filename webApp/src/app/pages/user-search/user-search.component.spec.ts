import {TestBed} from '@angular/core/testing';
import {ActivatedRoute, provideRouter} from '@angular/router';
import {Observable, of, throwError} from 'rxjs';
import {UserSearchComponent} from './user-search.component';
import {UsersService} from '../../services/users.service';
import {UserDto} from '../../services/dtos/users/user.dto';
import {ProfileRepairResponse} from '../../services/dtos/users/profile-repair.dto';

describe('UserSearchComponent', () => {
  const mara: UserDto = {
    userId: 'u-1',
    username: 'librarian',
    firstName: 'Mara',
    name: 'Lindqvist',
    email: 'mara@example.org',
    emailVerified: true,
    createdAt: '2026-12-01T08:00:00Z',
  };

  const oneRepaired: ProfileRepairResponse = {repaired: 1, failed: 0, conflicts: []};

  async function setup(items: UserDto[], searchUsers?: () => Observable<unknown>) {
    const page = {items, currentPage: 0, pageSize: 10, totalCount: items.length, totalPages: 1, hasNext: false, hasPrevious: false};
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {provide: ActivatedRoute, useValue: {queryParams: of({})}},
        {
          provide: UsersService,
          useValue: {
            searchUsers: searchUsers ?? (() => of(page)),
            getEmailConflicts: () => of([]),
            repairProfiles: () => of(oneRepaired),
          },
        },
      ],
    });
    const fixture = TestBed.createComponent(UserSearchComponent);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  const cellsOf = (element: HTMLElement) => Array.from(element.querySelectorAll<HTMLElement>('tbody tr:first-child td'));

  it('names the column of each fact, for the cards the table becomes on a phone', async () => {
    const element = await setup([mara]);

    const columns = Array.from(element.querySelectorAll('thead th')).map((th) => th.textContent?.trim());
    const cells = cellsOf(element);
    expect(columns).toEqual(['Username', 'Full Name', 'Email', 'Verified', 'Created At', 'Actions']);
    expect(cells.map((td) => td.dataset['label'])).toEqual([undefined, ...columns.slice(1, -1), undefined]);
    expect(cells[0].classList).toContain('row-title');
    expect(cells[5].classList).toContain('row-action');
  });

  it('keeps the roles of a table, which a browser drops with its layout', async () => {
    const element = await setup([mara]);

    const roles = (selector: string) => new Set(Array.from(element.querySelectorAll(selector)).map((e) => e.getAttribute('role')));
    expect(roles('table')).toEqual(new Set(['table']));
    expect(roles('thead, tbody')).toEqual(new Set(['rowgroup']));
    expect(roles('tr')).toEqual(new Set(['row']));
    expect(roles('th')).toEqual(new Set(['columnheader']));
    expect(roles('td')).toEqual(new Set(['cell']));
  });

  it('links each user to their own edit page', async () => {
    const link = (await setup([mara])).querySelector('a[aria-label="Edit librarian"]');

    expect(link?.getAttribute('href')).toBe('/users/u-1/edit');
  });

  it('shows a dash for a user without a name', async () => {
    const cells = cellsOf(await setup([{...mara, firstName: undefined, name: undefined}]));

    expect(cells[1].textContent?.trim()).toBe('—');
  });

  it('reads the list again once a repair has stored a profile', async () => {
    const search = vi.fn(() => throwError(() => new Error('offline')));
    const element = await setup([], search);
    expect(search).toHaveBeenCalledTimes(1);

    element.querySelector<HTMLButtonElement>('app-profile-repair button')!.click();
    TestBed.tick();

    expect(search).toHaveBeenCalledTimes(2);
  });

  describe.each([
    ['the server cannot be reached', () => throwError(() => new Error('offline'))],
    ['the server answers with an error', () => of({message: 'Search failed', cause: 'database'})],
  ])('when the list does not come: %s', (_case, answer) => {
    it('says so, never that there is nothing, and tries again', async () => {
      const search = vi.fn(answer);
      const element = await setup([], search);
      expect(element.querySelector('[role="alert"]')?.textContent).toContain('The users cannot be loaded');
      expect(element.querySelector('table')).toBeNull();
      expect(element.textContent).not.toMatch(/no users/i);

      element.querySelector<HTMLButtonElement>('app-load-failed button')!.click();
      TestBed.tick();
      expect(search).toHaveBeenCalledTimes(2);
    });
  });
});
