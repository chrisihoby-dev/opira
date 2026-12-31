import {TestBed} from '@angular/core/testing';
import {provideRouter} from '@angular/router';
import {Observable, of, Subject, throwError} from 'rxjs';
import {ProfileRepairComponent} from './profile-repair.component';
import {UsersService} from '../../services/users.service';
import {EmailConflictDto, ProfileRepairResponse} from '../../services/dtos/users/profile-repair.dto';
import {ApiError} from '../../services/dtos/common/api-response.dto';

describe('ProfileRepairComponent', () => {
  const conflict: EmailConflictDto = {
    userId: 'google-1',
    email: 'alex@mail.example',
    heldByUserId: 'reader-1',
    heldByUsername: 'alex',
    holderHasAccount: true,
    since: '2026-12-31T12:00:00Z',
  };
  const nothing: ProfileRepairResponse = {repaired: 0, failed: 0, conflicts: []};

  async function setup(
    repairProfiles: () => Observable<ProfileRepairResponse | ApiError>,
    getEmailConflicts: () => Observable<EmailConflictDto[]> = () => of([]),
  ) {
    const repair = vi.fn(repairProfiles);
    TestBed.configureTestingModule({
      providers: [provideRouter([]), {provide: UsersService, useValue: {repairProfiles: repair, getEmailConflicts}}],
    });
    const fixture = TestBed.createComponent(ProfileRepairComponent);
    const changed = vi.fn();
    fixture.componentInstance.profilesChanged.subscribe(changed);
    const settle = async () => {
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
    };
    await settle();
    const element = fixture.nativeElement as HTMLElement;
    const button = element.querySelector('button')!;
    const start = async () => {
      button.click();
      await settle();
    };
    const textOf = (selector: string) => element.querySelector(selector)?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
    return {element, button, repair, changed, settle, start, textOf};
  }

  it('repairs nothing until the admin asks', async () => {
    const {repair, element, textOf} = await setup(() => of(nothing));

    expect(repair).not.toHaveBeenCalled();
    expect(textOf('[role="status"]')).toBe('');
    expect(element.querySelector('li')).toBeNull();
  });

  it.each([
    [nothing, 'Nothing to repair.', 0],
    [{...nothing, conflicts: [conflict]}, 'Nothing else to repair.', 0],
    [{...nothing, repaired: 1}, '1 profile repaired.', 1],
    [{...nothing, repaired: 3, failed: 2}, '3 profiles repaired. 2 could not be saved: the next repair tries again.', 1],
    [{...nothing, failed: 1}, '0 profiles repaired. 1 could not be saved: the next repair tries again.', 0],
  ])('says what the repair did: %o', async (response, text, listChanges) => {
    const {start, textOf, changed} = await setup(() => of(response));

    await start();

    expect(textOf('[role="status"]')).toBe(text);
    expect(changed).toHaveBeenCalledTimes(listChanges);
  });

  it('starts one repair at a time', async () => {
    const answer = new Subject<ProfileRepairResponse>();
    const {start, button, repair, settle} = await setup(() => answer);

    await start();
    expect(button.disabled).toBe(true);
    await start();
    expect(repair).toHaveBeenCalledTimes(1);

    answer.next(nothing);
    answer.complete();
    await settle();
    expect(button.disabled).toBe(false);
  });

  it.each([
    ['the server says why', () => of({code: 503, errorMessages: ['Try again later.']}), 'Try again later.'],
    ['the server cannot be reached', () => throwError(() => new Error('offline')), 'The repair did not run. Check your connection, then try again.'],
  ])('never reads a failure as a repair: %s', async (_case, answer, text) => {
    const {start, textOf, changed, button} = await setup(answer);

    await start();

    expect(textOf('[role="alert"]')).toBe(text);
    expect(textOf('[role="status"]')).toBe('');
    expect(changed).not.toHaveBeenCalled();
    expect(button.disabled).toBe(false);
  });

  it('shows who waits for a decision, with the profile to change', async () => {
    const {element, textOf} = await setup(() => of(nothing), () => of([conflict]));

    expect(textOf('li')).toContain('alex@mail.example');
    expect(textOf('li')).toContain('Change the email of that profile, and the next repair stores this user.');
    expect(element.querySelector('li a')?.getAttribute('href')).toBe('/users/reader-1/edit');
  });

  it('offers no profile to change when its account is gone: the auth server would refuse the change', async () => {
    const {element, textOf} = await setup(() => of(nothing), () => of([{...conflict, holderHasAccount: false}]));

    expect(textOf('li')).toContain('nobody can sign in to it any more');
    expect(element.querySelector('li a')).toBeNull();
  });

  it('replaces the list with the one of the repair', async () => {
    const {element, start} = await setup(() => of(nothing), () => of([conflict]));
    expect(element.querySelectorAll('li')).toHaveLength(1);

    await start();

    expect(element.querySelectorAll('li')).toHaveLength(0);
  });

  it('says when the list cannot be loaded, until a repair gives it', async () => {
    const {element, start, textOf} = await setup(() => of({...nothing, conflicts: [conflict]}), () => throwError(() => new Error('offline')));
    expect(textOf('[role="alert"]')).toBe('The users waiting for a decision cannot be loaded.');

    await start();

    expect(element.querySelector('[role="alert"]')).toBeNull();
    expect(element.querySelectorAll('li')).toHaveLength(1);
  });
});
