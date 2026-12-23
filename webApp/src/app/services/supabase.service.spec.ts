import {TestBed} from '@angular/core/testing';
import {environment} from '../../environments/environment';
import {SupabaseService} from './supabase.service';

interface AuthRequest {
  method: string;
  path: string;
  body: unknown;
  headers: Headers;
}

const SERVER = 'http://auth.example.org';
const PNG = new File(['png'], 'me.png', {type: 'image/png'});

/** The real Supabase SDK, talking to a fake auth and storage server. */
describe('SupabaseService', () => {
  const original = {url: environment.supabaseUrl, key: environment.supabaseAnonKey};
  let requests: AuthRequest[];
  let answers: Record<string, {status?: number; body?: unknown}>;

  const account = (metadata: Record<string, unknown> = {}) => ({id: 'user-1', email: 'reader@example.org', ...metadata});
  const signedInAs = (metadata: Record<string, unknown> = {}) => {
    answers['POST /auth/v1/token'] = {
      body: {access_token: 'a.b.c', refresh_token: 'r', token_type: 'bearer', expires_in: 3600, user: account(metadata)},
    };
  };

  beforeEach(() => {
    requests = [];
    answers = {};
    localStorage.clear();
    environment.supabaseUrl = SERVER;
    environment.supabaseAnonKey = 'anon-key';
    vi.stubGlobal('fetch', async (input: RequestInfo | URL, init: RequestInit = {}) => {
      const url = new URL(input instanceof Request ? input.url : input.toString());
      const method = init.method ?? 'GET';
      const body = typeof init.body === 'string' ? JSON.parse(init.body) : init.body;
      requests.push({method, path: url.pathname, body, headers: new Headers(init.headers)});
      const {status = 200, body: answer = {}} = answers[`${method} ${url.pathname}`] ?? {};
      return new Response(JSON.stringify(answer), {status, headers: {'Content-Type': 'application/json'}});
    });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    environment.supabaseUrl = original.url;
    environment.supabaseAnonKey = original.key;
  });

  /** The service once it has read the stored session (there is none). */
  async function start(): Promise<SupabaseService> {
    const service = TestBed.inject(SupabaseService);
    expect(service.session()).toBeUndefined();
    await vi.waitFor(() => expect(service.session()).toBeNull());
    return service;
  }

  it('starts signed out and says what is missing when it has no key', async () => {
    environment.supabaseAnonKey = '';
    const warning = vi.spyOn(console, 'warn').mockImplementation(() => undefined);
    const service = TestBed.inject(SupabaseService);

    expect(service.session()).toBeNull();
    expect(warning).toHaveBeenCalledWith(expect.stringContaining('supabaseAnonKey'));
    await expect(service.signIn('reader@example.org', 'secret')).rejects.toThrow('Supabase is not configured');
    expect(requests).toEqual([]);
  });

  it('signs in, then out', async () => {
    signedInAs();
    const service = await start();

    await service.signIn('reader@example.org', 'secret');
    expect(service.isAuthenticated()).toBe(true);
    expect(service.user()?.id).toBe('user-1');

    await service.signOut();
    expect(service.session()).toBeNull();
    expect(service.isAuthenticated()).toBe(false);
  });

  it('stays signed out and passes the reason on when the login is refused', async () => {
    answers['POST /auth/v1/token'] = {status: 400, body: {error_code: 'invalid_credentials', msg: 'Invalid login credentials'}};
    const service = await start();

    await expect(service.signIn('reader@example.org', 'wrong')).rejects.toThrow('Invalid login credentials');
    expect(service.session()).toBeNull();
  });

  it.each([
    ['the server gave the role', {app_metadata: {roles: ['user', 'admin']}}, true],
    ['the server gave another role', {app_metadata: {roles: ['user']}}, false],
    ['only the user wrote the role, in their own data', {app_metadata: {}, user_metadata: {roles: ['admin']}}, false],
  ])('tells an admin when %s', async (_name, metadata, admin) => {
    signedInAs(metadata);
    const service = await start();
    expect(service.isAdmin()).toBe(false);

    await service.signIn('reader@example.org', 'secret');

    expect(service.isAdmin()).toBe(admin);
  });

  it('asks for the confirmation mail again, and passes a refusal on', async () => {
    const service = await start();
    await service.resendConfirmation('reader@example.org');
    expect(requests.at(-1)).toMatchObject({path: '/auth/v1/resend', body: {type: 'signup', email: 'reader@example.org'}});

    answers['POST /auth/v1/resend'] = {status: 429, body: {error_code: 'over_email_send_rate_limit', msg: 'Wait'}};
    await expect(service.resendConfirmation('reader@example.org')).rejects.toThrow('Wait');
  });

  it('stores a profile picture under the user id, with its real type', async () => {
    const service = await start();

    const address = await service.uploadProfileImage('user-1', PNG);

    expect(address).toBe(`${SERVER}/storage/v1/object/public/images/profiles/user-1.png`);
    const upload = requests.at(-1);
    expect(upload?.path).toBe('/storage/v1/object/images/profiles/user-1.png');
    expect(upload?.headers.get('x-upsert')).toBe('true');
  });

  it('refuses an SVG as a picture without sending it', async () => {
    const service = await start();
    requests.length = 0;

    const svg = new File(['<svg/>'], 'me.png', {type: 'image/svg+xml'});
    await expect(service.uploadProfileImage('user-1', svg)).rejects.toThrow('SVG is not allowed');

    expect(requests).toEqual([]);
  });

  it('passes on the refusal of a picture', async () => {
    answers['POST /storage/v1/object/images/profiles/user-1.png'] = {status: 403, body: {message: 'Not yours', error: 'Unauthorized'}};
    const service = await start();

    await expect(service.uploadProfileImage('user-1', PNG)).rejects.toThrow('Not yours');
  });

  it('shows the new user data in the session after an update', async () => {
    signedInAs({user_metadata: {username: 'old'}});
    answers['PUT /auth/v1/user'] = {body: account({user_metadata: {username: 'new'}})};
    const service = await start();
    await service.signIn('reader@example.org', 'secret');

    await service.updateUserMetadata({username: 'new'});

    expect(service.user()?.user_metadata['username']).toBe('new');
    expect(service.session()?.access_token).toBe('a.b.c');
  });
});
