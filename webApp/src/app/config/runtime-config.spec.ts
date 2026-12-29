import {AppEnvironment, sameOriginEnvironment} from '../../environments/environment';
import {loadRuntimeConfig, parseRuntimeConfig, RUNTIME_CONFIG_PATH} from './runtime-config';

/** A fetch that answers with [body] as the text of a response with [status]. */
function fetchAnswering(body: string, status = 200): typeof fetch {
  return vi.fn(async () => ({ok: status >= 200 && status < 300, status, text: async () => body}) as Response);
}

describe('sameOriginEnvironment', () => {
  it('puts every backend behind the origin the app is served from', () => {
    expect(sameOriginEnvironment('http://localhost:4200')).toEqual({
      supabaseUrl: 'http://localhost:4200',
      supabaseAnonKey: '',
      apiBaseUrl: 'http://localhost:4200/api',
      scrapperApiBaseUrl: 'http://localhost:4200/scraper',
      scrapperWsBaseUrl: 'ws://localhost:4200/scraper',
      googleSignInEnabled: true,
      googleBooksEnabled: true,
      mailCatcherUrl: '',
    });
  });

  it('uses a secure WebSocket when the app is served over https', () => {
    const environment = sameOriginEnvironment('https://opira.example.org');

    expect(environment.apiBaseUrl).toBe('https://opira.example.org/api');
    expect(environment.scrapperWsBaseUrl).toBe('wss://opira.example.org/scraper');
  });
});

describe('parseRuntimeConfig', () => {
  it('keeps the anon key and the absolute addresses, without trailing slashes', () => {
    expect(
      parseRuntimeConfig({
        supabaseAnonKey: ' anon-key ',
        supabaseUrl: 'https://auth.example.org/',
        apiBaseUrl: 'http://localhost:8083',
        scrapperApiBaseUrl: 'http://localhost:8081//',
        scrapperWsBaseUrl: 'wss://scraper.example.org',
        mailCatcherUrl: 'http://localhost:8025/',
      }),
    ).toEqual({
      supabaseAnonKey: 'anon-key',
      supabaseUrl: 'https://auth.example.org',
      apiBaseUrl: 'http://localhost:8083',
      scrapperApiBaseUrl: 'http://localhost:8081',
      scrapperWsBaseUrl: 'wss://scraper.example.org',
      mailCatcherUrl: 'http://localhost:8025',
    });
  });

  it('ignores unknown keys, empty values and values of the wrong type', () => {
    expect(parseRuntimeConfig({unknown: 'x', supabaseAnonKey: '  ', apiBaseUrl: 42})).toEqual({});
  });

  it('ignores an address that is relative or uses another scheme, so a bad file cannot redirect the app', () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined);

    expect(
      parseRuntimeConfig({apiBaseUrl: '/api', supabaseUrl: 'javascript:alert(1)', scrapperApiBaseUrl: 'file:///etc/passwd'}),
    ).toEqual({});
    expect(warn).toHaveBeenCalledTimes(3);
    warn.mockRestore();
  });

  it('keeps the feature flags that are a real true or false', () => {
    expect(parseRuntimeConfig({googleSignInEnabled: false, googleBooksEnabled: true})).toEqual({
      googleSignInEnabled: false,
      googleBooksEnabled: true,
    });
  });

  it('ignores a feature flag that is not a boolean, so the string "false" never turns a feature off by accident', () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined);

    expect(parseRuntimeConfig({googleSignInEnabled: 'false', googleBooksEnabled: 0})).toEqual({});
    expect(warn).toHaveBeenCalledTimes(2);
    warn.mockRestore();
  });

  it.each([null, 'text', 42, ['a'], undefined])('returns nothing for %j, which is not an object', (raw) => {
    expect(parseRuntimeConfig(raw)).toEqual({});
  });
});

describe('loadRuntimeConfig', () => {
  let target: AppEnvironment;
  let warn: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    target = sameOriginEnvironment('http://localhost:4200');
    warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined);
  });

  afterEach(() => warn.mockRestore());

  it('overlays the configuration file on the defaults, and asks for a fresh copy', async () => {
    const fetchConfig = fetchAnswering('{"supabaseAnonKey":"anon-key","apiBaseUrl":"http://localhost:8083/"}');

    await loadRuntimeConfig(target, fetchConfig);

    expect(fetchConfig).toHaveBeenCalledWith(RUNTIME_CONFIG_PATH, {cache: 'no-store'});
    expect(target.supabaseAnonKey).toBe('anon-key');
    expect(target.apiBaseUrl).toBe('http://localhost:8083');
    expect(target.scrapperApiBaseUrl).toBe('http://localhost:4200/scraper');
  });

  it('turns the features off when the file says so, and leaves them on when it says nothing', async () => {
    await loadRuntimeConfig(target, fetchAnswering('{"googleSignInEnabled":false}'));

    expect(target.googleSignInEnabled).toBe(false);
    expect(target.googleBooksEnabled).toBe(true);
  });

  it('keeps the defaults when the file is missing', async () => {
    await loadRuntimeConfig(target, fetchAnswering('Not found', 404));

    expect(target).toEqual(sameOriginEnvironment('http://localhost:4200'));
    expect(warn).toHaveBeenCalled();
  });

  it('keeps the defaults when the answer is not JSON, as a dev server answers unknown paths with index.html', async () => {
    await loadRuntimeConfig(target, fetchAnswering('<!doctype html><html></html>'));

    expect(target).toEqual(sameOriginEnvironment('http://localhost:4200'));
    expect(warn).toHaveBeenCalled();
  });

  it('keeps the defaults when the file cannot be fetched, and does not throw', async () => {
    const failing: typeof fetch = vi.fn(async () => {
      throw new TypeError('Failed to fetch');
    });

    await expect(loadRuntimeConfig(target, failing)).resolves.toBeUndefined();
    expect(target).toEqual(sameOriginEnvironment('http://localhost:4200'));
  });
});
