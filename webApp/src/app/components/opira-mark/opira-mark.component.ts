import {ChangeDetectionStrategy, Component} from '@angular/core';

/**
 * The Opira mark, in the colours of the current theme (`--logo-ring`, `--logo-core`). Always decorative: the name or a
 * label stands next to it. `public/favicon.svg` is the same drawing.
 */
@Component({
  selector: 'app-opira-mark',
  standalone: true,
  template: `
    <svg viewBox="0 0 64 64" aria-hidden="true" focusable="false">
      <rect class="ring" x="8" y="8" width="48" height="48" rx="14" />
      <rect class="core" x="20" y="20" width="24" height="24" rx="7" />
    </svg>
  `,
  styles: `
    :host {
      display: inline-flex;
      width: 32px;
      height: 32px;
    }
    svg {
      width: 100%;
      height: 100%;
    }
    .ring {
      fill: none;
      stroke: var(--logo-ring);
      stroke-width: 8;
    }
    .core {
      fill: var(--logo-core);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class OpiraMarkComponent {}
