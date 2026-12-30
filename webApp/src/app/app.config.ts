import {ApplicationConfig, provideBrowserGlobalErrorListeners, provideZoneChangeDetection,} from '@angular/core';
import {provideRouter, withInMemoryScrolling} from '@angular/router';
import {provideHttpClient, withInterceptors, withXhr} from '@angular/common/http';
import {providePrimeNG} from 'primeng/config';

import {routes} from './app.routes';
import {OpiraPreset} from './theme/opira-preset';
import {authInterceptor} from './interceptors/auth.interceptor';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideZoneChangeDetection({ eventCoalescing: true }),
    provideRouter(
      routes,
      withInMemoryScrolling({anchorScrolling: 'enabled', scrollPositionRestoration: 'enabled'}),
    ),
    provideHttpClient(withXhr(), withInterceptors([authInterceptor])),
    // The colours come from styles.css: PrimeNG must not switch to a dark scheme of its own when the computer is dark.
    providePrimeNG({theme: {preset: OpiraPreset, options: {darkModeSelector: 'none'}}}),
  ],
};
