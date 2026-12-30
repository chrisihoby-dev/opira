import {ChangeDetectionStrategy, Component, input, output} from '@angular/core';

/** Stands in place of a list the server did not give, so that a failure never reads as an empty list. */
@Component({
  selector: 'app-load-failed',
  standalone: true,
  template: `
    <div class="load-failed" role="alert">
      <i class="pi pi-exclamation-triangle" aria-hidden="true"></i>
      <h2>{{ title() }}</h2>
      <p>Check your connection, then try again.</p>
      <button type="button" (click)="retry.emit()">Try again</button>
    </div>
  `,
  styleUrls: ['./load-failed.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LoadFailedComponent {
  readonly title = input('The catalog cannot be reached');
  readonly retry = output<void>();
}
