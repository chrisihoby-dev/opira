import {inject, Injectable} from '@angular/core';
import {Title} from '@angular/platform-browser';
import {RouterStateSnapshot, TitleStrategy} from '@angular/router';

const APP_NAME = 'Opira Library';

/** The title of the browser tab: the page first, because that is what tells two tabs apart. */
export function tabTitle(page?: string): string {
  return page ? `${page} · ${APP_NAME}` : APP_NAME;
}

/** Names the tab after the `title` of the route; the home page has none and keeps the name of the app alone. */
@Injectable({providedIn: 'root'})
export class PageTitleStrategy extends TitleStrategy {
  private readonly title = inject(Title);

  override updateTitle(snapshot: RouterStateSnapshot): void {
    this.title.setTitle(tabTitle(this.buildTitle(snapshot)));
  }
}
