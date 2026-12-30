import {ViewportScroller} from '@angular/common';
import {
  ApplicationConfig,
  inject,
  provideBrowserGlobalErrorListeners,
  provideEnvironmentInitializer,
  provideZoneChangeDetection,
} from '@angular/core';
import {provideRouter, TitleStrategy, withInMemoryScrolling} from '@angular/router';
import {provideHttpClient, withInterceptors, withXhr} from '@angular/common/http';
import {providePrimeNG} from 'primeng/config';

import {routes} from './app.routes';
import {OpiraPreset} from './theme/opira-preset';
import {authInterceptor} from './interceptors/auth.interceptor';
import {PageTitleStrategy} from './services/page-title.strategy';

/** The header's height, and some air. */
const HEADER_ROOM = 90;

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideZoneChangeDetection({ eventCoalescing: true }),
    provideRouter(
      routes,
      withInMemoryScrolling({anchorScrolling: 'enabled', scrollPositionRestoration: 'enabled'}),
    ),
    // A link to a section stops below the header, which stays at the top of the page.
    provideEnvironmentInitializer(() => inject(ViewportScroller).setOffset([0, HEADER_ROOM])),
    {provide: TitleStrategy, useExisting: PageTitleStrategy},
    provideHttpClient(withXhr(), withInterceptors([authInterceptor])),
    // The colours come from styles.css: PrimeNG must not switch to a dark scheme of its own when the computer is dark.
    providePrimeNG({theme: {preset: OpiraPreset, options: {darkModeSelector: 'none'}}}),
  ],
};
