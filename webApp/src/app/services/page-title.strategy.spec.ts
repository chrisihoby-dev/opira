import {Component} from '@angular/core';
import {TestBed} from '@angular/core/testing';
import {Title} from '@angular/platform-browser';
import {provideRouter, TitleStrategy} from '@angular/router';
import {RouterTestingHarness} from '@angular/router/testing';
import {routes} from '../app.routes';
import {PageTitleStrategy} from './page-title.strategy';

@Component({template: ''})
class Page {}

describe('PageTitleStrategy', () => {
  it('names the tab after the page, and the home page after the app alone', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{path: 'search', title: 'Search the catalog', component: Page}, {path: 'home', component: Page}]),
        {provide: TitleStrategy, useExisting: PageTitleStrategy},
      ],
    });
    const harness = await RouterTestingHarness.create('/search');
    const title = TestBed.inject(Title);
    expect(title.getTitle()).toBe('Search the catalog · Opira Library');

    await harness.navigateByUrl('/home');
    expect(title.getTitle()).toBe('Opira Library');
  });

  it('has a title for every page but the home page', () => {
    const untitled = routes.filter((route) => route.component && !route.title).map((route) => route.path);
    expect(untitled).toEqual(['', 'home']);
  });
});
