import {ChangeDetectorRef, Component, signal} from '@angular/core';
import {ComponentFixture, TestBed} from '@angular/core/testing';
import {provideRouter, Router} from '@angular/router';
import {provideHttpClient} from '@angular/common/http';
import {provideHttpClientTesting} from '@angular/common/http/testing';
import {App} from './app';

@Component({template: '<button type="button">In the page</button>'})
class Page {}

describe('App', () => {
  let fixture: ComponentFixture<App>;
  let page: HTMLElement;

  const find = <T extends HTMLElement>(selector: string) => page.querySelector<T>(selector)!;
  const go = async (url: string) => {
    await TestBed.inject(Router).navigateByUrl(url);
    fixture.detectChanges();
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [
        provideRouter([{path: 'home', component: Page}, {path: 'search', component: Page}]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(App);
    page = fixture.nativeElement;
    // The focus moves only in a page that is in the document.
    document.body.appendChild(page);
    fixture.detectChanges();
    await go('/home');
  });

  afterEach(() => page.remove());

  it('shows the name of the app, as one link to the home page', () => {
    const brand = find('.brand');
    expect(brand.getAttribute('aria-label')).toBe('Opira Library');
    expect(brand.querySelector('svg .letters')).not.toBeNull();
    expect(brand.getAttribute('href')).toBe('/home');
  });

  // style.css folds the longer menu of an admin on a tablet too, by this class.
  it('marks the header of an admin, whose menu is longer', () => {
    expect(find('.app-shell').classList).not.toContain('admin');

    fixture.componentInstance.isAdmin = signal(true);
    fixture.componentRef.injector.get(ChangeDetectorRef).markForCheck();
    fixture.detectChanges();

    expect(find('.app-shell').classList).toContain('admin');
  });

  it('puts the page in the one main landmark', () => {
    expect(page.querySelectorAll('main')).toHaveLength(1);
    expect(find('main').textContent).toContain('In the page');
  });

  it('lets the keyboard skip the header', () => {
    const skip = find<HTMLAnchorElement>('.skip-link');
    expect(page.querySelector('a, button, summary')).toBe(skip);
    find('main').scrollIntoView = vi.fn();

    skip.click();

    expect(document.activeElement).toBe(find('main'));
  });

  it('starts another page at its content, and leaves the focus alone in the same page', async () => {
    const brand = find('.brand');
    brand.focus();
    await go('/search');
    expect(document.activeElement).toBe(find('main'));

    brand.focus();
    await go('/search?q=dune');
    expect(document.activeElement).toBe(brand);
  });

  it('closes an open menu with Escape and gives the focus back to its button', () => {
    const summary = find('.theme-toggle');
    const menu = summary.closest('details')!;
    menu.open = true;
    menu.querySelector('button')!.focus();

    document.dispatchEvent(new KeyboardEvent('keydown', {key: 'Escape'}));

    expect(menu.open).toBe(false);
    expect(document.activeElement).toBe(summary);
  });

  it('closes an open menu when the keyboard leaves it', () => {
    const menu = find('.theme-toggle').closest('details')!;
    menu.open = true;

    menu.querySelector('button')!.focus();
    expect(menu.open).toBe(true);

    find('.brand').focus();
    expect(menu.open).toBe(false);
  });

  it('closes the menu of a phone with Escape', () => {
    const toggle = find('.mobile-menu-toggle');
    toggle.click();
    fixture.detectChanges();
    expect(toggle.getAttribute('aria-expanded')).toBe('true');

    document.dispatchEvent(new KeyboardEvent('keydown', {key: 'Escape'}));
    fixture.detectChanges();

    expect(toggle.getAttribute('aria-expanded')).toBe('false');
    expect(document.activeElement).toBe(toggle);
  });
});
