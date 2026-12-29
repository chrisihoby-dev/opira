import {AppEnvironment} from '../../environments/environment';
import {trimTrailingSlashes} from '../utils/security.utils';

/** Where the stack's web container writes its configuration (see `docker-entrypoint.d/40-runtime-config.sh`). */
export const RUNTIME_CONFIG_PATH = '/config.json';

const URL_KEYS = ['supabaseUrl', 'apiBaseUrl', 'scrapperApiBaseUrl', 'scrapperWsBaseUrl', 'mailCatcherUrl'] as const;
const BOOLEAN_KEYS = ['googleSignInEnabled', 'googleBooksEnabled'] as const;
const ALLOWED_PROTOCOLS = new Set(['http:', 'https:', 'ws:', 'wss:']);

export type RuntimeConfig = Partial<AppEnvironment>;

function isAbsoluteUrl(value: string): boolean {
  try {
    return ALLOWED_PROTOCOLS.has(new URL(value).protocol);
  } catch {
    return false;
  }
}

type UrlKey = (typeof URL_KEYS)[number];
type BooleanKey = (typeof BOOLEAN_KEYS)[number];

function warnIgnored(key: string, expected: string): void {
  console.warn(`[config] Ignoring "${key}" in ${RUNTIME_CONFIG_PATH}: it is not ${expected}.`);
}

/** The anon key: a non-empty string (nothing is warned about a missing or blank one, the app reports it itself). */
function readAnonKey(raw: object): string | undefined {
  const value: unknown = Reflect.get(raw, 'supabaseAnonKey');
  return typeof value === 'string' && value.trim() ? value.trim() : undefined;
}

/** An address: an absolute http(s) or ws(s) URL, without trailing slashes. */
function readUrl(raw: object, key: UrlKey): string | undefined {
  const value: unknown = Reflect.get(raw, key);
  if (value === undefined) {
    return undefined;
  }
  if (typeof value === 'string' && isAbsoluteUrl(value.trim())) {
    return trimTrailingSlashes(value.trim());
  }
  warnIgnored(key, 'an absolute http(s) or ws(s) URL');
  return undefined;
}

/** A feature flag: a real `true` or `false`, never the text "false" (which is truthy and would mislead). */
function readFlag(raw: object, key: BooleanKey): boolean | undefined {
  const value: unknown = Reflect.get(raw, key);
  if (value === undefined) {
    return undefined;
  }
  if (typeof value === 'boolean') {
    return value;
  }
  warnIgnored(key, 'true or false');
  return undefined;
}

/**
 * Keeps the entries of a parsed `config.json` that are usable: the known keys, as non-empty strings, for the address
 * keys an absolute http, https, ws or wss URL (without trailing slashes), and for the feature flags a real `true` or
 * `false`. Anything else is ignored with a warning, so a bad file can never break the defaults.
 */
export function parseRuntimeConfig(raw: unknown): RuntimeConfig {
  if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) {
    return {};
  }
  const config: RuntimeConfig = {};

  const anonKey = readAnonKey(raw);
  if (anonKey !== undefined) {
    config.supabaseAnonKey = anonKey;
  }
  for (const key of URL_KEYS) {
    const url = readUrl(raw, key);
    if (url !== undefined) {
      config[key] = url;
    }
  }
  for (const key of BOOLEAN_KEYS) {
    const flag = readFlag(raw, key);
    if (flag !== undefined) {
      config[key] = flag;
    }
  }
  return config;
}

/**
 * Overlays `/config.json` on [target]. It never fails: when the file is missing, is not JSON (a dev server answers
 * unknown paths with `index.html`) or cannot be fetched, the defaults stay and a warning says so.
 */
export async function loadRuntimeConfig(
  target: AppEnvironment,
  fetchConfig: typeof fetch = (input, init) => fetch(input, init),
): Promise<void> {
  try {
    const response = await fetchConfig(RUNTIME_CONFIG_PATH, {cache: 'no-store'});
    if (!response.ok) {
      console.warn(`[config] ${RUNTIME_CONFIG_PATH} answered ${response.status}; using the same-origin defaults.`);
      return;
    }
    Object.assign(target, parseRuntimeConfig(JSON.parse(await response.text())));
  } catch (error) {
    console.warn(`[config] Could not read ${RUNTIME_CONFIG_PATH}; using the same-origin defaults.`, error);
  }
}
