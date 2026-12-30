import {
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  HostListener,
  inject,
  signal,
  Signal,
  viewChild,
} from '@angular/core';
import {CommonModule} from '@angular/common';
import {NavigationEnd, Router, RouterLink, RouterOutlet} from '@angular/router';
import {takeUntilDestroyed, toObservable, toSignal} from '@angular/core/rxjs-interop';
import {distinctUntilChanged, filter, map, skip, startWith} from 'rxjs/operators';
import {OpiraMarkComponent} from './components/opira-mark/opira-mark.component';
import {SupabaseService} from './services/supabase.service';
import {ThemeChoice, ThemeService} from './services/theme.service';
import {AuthenticationService} from './services/authentication.service';
import {UsersService} from './services/users.service';
import {toSafePictureUrl} from './utils/security.utils';
import {environment} from '../environments/environment';

const THEME_OPTIONS: readonly {choice: ThemeChoice; label: string; icon: string}[] = [
  {choice: 'system', label: 'System', icon: 'pi-desktop'},
  {choice: 'light', label: 'Light', icon: 'pi-sun'},
  {choice: 'dark', label: 'Dark', icon: 'pi-moon'},
];

@Component({
  selector: 'app-root',
  imports: [CommonModule, RouterOutlet, RouterLink, OpiraMarkComponent],
  standalone: true,
  template: `
    <div class="app-shell" [class.admin]="isAdmin()">
      @if (showChrome()) {
        <a class="skip-link" href="#main" (click)="skipToContent($event)">Skip to the content</a>
        <header class="topbar">
          <a class="brand" routerLink="/home">
            <app-opira-mark class="logo" />
            <span class="title">Opira Library</span>
          </a>

          <nav class="menu" aria-label="Primary navigation">
            <a
              class="menu-item"
              routerLink="/home"
              [attr.aria-current]="
                currentUrl() === '/' || currentUrl().startsWith('/home') ? 'page' : null
              "
            >
              <i class="pi pi-home icon" aria-hidden="true"></i>
              <span>Home</span>
            </a>

            <details class="dropdown" #searchDropdown>
              <summary class="menu-item" [class.active-dropdown]="isSearchActive()">
                <i class="pi pi-search icon" aria-hidden="true"></i>
                <span>Explore</span>
                <i class="pi pi-chevron-down icon-sm" aria-hidden="true"></i>
              </summary>
              <div class="dropdown-menu">
                <a
                  class="dropdown-item"
                  routerLink="/search"
                  (click)="searchDropdown.open = false"
                  [attr.aria-current]="currentUrl().startsWith('/search') ? 'page' : null"
                >
                  <i class="pi pi-search icon" aria-hidden="true"></i>
                  <span>Book Catalog Search</span>
                </a>
                @if (isAdmin()) {
                  <a
                    class="dropdown-item"
                    routerLink="/erroneous-books"
                    (click)="searchDropdown.open = false"
                    [attr.aria-current]="
                      currentUrl().startsWith('/erroneous-books') ? 'page' : null
                    "
                  >
                    <i class="pi pi-book icon" aria-hidden="true"></i>
                    <span>Erroneous Books</span>
                  </a>
                  <a
                    class="dropdown-item"
                    routerLink="/users/search"
                    (click)="searchDropdown.open = false"
                    [attr.aria-current]="currentUrl().startsWith('/users/search') ? 'page' : null"
                  >
                    <i class="pi pi-users icon" aria-hidden="true"></i>
                    <span>Users Directory</span>
                  </a>
                }
              </div>
            </details>

            @if (isAdmin()) {
              <a
                class="menu-item"
                routerLink="/books-integration"
                [attr.aria-current]="currentUrl() === '/books-integration' ? 'page' : null"
              >
                <i class="pi pi-sync icon" aria-hidden="true"></i>
                <span>Books Integration</span>
              </a>
              <a
                class="menu-item"
                routerLink="/books-integration/history"
                [attr.aria-current]="
                  currentUrl().startsWith('/books-integration/history') ? 'page' : null
                "
              >
                <i class="pi pi-history icon" aria-hidden="true"></i>
                <span>Operations Center</span>
              </a>
            }
            <a class="menu-item" [routerLink]="['/home']" [fragment]="'contacts'">
              <i class="pi pi-envelope icon" aria-hidden="true"></i>
              <span>Contact</span>
            </a>
          </nav>

          <div class="grow"></div>

          <div class="user-area">
            <details class="dropdown" #themeDropdown>
              <summary class="theme-toggle" [attr.aria-label]="'Theme: ' + themeOption().label" title="Theme">
                <i [class]="'pi ' + themeOption().icon" aria-hidden="true"></i>
              </summary>
              <div class="dropdown-menu theme-menu" role="group" aria-label="Theme">
                @for (option of themeOptions; track option.choice) {
                  <button
                    class="dropdown-item"
                    type="button"
                    [attr.aria-pressed]="option.choice === theme.choice()"
                    (click)="theme.choose(option.choice); themeDropdown.open = false"
                  >
                    <i [class]="'pi icon ' + option.icon" aria-hidden="true"></i>
                    <span>{{ option.label }}</span>
                    @if (option.choice === theme.choice()) {
                      <i class="pi pi-check icon-sm" aria-hidden="true"></i>
                    }
                  </button>
                }
              </div>
            </details>
          </div>

          @if (loggedIn()) {
            <div class="user-area">
              <details class="dropdown" #userDropdown>
                <summary class="chip" [attr.title]="'Logged in as ' + userName()">
                  <div class="avatar" aria-hidden="true">
                    @if (userAvatar() && !imageError()) {
                      <img
                        [src]="userAvatar()"
                        alt=""
                        class="avatar-img"
                        (error)="onAvatarError()"
                      />
                    } @else {
                      <span [textContent]="initials()"></span>
                    }
                  </div>
                  <span class="name" [textContent]="userName()"></span>
                  <i class="pi pi-chevron-down icon-sm" aria-hidden="true"></i>
                </summary>
                <div class="dropdown-menu user-dropdown-menu">
                  <a
                    class="dropdown-item"
                    routerLink="/profile"
                    (click)="userDropdown.open = false"
                  >
                    <i class="pi pi-user icon" aria-hidden="true"></i>
                    <span>Profile Settings</span>
                  </a>
                  <button
                    class="dropdown-item text-danger"
                    type="button"
                    (click)="logout(); userDropdown.open = false"
                  >
                    <i class="pi pi-sign-out icon" aria-hidden="true"></i>
                    <span>Sign Out</span>
                  </button>
                </div>
              </details>
            </div>
          } @else {
            <a class="signin-pill" routerLink="/login">
              <i class="pi pi-sign-in" aria-hidden="true"></i>
              <span>Sign in</span>
            </a>
          }

          <button
            #mobileMenuToggle
            type="button"
            class="mobile-menu-toggle"
            (click)="toggleMobileMenu()"
            [attr.aria-expanded]="mobileMenuOpen()"
            aria-controls="mobile-nav-drawer"
            aria-label="Menu"
          >
            <i
              class="pi"
              [class.pi-bars]="!mobileMenuOpen()"
              [class.pi-times]="mobileMenuOpen()"
              aria-hidden="true"
            ></i>
          </button>
        </header>

        @if (mobileMenuOpen()) {
          <nav id="mobile-nav-drawer" class="mobile-drawer" aria-label="Mobile navigation">
            <a class="mobile-link" routerLink="/home" (click)="closeMobileMenu()">
              <i class="pi pi-home" aria-hidden="true"></i>
              <span>Home</span>
            </a>
            <a class="mobile-link" routerLink="/search" (click)="closeMobileMenu()">
              <i class="pi pi-search" aria-hidden="true"></i>
              <span>Book Catalog Search</span>
            </a>
            @if (isAdmin()) {
              <a class="mobile-link" routerLink="/erroneous-books" (click)="closeMobileMenu()">
                <i class="pi pi-book" aria-hidden="true"></i>
                <span>Erroneous Books</span>
              </a>
              <a class="mobile-link" routerLink="/users/search" (click)="closeMobileMenu()">
                <i class="pi pi-users" aria-hidden="true"></i>
                <span>Users Directory</span>
              </a>
              <a class="mobile-link" routerLink="/books-integration" (click)="closeMobileMenu()">
                <i class="pi pi-sync" aria-hidden="true"></i>
                <span>Books Integration</span>
              </a>
              <a
                class="mobile-link"
                routerLink="/books-integration/history"
                (click)="closeMobileMenu()"
              >
                <i class="pi pi-history" aria-hidden="true"></i>
                <span>Operations Center</span>
              </a>
            }
            <a
              class="mobile-link"
              [routerLink]="['/home']"
              [fragment]="'contacts'"
              (click)="closeMobileMenu()"
            >
              <i class="pi pi-envelope" aria-hidden="true"></i>
              <span>Contact</span>
            </a>
          </nav>
        }
      }

      <main #main id="main" class="main-outlet" tabindex="-1">
        <router-outlet />
      </main>

      @if (showChrome()) {
        <footer class="footer">
          <div class="footer-inner">
            <span class="footer-brand">
              &copy; <span class="year" [textContent]="currentYear"></span> Opira Library — Open
              Digital Knowledge Platform
            </span>
            <nav class="footer-links" aria-label="Footer navigation">
              <a [routerLink]="['/home']" [fragment]="'how-it-works'" class="link">How it works</a>
              <a routerLink="/search" class="link">Catalog</a>
              <a [routerLink]="['/home']" [fragment]="'contacts'" class="link">Contact</a>
            </nav>
          </div>
        </footer>
      }
    </div>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './style.css',
})
export class App {
  protected readonly theme = inject(ThemeService);
  private readonly supabaseService = inject(SupabaseService);
  private readonly authService = inject(AuthenticationService);
  private readonly usersService = inject(UsersService);
  private readonly router = inject(Router);

  readonly searchDropdown = viewChild<ElementRef<HTMLDetailsElement>>('searchDropdown');
  readonly userDropdown = viewChild<ElementRef<HTMLDetailsElement>>('userDropdown');
  readonly themeDropdown = viewChild<ElementRef<HTMLDetailsElement>>('themeDropdown');
  readonly main = viewChild.required<ElementRef<HTMLElement>>('main');
  readonly mobileMenuToggle = viewChild<ElementRef<HTMLButtonElement>>('mobileMenuToggle');
  readonly mobileMenuOpen = signal<boolean>(false);
  readonly imageError = signal<boolean>(false);

  constructor() {
    toObservable(this.supabaseService.user)
      .pipe(takeUntilDestroyed())
      .subscribe((user) => {
        this.imageError.set(false);
        if (user?.email) {
          this.usersService.loadCurrentUserProfile(user.email).subscribe({
            error: (err) => {
              console.warn('[App] Could not load user profile from API:', err);
            },
          });
        } else {
          this.usersService.setCurrentUserProfile(null);
        }
      });
    this.followNavigation();
  }

  /**
   * Another page starts at its content. Without this, the link that was followed is gone with the old page, and the
   * keyboard and a screen reader stay lost at the top. A new search or a new filter is the same page: nothing moves.
   */
  private followNavigation(): void {
    this.router.events
      .pipe(
        filter((event) => event instanceof NavigationEnd),
        map((event) => event.urlAfterRedirects.split(/[?#]/)[0]),
        distinctUntilChanged(),
        skip(1),
        takeUntilDestroyed(),
      )
      .subscribe(() => this.focusContent());
  }

  private focusContent(): void {
    this.main().nativeElement.focus({preventScroll: true});
  }

  skipToContent(event: Event): void {
    event.preventDefault();
    this.focusContent();
    this.main().nativeElement.scrollIntoView();
  }

  private get openDropdowns(): HTMLDetailsElement[] {
    return [this.searchDropdown(), this.themeDropdown(), this.userDropdown()]
      .map((dropdown) => dropdown?.nativeElement)
      .filter((element) => element !== undefined)
      .filter((element) => element.open);
  }

  /** A click or the keyboard's focus somewhere else closes a menu. */
  @HostListener('document:click', ['$event'])
  @HostListener('document:focusin', ['$event'])
  closeDropdownsLeft(event: Event): void {
    for (const dropdown of this.openDropdowns) {
      if (!dropdown.contains(event.target as Node)) dropdown.open = false;
    }
  }

  /** Escape closes the open menu and gives the focus back to the button that opened it. */
  @HostListener('document:keydown.escape')
  closeMenus(): void {
    for (const dropdown of this.openDropdowns) {
      dropdown.open = false;
      dropdown.querySelector('summary')?.focus();
    }
    if (this.mobileMenuOpen()) {
      this.closeMobileMenu();
      this.mobileMenuToggle()?.nativeElement.focus();
    }
  }

  protected readonly themeOptions = THEME_OPTIONS;
  protected readonly themeOption = computed(
    () => THEME_OPTIONS.find((option) => option.choice === this.theme.choice()) ?? THEME_OPTIONS[0],
  );

  currentYear: number = new Date().getFullYear();

  loggedIn: Signal<boolean> = this.supabaseService.isAuthenticated;
  isAdmin: Signal<boolean> = this.supabaseService.isAdmin;

  userName: Signal<string> = computed(() => {
    const profile = this.usersService.currentUserProfile();
    if (profile) {
      const full = [profile.firstName, profile.name].filter(Boolean).join(' ').trim();
      if (full.length > 0) return full;
      if (profile.username && profile.username.trim().length > 0) return profile.username;
    }
    const user = this.supabaseService.user();
    const meta = (user?.user_metadata ?? {}) as Record<string, unknown>;
    const fullName = meta['full_name'] || meta['name'];
    const maybeUsername = meta['username'];
    return (
      (typeof fullName === 'string' && fullName.trim().length > 0 ? fullName : undefined) ||
      (typeof maybeUsername === 'string' && maybeUsername.trim().length > 0
        ? maybeUsername
        : undefined) ||
      user?.email ||
      'Guest'
    );
  });

  initials: Signal<string> = computed(() => {
    const n = this.userName();
    const parts = (n ?? '').trim().split(/\s+/);
    return parts
      .slice(0, 2)
      .map((p) => p[0]?.toUpperCase() ?? '')
      .join('');
  });

  userAvatar: Signal<string | null> = computed(() => {
    const profile = this.usersService.currentUserProfile();
    if (profile?.picture && profile.picture.trim().length > 0) {
      return toSafePictureUrl(profile.picture, environment.supabaseUrl);
    }
    const user = this.supabaseService.user();
    const meta = (user?.user_metadata ?? {}) as Record<string, unknown>;
    const avatar = meta['avatar_url'] || meta['picture'];
    return typeof avatar === 'string' && avatar.trim().length > 0
      ? toSafePictureUrl(avatar, environment.supabaseUrl)
      : null;
  });

  readonly currentUrl: Signal<string> = toSignal(
    this.router.events.pipe(
      filter((e) => e instanceof NavigationEnd),
      startWith(null),
      map(() => this.router.url),
    ),
    {initialValue: this.router.url},
  );

  showChrome = computed(() => {
    const url = this.currentUrl() || '';
    return !(
      url.startsWith('/login') ||
      url.startsWith('/signup') ||
      url.startsWith('/auth/callback')
    );
  });

  isSearchActive = computed(() => {
    const url = this.currentUrl() || '';
    return (
      url.startsWith('/search') ||
      url.startsWith('/erroneous-books') ||
      url.startsWith('/users/search')
    );
  });

  toggleMobileMenu(): void {
    this.mobileMenuOpen.update((v) => !v);
  }

  closeMobileMenu(): void {
    this.mobileMenuOpen.set(false);
  }

  onAvatarError(): void {
    this.imageError.set(true);
  }

  async logout(): Promise<void> {
    try {
      this.usersService.setCurrentUserProfile(null);
      this.imageError.set(false);
      await this.authService.signOut();
      this.closeMobileMenu();
      await this.router.navigate(['/home']);
    } catch (e: unknown) {
      console.error('Sign out error', e);
    }
  }
}
