import {computed, Injectable, signal} from '@angular/core';
import {createClient, Session, SupabaseClient} from '@supabase/supabase-js';
import {environment} from '../../environments/environment';
import {validateRasterImageFile} from '../utils/security.utils';

const MAX_AVATAR_BYTES = 2 * 1024 * 1024;

@Injectable({ providedIn: 'root' })
export class SupabaseService {
  private readonly client: SupabaseClient | null;

  // undefined = loading, null = no session, Session = logged in
  readonly session = signal<Session | null | undefined>(undefined);
  readonly user = computed(() => this.session()?.user ?? null);
  readonly isAuthenticated = computed(() => !!this.user());
  readonly isAdmin = computed(() => {
    const user = this.user();
    if (!user) return false;
    const roles = (user.app_metadata?.['roles'] || []) as string[];
    return roles.includes('admin');
  });

  constructor() {
    const hasConfig: boolean = !!environment.supabaseUrl && !!environment.supabaseAnonKey;
    if (!hasConfig) {
      console.warn(
        '[Supabase] Missing configuration: /config.json has no supabaseAnonKey. The web container writes it from SUPABASE_ANON_KEY.',
      );
      this.client = null;
      // If not configured, explicitly set session to null so UI can render in logged-out state
      this.session.set(null);
      return;
    }

    this.client = createClient(environment.supabaseUrl, environment.supabaseAnonKey, {
      auth: {
        persistSession: true,
        autoRefreshToken: true,
        detectSessionInUrl: true,
        lock: <R>(_name: string, _acquireTimeout: number, fn: () => Promise<R>) => fn(),
      },
    });

    // Load initial session
    this.client.auth.getSession().then(({ data, error }) => {
      if (error)
        console.error('[Supabase] getSession error:', (error as { message: string }).message);
      this.session.set(data.session ?? null);
    });

    // Listen to auth state changes
    this.client.auth.onAuthStateChange((_event, session) => {
      this.session.set(session ?? null);
    });
  }

  private requireClient(): SupabaseClient {
    if (!this.client) {
      throw new Error(
        'Supabase is not configured: /config.json has no supabaseAnonKey (set SUPABASE_ANON_KEY on the web container).',
      );
    }
    return this.client;
  }

  async signIn(email: string, password: string) {
    const client = this.requireClient();
    const { data, error } = await client.auth.signInWithPassword({ email, password });
    if (error) throw error;
    return data;
  }

  /** Mails the confirmation link of a sign-up again. The auth server allows it once a minute. */
  async resendConfirmation(email: string): Promise<void> {
    const {error} = await this.requireClient().auth.resend({type: 'signup', email});
    if (error) throw error;
  }

  async signOut() {
    const client = this.requireClient();
    const { error } = await client.auth.signOut();
    if (error) throw error;
  }

  async signInWithProvider(
    provider: 'google' | 'github' | 'gitlab' | 'bitbucket' | 'azure' | 'facebook' | 'apple',
    redirectTo?: string,
  ) {
    const client = this.requireClient();
    const {data, error} = await client.auth.signInWithOAuth({
      provider,
      options: {redirectTo},
    });
    if (error) throw error;
    return data;
  }

  async uploadProfileImage(userId: string, file: File): Promise<string> {
    const client = this.requireClient();
    const validation = validateRasterImageFile(file, MAX_AVATAR_BYTES, '2 MB');
    if (!validation.valid || !validation.safeExtension) {
      throw new Error(validation.error ?? 'Invalid profile image.');
    }
    const filePath = `profiles/${userId}.${validation.safeExtension}`;

    const {error: uploadError} = await client.storage
      .from('images')
      .upload(filePath, file, {upsert: true, contentType: file.type});

    if (uploadError) {
      throw uploadError;
    }

    const {data} = client.storage.from('images').getPublicUrl(filePath);
    return data.publicUrl;
  }

  async updateUserMetadata(data: Record<string, unknown>) {
    const client = this.requireClient();
    const {data: res, error} = await client.auth.updateUser({data});
    if (error) {
      throw error;
    }
    if (res.user) {
      const current = this.session();
      if (current) {
        this.session.set({...current, user: res.user});
      }
    }
    return res;
  }
}
