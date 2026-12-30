import {DOCUMENT, inject, Injectable, signal} from '@angular/core';

/** What the reader can choose. `system` follows the computer, also when it changes. */
export type ThemeChoice = 'system' | 'light' | 'dark';

/** `public/theme.js` reads the same key before the first paint. */
export const THEME_STORAGE_KEY = 'opira-theme';

const isFixed = (value: string | null | undefined): value is 'light' | 'dark' => value === 'light' || value === 'dark';

/** The theme choice, remembered in this browser. The colours themselves follow `data-theme` in `styles.css`. */
@Injectable({providedIn: 'root'})
export class ThemeService {
  private readonly root = inject(DOCUMENT).documentElement;
  private readonly chosen = signal<ThemeChoice>(this.stored());

  readonly choice = this.chosen.asReadonly();

  constructor() {
    this.show(this.chosen());
  }

  choose(choice: ThemeChoice): void {
    this.chosen.set(choice);
    this.show(choice);
    try {
      if (choice === 'system') {
        localStorage.removeItem(THEME_STORAGE_KEY);
      } else {
        localStorage.setItem(THEME_STORAGE_KEY, choice);
      }
    } catch {
      // Storage is blocked: the choice lasts until the page is closed.
    }
  }

  private show(choice: ThemeChoice): void {
    if (choice === 'system') {
      delete this.root.dataset['theme'];
    } else {
      this.root.dataset['theme'] = choice;
    }
  }

  private stored(): ThemeChoice {
    try {
      const value = localStorage.getItem(THEME_STORAGE_KEY);
      return isFixed(value) ? value : 'system';
    } catch {
      return 'system';
    }
  }
}
