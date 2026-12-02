import {bootstrapApplication} from '@angular/platform-browser';
import {appConfig} from './app/app.config';
import {App} from './app/app';
import {loadRuntimeConfig} from './app/config/runtime-config';
import {environment} from './environments/environment';

// The addresses and the anon key come from /config.json, so they must be known before any service is created.
loadRuntimeConfig(environment)
  .then(() => bootstrapApplication(App, appConfig))
  .catch((err) => console.error(err));
