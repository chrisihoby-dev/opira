import {ChangeDetectionStrategy, Component, computed, inject, linkedSignal} from '@angular/core';
import {CommonModule} from '@angular/common';
import {ActivatedRoute, Router, RouterLink} from '@angular/router';
import {LoadFailedComponent} from '../../components/load-failed/load-failed.component';
import {PaginatorComponent} from '../../components/paginator/paginator.component';
import {ProfileRepairComponent} from '../../components/profile-repair/profile-repair.component';
import {UsersService} from '../../services/users.service';
import {UserDto} from '../../services/dtos/users/user.dto';
import {UserSearchErrorDto} from '../../services/dtos/users/user-search.dto';
import {rxResource, toSignal} from '@angular/core/rxjs-interop';

@Component({
  selector: 'app-user-search',
  standalone: true,
  imports: [CommonModule, RouterLink, LoadFailedComponent, PaginatorComponent, ProfileRepairComponent],
  templateUrl: './user-search.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['./user-search.component.css', '../../styles/stacked-table.css'],
})
export class UserSearchComponent {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly usersService = inject(UsersService);

  // Router query params as signal
  private readonly queryParamsSignal = toSignal(this.route.queryParams);

  // Derived search criteria from query params
  readonly qParam = computed(() => this.queryParamsSignal()?.['q']?.toString() || '');

  readonly pageParam = computed(() => {
    const p = Number(this.queryParamsSignal()?.['page']);
    return Number.isFinite(p) && p >= 0 ? p : 0;
  });

  readonly pageSizeParam = computed(() => {
    const s = Number(this.queryParamsSignal()?.['pageSize']);
    return Number.isFinite(s) && s > 0 ? s : 10;
  });

  // Local writable search term reset when query param changes
  readonly searchTerm = linkedSignal(() => this.qParam());

  // Declarative rxResource triggered by criteria signals
  readonly usersResource = rxResource({
    params: () => ({
      q: this.qParam(),
      page: this.pageParam(),
      pageSize: this.pageSizeParam(),
    }),
    stream: (param) => {
      const q = param.params.q.trim();
      return this.usersService.searchUsers(q, param.params.page, param.params.pageSize);
    },
  });

  private readonly response = computed(() => {
    // Reading the value of a request that failed throws: `hasValue` is asked first.
    const val = this.usersResource.hasValue() ? this.usersResource.value() : null;
    return val && !this.isUserSearchError(val) ? val : null;
  });

  /** The server did not answer, or answered with an error: never shown as "no users". */
  readonly failed = computed(() => !this.usersResource.isLoading() && !this.response());
  readonly items = computed<UserDto[]>(() => this.response()?.items ?? []);
  readonly totalPages = computed(() => this.response()?.totalPages ?? 0);
  readonly totalCount = computed(() => this.response()?.totalCount ?? 0);
  readonly hasNext = computed(() => this.response()?.hasNext ?? false);
  readonly hasPrevious = computed(() => this.response()?.hasPrevious ?? false);

  submitSearch(): void {
    this.navigateWithState(0, this.pageSizeParam(), this.searchTerm());
  }

  nextPage(): void {
    if (this.hasNext() && !this.usersResource.isLoading()) {
      this.navigateWithState(this.pageParam() + 1, this.pageSizeParam(), this.searchTerm());
    }
  }

  prevPage(): void {
    if (this.hasPrevious() && !this.usersResource.isLoading()) {
      this.navigateWithState(this.pageParam() - 1, this.pageSizeParam(), this.searchTerm());
    }
  }

  firstPage(): void {
    if (this.pageParam() !== 0 && !this.usersResource.isLoading()) {
      this.navigateWithState(0, this.pageSizeParam(), this.searchTerm());
    }
  }

  lastPage(): void {
    const total = this.totalPages();
    if (total > 0 && !this.usersResource.isLoading()) {
      this.navigateWithState(total - 1, this.pageSizeParam(), this.searchTerm());
    }
  }

  onPageSizeChange(size: string | number): void {
    const newSize = typeof size === 'number' ? size : Number(size);
    if (!Number.isNaN(newSize) && newSize > 0 && newSize !== this.pageSizeParam()) {
      this.navigateWithState(0, newSize, this.searchTerm());
    }
  }

  private isUserSearchError(res: unknown): res is UserSearchErrorDto {
    return !!res && typeof res === 'object' && 'message' in res && 'cause' in res;
  }

  private navigateWithState(page: number, pageSize: number, q: string): void {
    this.router.navigate([], {
      relativeTo: this.route,
      queryParams: {
        q: q || null,
        page,
        pageSize,
      },
      queryParamsHandling: 'merge',
    });
  }
}
