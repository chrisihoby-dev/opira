import {ChangeDetectionStrategy, Component, input, output} from '@angular/core';
import {CommonModule} from '@angular/common';

@Component({
  selector: 'app-paginator',
  standalone: true,
  imports: [CommonModule],
  templateUrl: './paginator.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['./paginator.component.css'],
})
export class PaginatorComponent {
  readonly currentPage = input<number>(0);
  readonly totalPages = input<number>(0);
  readonly totalCount = input<number>(0);
  readonly pageSize = input<number>(10);
  readonly pageSizeOptions = input<number[]>([5, 10, 20, 50]);
  readonly hasNext = input<boolean>(false);
  readonly hasPrevious = input<boolean>(false);
  readonly loading = input<boolean>(false);
  readonly showPageSize = input<boolean>(true);
  /** The list has one above and one below: a screen reader must hear which one this is. */
  readonly label = input<string>('Pages');

  readonly first = output<void>();
  readonly prev = output<void>();
  readonly next = output<void>();
  readonly last = output<void>();
  readonly pageSizeChange = output<number>();
  readonly goToPage = output<number>();

  onPageSizeChange(value: string | number): void {
    const newSize = typeof value === 'number' ? value : Number(value);
    if (!Number.isNaN(newSize) && newSize > 0) {
      this.pageSizeChange.emit(newSize);
    }
  }
}
