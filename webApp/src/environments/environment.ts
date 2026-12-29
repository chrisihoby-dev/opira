/**
 * The addresses and public keys the web app needs. They are NOT baked in at build time: `main.ts` loads
 * `/config.json` before the app starts (see `app/config/runtime-config.ts`) and overlays it on the defaults below.
 *
 * The defaults assume the app is served by the stack's own nginx, which proxies everything on the same origin:
 *
 *   /api/...       the book API
 *   /scraper/...   the collection service (REST and WebSocket)
 *   /auth/v1/...   the self-hosted auth server (login, sign-up)
 *   /storage/v1/.. the self-hosted storage (avatars, covers)
 *
 * so `docker compose up` needs no web configuration except the anon key, which the web container writes into
 * `config.json` from its environment (`webApp/docker-entrypoint.d/40-runtime-config.sh`).
 */
export interface AppEnvironment {
  /** Base URL of the auth and storage server (the SDK appends `/auth/v1` and `/storage/v1`). */
  supabaseUrl: string;
  /** The public key of role `anon`; it identifies the project to the SDK and gives no privilege. */
  supabaseAnonKey: string;
  apiBaseUrl: string;
  scrapperApiBaseUrl: string;
  scrapperWsBaseUrl: string;
  /** Whether the login and sign-up pages offer Google: off when the auth server has no Google provider configured. */
  googleSignInEnabled: boolean;
  /** Whether Google Books can be collected: off when the collection service has no Google Books API key. */
  googleBooksEnabled: boolean;
  /** Where the stack shows the mails it keeps instead of sending them; empty when a mail server sends them. */
  mailCatcherUrl: string;
}

/** The environment of an app served from [origin], with the backends behind the same origin. */
export function sameOriginEnvironment(origin: string): AppEnvironment {
  const url = new URL(origin);
  const webSocketScheme = url.protocol === 'https:' ? 'wss:' : 'ws:';
  return {
    supabaseUrl: url.origin,
    supabaseAnonKey: '',
    apiBaseUrl: `${url.origin}/api`,
    scrapperApiBaseUrl: `${url.origin}/scraper`,
    scrapperWsBaseUrl: `${webSocketScheme}//${url.host}/scraper`,
    // On by default, so a setup that never heard of these flags (a hosted project, a dev server) behaves as before;
    // the Docker stack turns them off unless the matching credentials are configured.
    googleSignInEnabled: true,
    googleBooksEnabled: true,
    mailCatcherUrl: '',
  };
}

const FALLBACK_ORIGIN = 'http://localhost';

/** Mutable on purpose: the runtime configuration is applied to it once, before the app is bootstrapped. */
export const environment: AppEnvironment = sameOriginEnvironment(
  typeof window === 'undefined' ? FALLBACK_ORIGIN : window.location.origin,
);
