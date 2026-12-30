import {ChangeDetectionStrategy, Component, computed, DestroyRef, inject, linkedSignal, signal,} from '@angular/core';
import {CommonModule, Location} from '@angular/common';
import {ActivatedRoute} from '@angular/router';
import {of} from 'rxjs';
import {finalize} from 'rxjs/operators';
import {disabled, email, form, FormField, FormRoot, required} from '@angular/forms/signals';
import {UsersService} from '../../services/users.service';
import {SupabaseService} from '../../services/supabase.service';
import {ApiError, ApiFieldError} from '../../services/dtos/common/api-response.dto';
import {AdminUpdateUserPayload, UpdateProfilePayload, UserDto,} from '../../services/dtos/users/user.dto';
import {rxResource, takeUntilDestroyed, toSignal} from '@angular/core/rxjs-interop';
import {toSafePictureUrl, validateRasterImageFile} from '../../utils/security.utils';
import {environment} from '../../../environments/environment';

/** The keys of the API's field errors that the page shows next to a field. */
const FIELDS_WITH_ERRORS = ['USERNAME', 'EMAIL', 'FIRSTNAME', 'LASTNAME', 'NAME', 'PHONE_NUMBER', 'ADDRESS'];

@Component({
  selector: 'app-user-edit',
  standalone: true,
  imports: [CommonModule, FormField, FormRoot],
  templateUrl: './user-edit.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['./user-edit.component.css'],
})
export class UserEditComponent {
  private readonly route = inject(ActivatedRoute);
  private readonly location = inject(Location);
  private readonly usersService = inject(UsersService);
  private readonly supabase = inject(SupabaseService);
  private readonly destroyRef = inject(DestroyRef);

  // targetUserId signal derived from route parameter map
  private readonly paramsSignal = toSignal(this.route.paramMap);
  readonly targetUserId = computed(() => this.paramsSignal()?.get('id'));

  /**
   * Whose profile the page shows. The session changes for the same user too (each time it is renewed, and after a
   * save): the profile must not load again then, because that would empty the page and undo what is being typed.
   */
  private readonly shownUser = computed(
    () => {
      const session = this.supabase.session();
      if (session === undefined) return null;
      return {
        targetId: this.targetUserId(),
        email: this.supabase.user()?.email,
      };
    },
    {equal: (a, b) => a === b || (!!a && !!b && a.targetId === b.targetId && a.email === b.email)},
  );

  // Declarative rxResource to load the user profile
  readonly userResource = rxResource({
    params: () => this.shownUser(),
    stream: (param) => {
      if (!param.params) return of(null);
      const {targetId, email} = param.params;
      if (targetId) {
        return this.usersService.getUserById(targetId);
      } else {
        if (!email) return of(null);
        return this.usersService.getUserByEmail(email);
      }
    },
  });

  // UI state derived from the resource
  readonly loading = computed(() => this.userResource.isLoading());
  readonly currentUserDto = computed(() => {
    const val = this.userResource.value();
    if (!val || (val && typeof val === 'object' && 'code' in val)) return null;
    return val as UserDto;
  });

  readonly userDisplayName = computed(() => {
    const user = this.currentUserDto();
    if (!user) return 'User Profile';
    const fullName = [user.firstName, user.name].filter(Boolean).join(' ').trim();
    return fullName.length > 0 ? fullName : user.username || 'User Profile';
  });

  // Profile image URL initialized and reset by linkedSignal
  readonly profileImageUrl = linkedSignal<string | null>(() =>
    toSafePictureUrl(this.currentUserDto()?.picture, environment.supabaseUrl),
  );

  // Writable Signal representing the form data model, linked to the loaded user profile
  readonly userModel = linkedSignal(() => {
    const user = this.currentUserDto();
    return {
      username: user?.username || '',
      email: user?.email || '',
      firstName: user?.firstName || '',
      lastName: user?.name || '', // Map name to lastName
      phoneNumber: user?.phoneNumber || '',
      address: user?.address || '',
      roles: user?.roles || [],
    };
  });

  // Signal Form definition
  readonly userForm = form(this.userModel, (fields) => {
    required(fields.username, {message: 'Username is required.'});
    required(fields.email, {message: 'Email is required.'});
    email(fields.email, {message: 'Please enter a valid email address.'});

    disabled(fields.roles, {
      when: () => !this.isAdmin,
    });
    // The book API ignores the email of a user's own profile: only an admin moves an account to another address.
    disabled(fields.email, {
      when: () => !this.isEditingOtherUser(),
    });
  });

  // UI state variables
  readonly submitted = signal(false);
  readonly saving = signal(false);
  readonly successMessage = signal('');
  readonly errorMessage = signal('');
  readonly fieldErrors = signal<Record<string, string[]>>({});

  selectedImageFile: File | null = null;

  // Roles available for admin assignment
  readonly availableRoles = ['user', 'admin'];

  // State
  get isAdmin(): boolean {
    return this.supabase.isAdmin();
  }

  // Determine if the current view is for editing *another* user (requires admin endpoint)
  readonly isEditingOtherUser = computed(() => {
    const loggedInId = this.supabase.user()?.id;
    const targetId = this.targetUserId();
    return !!targetId && targetId !== loggedInId;
  });

  /** The role on one's own profile comes from the session, as in the menu; another user's comes with their record. */
  readonly showsAdmin = computed(() =>
    this.isEditingOtherUser() ? !!this.currentUserDto()?.roles?.includes('admin') : this.supabase.isAdmin(),
  );

  onRoleToggle(role: string, event: Event): void {
    const isChecked = (event.target as HTMLInputElement).checked;
    const currentRoles = this.userModel().roles;
    let newRoles = [...currentRoles];

    if (isChecked && !newRoles.includes(role)) {
      newRoles.push(role);
    } else if (!isChecked) {
      newRoles = newRoles.filter((r) => r !== role);
    }

    this.userModel.update((model) => ({...model, roles: newRoles}));
  }

  isRoleSelected(role: string): boolean {
    return this.userModel().roles.includes(role);
  }

  onImageSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    if (!file) {
      return;
    }
    const validation = validateRasterImageFile(file, 2 * 1024 * 1024, '2 MB');
    if (!validation.valid) {
      this.errorMessage.set(validation.error ?? 'Invalid profile image.');
      this.selectedImageFile = null;
      input.value = '';
      return;
    }
    this.errorMessage.set('');
    this.selectedImageFile = file;
    const reader = new FileReader();
    reader.onload = (e) => {
      this.profileImageUrl.set(e.target?.result as string);
    };
    reader.readAsDataURL(file);
  }

  async onSubmit(): Promise<void> {
    this.submitted.set(true);

    if (this.userForm().invalid()) {
      return;
    }

    this.saving.set(true);
    this.successMessage.set('');
    this.errorMessage.set('');
    this.fieldErrors.set({});

    const currentUser = this.currentUserDto();
    let pictureUrl = currentUser?.picture;

    // Handle Image Upload First
    if (this.selectedImageFile && currentUser?.userId) {
      try {
        pictureUrl = await this.supabase.uploadProfileImage(
          currentUser.userId,
          this.selectedImageFile,
        );
        pictureUrl = `${pictureUrl}?t=${new Date().getTime()}`;
      } catch (error: unknown) {
        const msg =
          error && typeof error === 'object' && 'message' in error
            ? String((error as { message: unknown }).message)
            : 'Unknown error';
        this.errorMessage.set('Failed to upload profile image: ' + msg);
        this.saving.set(false);
        return;
      }
    }

    const formVal = this.userModel();
    const targetId = this.targetUserId();

    if (this.isAdmin && this.isEditingOtherUser() && targetId) {
      // Admin updating another user
      const payload: AdminUpdateUserPayload = {
        username: formVal.username,
        email: formVal.email,
        firstName: formVal.firstName,
        lastName: formVal.lastName,
        phoneNumber: formVal.phoneNumber,
        address: formVal.address,
        roles: formVal.roles,
        picture: pictureUrl,
      };

      this.usersService
        .adminUpdateUser(targetId, payload)
        .pipe(
          takeUntilDestroyed(this.destroyRef),
          finalize(() => this.saving.set(false)),
        )
        .subscribe({
          next: (res) => this.handleUpdateResponse(res),
          error: (err) => {
            console.error('Error in adminUpdateUser:', err);
            this.errorMessage.set('Failed to update user.');
          },
        });
    } else {
      // Normal user (or admin) updating their OWN profile
      const payload: UpdateProfilePayload = {
        username: formVal.username,
        firstName: formVal.firstName,
        lastName: formVal.lastName,
        phoneNumber: formVal.phoneNumber,
        address: formVal.address,
        picture: pictureUrl,
      };

      this.usersService
        .updateUserProfile(payload)
        .pipe(
          takeUntilDestroyed(this.destroyRef),
          finalize(() => this.saving.set(false)),
        )
        .subscribe({
          next: (res) => this.handleUpdateResponse(res),
          error: (err) => {
            console.error('Error in updateUserProfile:', err);
            this.errorMessage.set('Failed to update profile.');
          },
        });
    }
  }

  private handleUpdateResponse(res: UserDto | ApiFieldError | ApiError): void {
    if (!res) {
      this.errorMessage.set('No response received from the server.');
      return;
    }

    if ('code' in res && res.code) {
      if (res.code === 400 && 'fieldErrors' in res) {
        const {fieldErrors, errorMessages} = res as ApiFieldError;
        this.fieldErrors.set(fieldErrors);
        // What no field shows (the user is gone, the save failed) goes to the banner: a refusal is never silent.
        const shown = new Set(FIELDS_WITH_ERRORS.flatMap((field) => fieldErrors[field] ?? []));
        this.errorMessage.set(errorMessages.filter((message) => !shown.has(message)).join(', '));
      } else {
        const apiErr = res as ApiError;
        this.errorMessage.set(apiErr.errorMessages?.join(', ') || 'Update failed.');
      }
      return;
    }

    this.successMessage.set('User information updated successfully.');
    const userDto = res as UserDto;
    if (!this.isEditingOtherUser()) {
      this.usersService.setCurrentUserProfile(userDto);
      void this.supabase
        .updateUserMetadata({
          avatar_url: userDto.picture,
          picture: userDto.picture,
          first_name: userDto.firstName,
          full_name: `${userDto.firstName ?? ''} ${userDto.name ?? ''}`.trim(),
          name: `${userDto.firstName ?? ''} ${userDto.name ?? ''}`.trim(),
          username: userDto.username,
        })
        .catch((e: unknown) => {
          console.warn('Could not sync user metadata to Supabase:', e);
        });
    }
    this.userResource.reload();
  }

  onCancel(): void {
    this.location.back();
  }
}
