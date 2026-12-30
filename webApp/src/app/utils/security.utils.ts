const ALLOWED_RASTER_MIME_MAP: Readonly<Record<string, string>> = {
  'image/jpeg': 'jpg',
  'image/png': 'png',
  'image/webp': 'webp',
  'image/gif': 'gif',
};

const KNOWN_OAUTH_ERROR_MESSAGES: Readonly<Record<string, string>> = {
  access_denied: 'Authentication was cancelled or access was denied.',
  invalid_request: 'Invalid authentication request. Please try again.',
  invalid_grant: 'Authentication session expired or invalid. Please sign in again.',
  unauthorized_client: 'Client is not authorized for this authentication method.',
  server_error: 'Authentication service is temporarily unavailable. Please try again later.',
  temporarily_unavailable:
    'Authentication service is temporarily unavailable. Please try again later.',
  session_timeout: 'Could not establish session. Please try again.',
  'could not establish session. please try again.':
    'Could not establish session. Please try again.',
};

const DEFAULT_OAUTH_FALLBACK = 'Authentication failed. Please try signing in again.';

export function trimTrailingSlashes(value: string): string {
  let end = value.length;
  while (end > 0 && value.codePointAt(end - 1) === 47) {
    end--;
  }
  return value.slice(0, end);
}

/**
 * Maps untrusted OAuth query/hash error codes or descriptions to a strict allowlist
 * of static user-facing messages to prevent reflected content spoofing / phishing (CWE-79 / CWE-601).
 */
export function sanitizeOAuthError(rawError?: string | null): string {
  if (!rawError || typeof rawError !== 'string') {
    return '';
  }
  const normalized = rawError.trim().toLowerCase();
  if (!normalized) {
    return '';
  }

  const directMatch = KNOWN_OAUTH_ERROR_MESSAGES[normalized];
  if (directMatch) {
    return directMatch;
  }

  for (const [code, safeMessage] of Object.entries(KNOWN_OAUTH_ERROR_MESSAGES)) {
    if (normalized.includes(code)) {
      return safeMessage;
    }
  }

  return DEFAULT_OAUTH_FALLBACK;
}

/**
 * Validates that an external link uses an explicit http: or https: scheme
 * to prevent javascript:, data:, or file: URI execution.
 */
export function toSafeExternalUrl(rawUrl?: string | null): string | null {
  if (!rawUrl || typeof rawUrl !== 'string') {
    return null;
  }
  const trimmed = rawUrl.trim();
  if (!trimmed) {
    return null;
  }
  try {
    const parsed = new URL(trimmed);
    if (parsed.protocol === 'http:' || parsed.protocol === 'https:') {
      return parsed.href;
    }
    return null;
  } catch {
    return null;
  }
}

/**
 * Exactly the shape of a cover stored on the stack's own storage: what the book API answers an upload with, and what
 * the domain accepts on save (`isStoredCoverPath` in book-core-domain). The stack serves it on the app's own origin.
 */
const STORED_COVER_PATH =
  /^\/storage\/v1\/object\/public\/[a-z0-9_-]+\/[a-z0-9_-]+\/[0-9a-f]{64}\.(?:jpg|png|webp|gif)$/;

/**
 * A book cover that is safe to show: the path of a cover stored on the stack's own storage, loaded from the app's
 * own origin, or an http(s) link ({@link toSafeExternalUrl}). Anything else (`data:`, `javascript:`, another path)
 * gives `null`, so the page shows its placeholder.
 */
export function toSafeCoverUrl(rawUrl?: string | null): string | null {
  const trimmed = typeof rawUrl === 'string' ? rawUrl.trim() : '';
  return STORED_COVER_PATH.test(trimmed) ? trimmed : toSafeExternalUrl(trimmed);
}

/**
 * A profile picture uploaded by one of the two apps. Each app saves the whole address it reaches the storage at, and
 * that address only works from there: `127.0.0.1` in a browser, `10.0.2.2` in the Android emulator.
 */
const STORED_PICTURE =
  /^https?:\/\/[^/?#]+(\/storage\/v1\/object\/public\/images\/profiles\/[\w-]+\.(?:jpg|png|webp|gif)(?:\?[tv]=\d+)?)$/;

/**
 * A profile picture that is safe to show: one uploaded to the stack's storage is loaded from [storageUrl], the address
 * this app reaches it at, whichever app uploaded it. Any other http(s) link (Google's, for example) is kept, and
 * anything else gives `null`, so the page shows the user's initial.
 */
export function toSafePictureUrl(rawUrl: string | null | undefined, storageUrl: string): string | null {
  const safe = toSafeExternalUrl(rawUrl);
  const storedPath = safe && STORED_PICTURE.exec(safe)?.[1];
  return storedPath ? trimTrailingSlashes(storageUrl) + storedPath : safe;
}

/**
 * What a cover image loads next when the address it shows ([currentSrc], as the browser resolved it) fails: the
 * source's own link kept next to a copied cover ([originalCover], only when it is an http(s) link, and only once),
 * then the [placeholder]. `null` when the placeholder itself failed, so nothing is tried again.
 */
export function nextCoverSource(
  currentSrc: string,
  originalCover: string | null | undefined,
  placeholder: string,
): string | null {
  if (currentSrc === placeholder) {
    return null;
  }
  const original = toSafeExternalUrl(originalCover);
  return original && currentSrc !== original ? original : placeholder;
}

/**
 * Verifies that an outgoing HTTP request URL strictly matches the origin and base path boundary
 * of one of the configured backend API base URLs (preventing prefix-based token leakage).
 */
export function isTrustedApiUrl(requestUrl: string, allowedBaseUrls: readonly string[]): boolean {
  if (!requestUrl) {
    return false;
  }
  for (const base of allowedBaseUrls) {
    if (!base) {
      continue;
    }
    if (matchesOriginAndPathBoundary(requestUrl, base)) {
      return true;
    }
  }
  return false;
}

function matchesOriginAndPathBoundary(requestUrl: string, baseUrl: string): boolean {
  try {
    const reqParsed = new URL(requestUrl);
    const baseParsed = new URL(baseUrl);
    if (reqParsed.origin !== baseParsed.origin) {
      return false;
    }
    const basePath = trimTrailingSlashes(baseParsed.pathname);
    return (
      basePath === '' ||
      reqParsed.pathname === basePath ||
      reqParsed.pathname.startsWith(`${basePath}/`)
    );
  } catch {
    const normalizedBase = trimTrailingSlashes(baseUrl);
    return (
      requestUrl === normalizedBase ||
      requestUrl.startsWith(`${normalizedBase}/`) ||
      requestUrl.startsWith(`${normalizedBase}?`)
    );
  }
}

export interface RasterImageValidationResult {
  readonly valid: boolean;
  readonly error?: string;
  readonly safeExtension?: string;
}

/**
 * Validates that an uploaded image file is a safe raster format (blocking SVG/HTML XSS)
 * and within the allowed byte size threshold.
 */
export function validateRasterImageFile(
  file: File,
  maxSizeBytes: number,
  maxSizeLabel: string,
): RasterImageValidationResult {
  const safeExtension = ALLOWED_RASTER_MIME_MAP[file.type];
  if (!safeExtension) {
    return {
      valid: false,
      error: 'Please select a valid raster image file (PNG, JPG, WEBP, or GIF). SVG is not allowed.',
    };
  }
  if (file.size <= 0) {
    return {
      valid: false,
      error: 'Selected image file is empty.',
    };
  }
  if (file.size > maxSizeBytes) {
    return {
      valid: false,
      error: `Image is too large (max ${maxSizeLabel}).`,
    };
  }
  return {
    valid: true,
    safeExtension,
  };
}
