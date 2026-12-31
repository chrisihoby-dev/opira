import {ChangeDetectionStrategy, Component, computed, inject, linkedSignal, output, signal} from '@angular/core';
import {DatePipe} from '@angular/common';
import {RouterLink} from '@angular/router';
import {rxResource} from '@angular/core/rxjs-interop';
import {finalize} from 'rxjs/operators';
import {EmailConflictDto, ProfileRepairResponse} from '../../services/dtos/users/profile-repair.dto';
import {UsersService} from '../../services/users.service';

const NOT_REPAIRED = 'The repair did not run. Check your connection, then try again.';

/** Lets an admin start the repair of the profiles, which also runs every minute, and shows whom it cannot repair. */
@Component({
  selector: 'app-profile-repair',
  standalone: true,
  imports: [DatePipe, RouterLink],
  templateUrl: './profile-repair.component.html',
  styleUrls: ['./profile-repair.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ProfileRepairComponent {
  private readonly usersService = inject(UsersService);

  /** Profiles were stored: a list of users on the same page is out of date. */
  readonly profilesChanged = output<void>();

  readonly conflictsResource = rxResource({stream: () => this.usersService.getEmailConflicts()});

  /** What the server last gave: the stored list, then the one each repair answers with. */
  readonly conflicts = linkedSignal<EmailConflictDto[]>(() =>
    this.conflictsResource.hasValue() ? this.conflictsResource.value() : [],
  );
  readonly listFailed = computed(() => !!this.conflictsResource.error() && !this.result());

  readonly running = signal(false);
  readonly result = signal<ProfileRepairResponse | null>(null);
  readonly error = signal('');

  repair(): void {
    this.running.set(true);
    this.error.set('');
    this.usersService
      .repairProfiles()
      .pipe(finalize(() => this.running.set(false)))
      .subscribe({
        next: (response) => {
          if ('repaired' in response) {
            this.showResult(response);
          } else {
            this.showError(response.errorMessages?.[0]);
          }
        },
        error: () => this.showError(),
      });
  }

  private showResult(response: ProfileRepairResponse): void {
    this.result.set(response);
    this.conflicts.set(response.conflicts);
    if (response.repaired > 0) this.profilesChanged.emit();
  }

  private showError(message = NOT_REPAIRED): void {
    this.result.set(null);
    this.error.set(message);
  }
}
