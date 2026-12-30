import {booleanAttribute, ChangeDetectionStrategy, Component, computed, input} from '@angular/core';

/**
 * The Opira logo, in the colours of the current theme: an O that is also a page with its corner turned down. With
 * `named` the letters "pira" follow, in the colour of the text. Always decorative: the name or a label stands next to
 * it. `public/favicon.svg` is the same drawing.
 */
@Component({
  selector: 'app-opira-mark',
  standalone: true,
  template: `
    <svg [attr.viewBox]="named() ? '0 0 236 88' : '0 0 64 64'" aria-hidden="true" focusable="false">
      <g [attr.transform]="markPosition()">
        <path
          class="page"
          fill-rule="evenodd"
          d="M32 4H40L60 24V32A28 28 0 1 1 32 4ZM30.5 21.5A12 12 0 1 0 30.5 45.5A12 12 0 1 0 30.5 21.5Z"
        />
        <path class="fold" d="M40 4L60 24H46A6 6 0 0 1 40 18Z" />
      </g>
      @if (named()) {
        <path
          class="letters"
          d="M80.5 46A19.5 19.5 0 1 0 119.5 46A19.5 19.5 0 1 0 80.5 46M80.5 27.5V80M138 27.5V65.5M157 27.5V65.5M157 49C157 33 166 27 176 27.5M188 46A19.5 19.5 0 1 0 227 46A19.5 19.5 0 1 0 188 46M227 27.5V65.5"
        />
        <path class="dot" d="M130.5 9.5A7.5 7.5 0 1 0 145.5 9.5A7.5 7.5 0 1 0 130.5 9.5Z" />
      }
    </svg>
  `,
  styles: `
    :host {
      display: inline-flex;
      width: 32px;
      height: 32px;
    }
    :host([named]) {
      width: auto;
      aspect-ratio: 236 / 88;
    }
    svg {
      width: 100%;
      height: 100%;
    }
    .page {
      fill: var(--logo-page);
    }
    .fold {
      fill: var(--logo-fold);
    }
    .letters {
      fill: none;
      stroke: currentColor;
      stroke-width: 13;
      stroke-linecap: round;
    }
    .dot {
      fill: currentColor;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class OpiraMarkComponent {
  readonly named = input(false, {transform: booleanAttribute});

  /** The letters rise above the O and go below it. */
  protected readonly markPosition = computed(() => (this.named() ? 'translate(0 12)' : null));
}
