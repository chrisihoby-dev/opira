import {TestBed} from '@angular/core/testing';
import {THEME_STORAGE_KEY, ThemeService} from './theme.service';

const shown = () => document.documentElement.dataset['theme'];

describe('ThemeService', () => {
  beforeEach(() => {
    localStorage.clear();
    delete document.documentElement.dataset['theme'];
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    localStorage.clear();
    delete document.documentElement.dataset['theme'];
  });

  it('follows the computer when nothing was chosen', () => {
    expect(TestBed.inject(ThemeService).choice()).toBe('system');
    expect(shown()).toBeUndefined();
  });

  it.each(['light', 'dark'] as const)('shows %s and remembers it', (choice) => {
    const service = TestBed.inject(ThemeService);

    service.choose(choice);

    expect(service.choice()).toBe(choice);
    expect(shown()).toBe(choice);
    expect(localStorage.getItem(THEME_STORAGE_KEY)).toBe(choice);
  });

  it('starts with the choice of the last visit', () => {
    localStorage.setItem(THEME_STORAGE_KEY, 'dark');

    expect(TestBed.inject(ThemeService).choice()).toBe('dark');
    expect(shown()).toBe('dark');
  });

  it('goes back to the computer\'s theme and forgets the choice', () => {
    const service = TestBed.inject(ThemeService);
    service.choose('dark');

    service.choose('system');

    expect(shown()).toBeUndefined();
    expect(localStorage.getItem(THEME_STORAGE_KEY)).toBeNull();
  });

  it('ignores a stored value it does not know', () => {
    localStorage.setItem(THEME_STORAGE_KEY, 'purple');

    expect(TestBed.inject(ThemeService).choice()).toBe('system');
    expect(shown()).toBeUndefined();
  });

  it('still changes the page when the browser blocks storage', () => {
    const blocked = () => {
      throw new DOMException('blocked', 'SecurityError');
    };
    vi.stubGlobal('localStorage', {getItem: blocked, setItem: blocked, removeItem: blocked});
    const service = TestBed.inject(ThemeService);

    service.choose('dark');

    expect(service.choice()).toBe('dark');
    expect(shown()).toBe('dark');
  });
});
