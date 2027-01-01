import {signal} from '@angular/core';
import {TestBed} from '@angular/core/testing';
import {ActivatedRoute, convertToParamMap} from '@angular/router';
import {NEVER, Observable, of, throwError} from 'rxjs';
import {UserEditComponent} from './user-edit.component';
import {SupabaseService} from '../../services/supabase.service';
import {UsersService} from '../../services/users.service';
import {UserDto} from '../../services/dtos/users/user.dto';
import {ApiError, ApiFieldError} from '../../services/dtos/common/api-response.dto';
import {environment} from '../../../environments/environment';

const READER: UserDto = {userId: 'reader-1', username: 'reader', email: 'reader@example.org', roles: ['user']};

const ME = {id: 'reader-1', email: READER.email, admin: false};
const ADMIN = {id: 'admin-1', email: 'admin@example.org', admin: true};

describe('UserEditComponent', () => {
  type Answer = Observable<UserDto | ApiFieldError | ApiError>;
  const users = {
    getUserById: vi.fn((): Observable<UserDto> => of(READER)),
    updateUserProfile: vi.fn((): Answer => of(READER)),
    adminUpdateUser: vi.fn((): Answer => of(READER)),
    setCurrentUserProfile: vi.fn(),
  };
  const account = {
    updateUserMetadata: vi.fn().mockResolvedValue({}),
    uploadProfileImage: vi.fn().mockResolvedValue('http://localhost/me.png'),
  };

  /** Opens the page as the signed-in user `me`, on their own profile or on the user `target`. */
  async function open(me: {id: string; email: string; admin: boolean}, target?: string) {
    vi.clearAllMocks();
    const session = signal({user: me});
    /** What the auth server does from time to time: the same user, in a new session, with their email of that moment. */
    const renewSession = (email = me.email) => session.set({user: {...me, email}});
    const supabase = {
      session,
      user: () => session().user,
      isAdmin: () => me.admin,
      ...account,
    };
    await TestBed.configureTestingModule({
      imports: [UserEditComponent],
      providers: [
        {provide: SupabaseService, useValue: supabase},
        {provide: UsersService, useValue: users},
        {provide: ActivatedRoute, useValue: {paramMap: of(convertToParamMap(target ? {id: target} : {}))}},
      ],
    }).compileComponents();
    const fixture = TestBed.createComponent(UserEditComponent);
    await fixture.whenStable();
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;
    const component = fixture.componentInstance;
    /** Sends the form, and gives the messages then on the page. */
    const save = async () => {
      await component.onSubmit();
      fixture.detectChanges();
      const texts = (selector: string) => Array.from(page.querySelectorAll(selector), (e) => e.textContent?.trim());
      return {banner: texts('.error-banner'), fields: texts('.error-text'), success: texts('.success-banner')};
    };
    return {component, fixture, renewSession, email: page.querySelector<HTMLInputElement>('#email'), page, save};
  }

  /** What choosing [file] in the file field does. */
  const choosing = (file: File) => ({target: {files: [file], value: file.name}}) as unknown as Event;

  // The auth server keeps an email in lower case and the book API as it was typed, so only the id finds the user.
  it("finds one's own profile by id, whatever its email looks like", async () => {
    users.getUserById.mockReturnValue(of({...READER, email: 'Reader@Example.org'}));
    const {email} = await open(ME);
    users.getUserById.mockReturnValue(of(READER));

    expect(users.getUserById).toHaveBeenCalledExactlyOnceWith(ME.id);
    expect(email?.value).toBe('Reader@Example.org');
  });

  it('shows a user their email but neither lets them change it nor sends it', async () => {
    const {component, email, page} = await open({id: 'reader-1', email: READER.email, admin: false});
    expect(email?.value).toBe(READER.email);
    expect(email?.disabled).toBe(true);
    expect(page.querySelector('#email-hint')).toBeTruthy();

    component.userModel.update((model) => ({...model, firstName: 'Ada'}));
    await component.onSubmit();

    expect(users.updateUserProfile).toHaveBeenCalledTimes(1);
    const [payload] = users.updateUserProfile.mock.calls[0] as unknown as [Record<string, unknown>];
    expect(payload['firstName']).toBe('Ada');
    expect(payload).not.toHaveProperty('email');
  });

  it('lets an admin change the email of another user', async () => {
    const {component, email, page} = await open({id: 'admin-1', email: 'admin@example.org', admin: true}, 'reader-1');
    expect(email?.disabled).toBe(false);
    expect(page.querySelector('#email-hint')).toBeNull();

    component.userModel.update((model) => ({...model, email: 'moved@example.org'}));
    await component.onSubmit();

    expect(users.adminUpdateUser).toHaveBeenCalledWith('reader-1', expect.objectContaining({email: 'moved@example.org'}));
  });

  it('shows a taken email next to the field', async () => {
    const {save} = await open(ADMIN, 'reader-1');
    const taken = 'Email already used';
    users.adminUpdateUser.mockReturnValueOnce(of({code: 400, errorMessages: [taken], fieldErrors: {EMAIL: [taken]}}));

    expect(await save()).toEqual({banner: [], fields: [taken], success: []});
  });

  it('ties an error to its field, so a screen reader says it with the field', async () => {
    const {page, save} = await open(ADMIN, 'reader-1');
    const phone = page.querySelector('#phoneNumber')!;
    const described = () => page.querySelector(`#${phone.getAttribute('aria-describedby')}`)?.textContent?.trim();
    expect([phone.getAttribute('aria-invalid'), described()]).toEqual(['false', '']);

    const wrong = 'Not a phone number';
    users.adminUpdateUser.mockReturnValueOnce(of({code: 400, errorMessages: [wrong], fieldErrors: {PHONE_NUMBER: [wrong]}}));
    await save();

    expect([phone.getAttribute('aria-invalid'), described()]).toEqual(['true', wrong]);
  });

  it.each([
    ['belongs to no field', {code: 400, errorMessages: ['The save failed'], fieldErrors: {}}],
    ['belongs to a field the page does not show', {code: 400, errorMessages: ['The save failed'], fieldErrors: {GENERIC: ['The save failed']}}],
    ['is not about the form', {code: 500, errorMessages: ['The save failed']}],
  ])('shows an error that %s in the banner', async (_name, refusal) => {
    const {component, save} = await open(ME);
    users.updateUserProfile.mockReturnValueOnce(of(refusal));

    expect(await save()).toEqual({banner: ['The save failed'], fields: [], success: []});
    expect(component.saving()).toBe(false);
    expect(users.setCurrentUserProfile).not.toHaveBeenCalled();
  });

  it('says so when the server cannot be reached, and lets the user try again', async () => {
    const {component, save} = await open(ME);
    vi.spyOn(console, 'error').mockImplementation(() => undefined);
    users.updateUserProfile.mockReturnValueOnce(throwError(() => new Error('offline')));

    expect(await save()).toMatchObject({banner: ['Failed to update profile.'], success: []});
    expect(component.saving()).toBe(false);
    expect(await save()).toMatchObject({banner: [], success: ['User information updated successfully.']});
  });

  it('sends nothing while the form is not valid', async () => {
    const {component, save} = await open(ME);
    component.userModel.update((model) => ({...model, username: ''}));

    expect(await save()).toMatchObject({fields: ['Username is required.']});
    expect(users.updateUserProfile).not.toHaveBeenCalled();
  });

  it('refreshes the session of a user who changed their own profile, but not of an admin who changed another', async () => {
    await (await open(ME)).save();
    expect(users.setCurrentUserProfile).toHaveBeenCalledWith(READER);
    expect(account.updateUserMetadata).toHaveBeenCalledWith(expect.objectContaining({username: 'reader'}));

    TestBed.resetTestingModule();
    await (await open(ADMIN, 'reader-1')).save();
    expect(users.adminUpdateUser).toHaveBeenCalledTimes(1);
    expect(users.setCurrentUserProfile).not.toHaveBeenCalled();
    expect(account.updateUserMetadata).not.toHaveBeenCalled();
  });

  it('shows the role of the session on one\'s own profile, as the menu does', async () => {
    // The stored record of this admin only says "user".
    const own = (await open(ADMIN)).page.querySelector('.role-pill');
    expect(own?.textContent).toBe('Admin');

    TestBed.resetTestingModule();
    const reader = (await open(ME)).page.querySelector('.role-pill');
    expect(reader?.textContent).toBe('Member');
  });

  it('shows the role of their record for another user, not the role of the admin who looks', async () => {
    const other = (await open(ADMIN, READER.userId)).page.querySelector('.role-pill');
    expect(other?.textContent).toBe('Member');
  });

  it('lets an admin, and nobody else, choose roles', async () => {
    expect((await open(ME)).page.querySelector('.roles-section')).toBeNull();

    TestBed.resetTestingModule();
    const {component, page, save} = await open(ADMIN, 'reader-1');
    expect(page.querySelector('.roles-section')).toBeTruthy();
    const tick = (role: string, checked: boolean) => component.onRoleToggle(role, {target: {checked}} as unknown as Event);
    tick('admin', true);
    tick('user', false);
    await save();

    expect(users.adminUpdateUser).toHaveBeenCalledWith('reader-1', expect.objectContaining({roles: ['admin']}));
  });

  it('uploads a chosen picture first, then saves its address', async () => {
    const {component, save} = await open(ME);
    const picture = new File(['png'], 'me.png', {type: 'image/png'});
    component.onImageSelected(choosing(picture));
    await save();

    expect(account.uploadProfileImage).toHaveBeenCalledWith('reader-1', picture);
    const [payload] = users.updateUserProfile.mock.calls[0] as unknown as [Record<string, unknown>];
    expect(payload['picture']).toMatch(/^http:\/\/localhost\/me\.png\?t=\d+$/);
  });

  it('saves nothing when the picture cannot be uploaded', async () => {
    const {component, save} = await open(ME);
    account.uploadProfileImage.mockRejectedValueOnce(new Error('too big'));
    component.onImageSelected(choosing(new File(['png'], 'me.png', {type: 'image/png'})));

    expect(await save()).toMatchObject({banner: ['Failed to upload profile image: too big']});
    expect(component.saving()).toBe(false);
    expect(users.updateUserProfile).not.toHaveBeenCalled();
  });

  it('shows a picture uploaded from the phone, whose saved address only works there', async () => {
    const path = '/storage/v1/object/public/images/profiles/reader-1.jpg?v=1';
    users.getUserById.mockReturnValue(of({...READER, picture: `http://10.0.2.2:4200${path}`}));
    const {page} = await open(ME);
    users.getUserById.mockReturnValue(of(READER));

    expect(page.querySelector<HTMLImageElement>('.avatar-image')?.src).toBe(environment.supabaseUrl + path);
  });

  it('shows the initial when the picture cannot be loaded', async () => {
    users.getUserById.mockReturnValue(of({...READER, picture: 'https://pictures.example/gone.png'}));
    const {fixture, page} = await open(ME);
    users.getUserById.mockReturnValue(of(READER));
    page.querySelector('.avatar-image')?.dispatchEvent(new Event('error'));
    fixture.detectChanges();

    expect(page.querySelector('.avatar-image')).toBeNull();
    expect(page.querySelector('.avatar-placeholder-large')?.textContent).toBe('R');
  });

  it('keeps the form on the page while it reads the saved profile again', async () => {
    const {page, save} = await open(ME);
    const form = page.querySelector('form');
    users.getUserById.mockReturnValueOnce(NEVER);

    expect(await save()).toMatchObject({success: ['User information updated successfully.']});
    expect(users.getUserById).toHaveBeenCalledTimes(2);
    expect(page.querySelector('form')).toBe(form);
  });

  it.each([
    ['the session is renewed', ME.email],
    ['an admin gives the account another email', 'moved@example.org'],
  ])('keeps what is being typed when %s', async (_name, emailOfNewSession) => {
    const {component, fixture, page, renewSession} = await open(ME);
    const form = page.querySelector('form');
    component.userModel.update((model) => ({...model, firstName: 'Ada'}));

    renewSession(emailOfNewSession);
    await fixture.whenStable();
    fixture.detectChanges();

    expect(users.getUserById).toHaveBeenCalledTimes(1);
    expect(page.querySelector('form')).toBe(form);
    expect(page.querySelector<HTMLInputElement>('#firstName')?.value).toBe('Ada');
  });

  it('refuses an SVG as a picture', async () => {
    const {component} = await open(ME);
    component.onImageSelected(choosing(new File(['<svg/>'], 'me.svg', {type: 'image/svg+xml'})));

    expect(component.errorMessage()).toContain('SVG is not allowed');
    expect(component.selectedImageFile).toBeNull();
  });
});
