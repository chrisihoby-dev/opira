import {TestBed} from '@angular/core/testing';
import {ActivatedRoute, convertToParamMap} from '@angular/router';
import {of} from 'rxjs';
import {UserEditComponent} from './user-edit.component';
import {SupabaseService} from '../../services/supabase.service';
import {UsersService} from '../../services/users.service';
import {UserDto} from '../../services/dtos/users/user.dto';

const READER: UserDto = {userId: 'reader-1', username: 'reader', email: 'reader@example.org', roles: ['user']};

describe('UserEditComponent', () => {
  const users = {
    getUserByEmail: vi.fn(() => of(READER)),
    getUserById: vi.fn(() => of(READER)),
    updateUserProfile: vi.fn(() => of(READER)),
    adminUpdateUser: vi.fn(() => of(READER)),
    setCurrentUserProfile: vi.fn(),
  };

  /** Opens the page as the signed-in user `me`, on their own profile or on the user `target`. */
  async function open(me: {id: string; email: string; admin: boolean}, target?: string) {
    vi.clearAllMocks();
    const supabase = {
      session: () => ({user: me}),
      user: () => me,
      isAdmin: () => me.admin,
      updateUserMetadata: vi.fn().mockResolvedValue({}),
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
    return {component: fixture.componentInstance, email: page.querySelector<HTMLInputElement>('#email'), page};
  }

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
});
