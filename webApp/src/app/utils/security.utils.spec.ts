import {
  isTrustedApiUrl,
  nextCoverSource,
  sanitizeOAuthError,
  toSafeCoverUrl,
  toSafeExternalUrl,
  toSafePictureUrl,
  validateRasterImageFile,
} from './security.utils';

describe('security.utils', () => {
  describe('sanitizeOAuthError', () => {
    it('should return empty string for null, undefined, or whitespace', () => {
      expect(sanitizeOAuthError(null)).toBe('');
      expect(sanitizeOAuthError(undefined)).toBe('');
      expect(sanitizeOAuthError('   ')).toBe('');
    });

    it('should map known OAuth error codes to safe messages', () => {
      expect(sanitizeOAuthError('access_denied')).toBe(
        'Authentication was cancelled or access was denied.',
      );
      expect(sanitizeOAuthError('User cancelled: access_denied')).toBe(
        'Authentication was cancelled or access was denied.',
      );
      expect(sanitizeOAuthError('Could not establish session. Please try again.')).toBe(
        'Could not establish session. Please try again.',
      );
    });

    it('should block arbitrary phishing strings and return a generic safe message', () => {
      const phishingAttempt =
        'Your account is suspended! Visit https://evil-phishing.example.com to verify.';
      expect(sanitizeOAuthError(phishingAttempt)).toBe(
        'Authentication failed. Please try signing in again.',
      );
    });
  });

  describe('toSafeExternalUrl', () => {
    it('should allow valid http and https URLs', () => {
      expect(toSafeExternalUrl('https://openlibrary.org/books/123')).toBe(
        'https://openlibrary.org/books/123',
      );
      expect(toSafeExternalUrl('http://localhost/ebooks/1')).toBe(
        'http://localhost/ebooks/1',
      );
    });

    it('should reject javascript:, data:, file:, and malformed URLs', () => {
      expect(toSafeExternalUrl('javascript:alert(1)')).toBeNull();
      expect(toSafeExternalUrl('data:text/html,<script>alert(1)</script>')).toBeNull();
      expect(toSafeExternalUrl('file:///etc/passwd')).toBeNull();
      expect(toSafeExternalUrl('not-a-valid-url')).toBeNull();
      expect(toSafeExternalUrl('')).toBeNull();
      expect(toSafeExternalUrl(null)).toBeNull();
    });
  });

  describe('toSafeCoverUrl', () => {
    const hash = 'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad';
    const stored = `/storage/v1/object/public/images/books-cover/${hash}.png`;

    it('keeps the path of a cover stored on the stack, to load from the same origin', () => {
      expect(toSafeCoverUrl(stored)).toBe(stored);
      expect(toSafeCoverUrl(` ${stored} `)).toBe(stored);
      for (const ext of ['jpg', 'webp', 'gif']) {
        expect(toSafeCoverUrl(`/storage/v1/object/public/images/books-cover/${hash}.${ext}`)).not.toBeNull();
      }
    });

    it('keeps an http(s) link', () => {
      expect(toSafeCoverUrl('https://covers.openlibrary.org/b/id/1-L.jpg')).toBe(
        'https://covers.openlibrary.org/b/id/1-L.jpg',
      );
    });

    it('refuses anything else, including paths that only look like a stored cover', () => {
      for (const raw of [
        null,
        undefined,
        '',
        'data:image/png;base64,iVBORw0KGgo=',
        'javascript:alert(1)',
        '/images/cover.png',
        `/storage/v1/object/public/images/../${hash}.png`,
        `/storage/v1/object/sign/images/books-cover/${hash}.png`,
        `/storage/v1/object/public/images/books-cover/${hash}.svg`,
        `${stored}?download=1`,
      ]) {
        expect(toSafeCoverUrl(raw)).toBeNull();
      }
    });
  });

  describe('toSafePictureUrl', () => {
    const path = '/storage/v1/object/public/images/profiles/b8165281-235c-429b-83e1-e6d6a0def411';
    const here = 'http://127.0.0.1:4200';

    it('loads an uploaded picture from the address this app uses, whichever app uploaded it', () => {
      expect(toSafePictureUrl(`http://10.0.2.2:4200${path}.jpg?v=1798653457038`, here)).toBe(`${here}${path}.jpg?v=1798653457038`);
      expect(toSafePictureUrl(`http://localhost:4200${path}.png?t=1`, `${here}/`)).toBe(`${here}${path}.png?t=1`);
      expect(toSafePictureUrl(`https://project.supabase.co${path}.webp`, 'https://project.supabase.co')).toBe(
        `https://project.supabase.co${path}.webp`,
      );
    });

    it('keeps any other http(s) link as it is', () => {
      for (const link of [
        'https://lh3.googleusercontent.com/a/some-picture=s96-c',
        `https://pictures.example${path}.svg`,
        `https://pictures.example${path}.png?download=1`,
        `https://pictures.example/a?next=http://10.0.2.2${path}.png`,
      ]) {
        expect(toSafePictureUrl(link, here)).toBe(link);
      }
    });

    it('refuses anything that is not an http(s) link', () => {
      for (const raw of [null, undefined, '', ' ', 'javascript:alert(1)', 'data:image/png;base64,iVBORw0KGgo=', `${path}.png`]) {
        expect(toSafePictureUrl(raw, here)).toBeNull();
      }
    });
  });

  describe('nextCoverSource', () => {
    const placeholder = 'data:image/svg+xml;utf8,%3Csvg%3E';
    const copy = 'http://localhost/storage/v1/object/public/images/books-cover/a.png';
    const link = 'https://www.gutenberg.org/cache/epub/345/pg345.cover.medium.jpg';

    it("tries the source's own link after a copy that fails, then the placeholder", () => {
      expect(nextCoverSource(copy, link, placeholder)).toBe(link);
      expect(nextCoverSource(link, link, placeholder)).toBe(placeholder);
    });

    it('goes straight to the placeholder when the book keeps no usable original', () => {
      for (const original of [null, undefined, '', 'javascript:alert(1)', 'data:image/png;base64,iVBORw0KGgo=', '/x']) {
        expect(nextCoverSource(copy, original, placeholder)).toBe(placeholder);
      }
    });

    it('stops when the placeholder itself fails, so nothing loops', () => {
      expect(nextCoverSource(placeholder, link, placeholder)).toBeNull();
    });
  });

  describe('isTrustedApiUrl', () => {
    const allowedBases = ['http://localhost:8083', 'http://localhost:8081'];

    it('should allow requests matching the exact origin of allowed base URLs', () => {
      expect(isTrustedApiUrl('http://localhost:8083/books/search', allowedBases)).toBe(true);
      expect(isTrustedApiUrl('http://localhost:8081/collection/sessions', allowedBases)).toBe(true);
    });

    it('should block lookalike prefix domains attempting to steal JWT tokens', () => {
      expect(
        isTrustedApiUrl('http://localhost:8083.attacker.com/books/search', allowedBases),
      ).toBe(false);
      expect(isTrustedApiUrl('https://evil.com/http://localhost:8083', allowedBases)).toBe(false);
    });

    it('should respect base path boundaries when base URL includes a path', () => {
      const pathBases = ['https://api.opira.app/v1'];
      expect(isTrustedApiUrl('https://api.opira.app/v1/users', pathBases)).toBe(true);
      expect(isTrustedApiUrl('https://api.opira.app/v10/users', pathBases)).toBe(false);
    });
  });

  describe('validateRasterImageFile', () => {
    const maxBytes = 2 * 1024 * 1024;

    it('should accept valid PNG, JPEG, and WEBP files within size limits', () => {
      const pngFile = new File([new Uint8Array(1024)], 'avatar.png', {type: 'image/png'});
      const result = validateRasterImageFile(pngFile, maxBytes, '2 MB');
      expect(result.valid).toBe(true);
      expect(result.safeExtension).toBe('png');
    });

    it('should reject SVG files to prevent stored XSS', () => {
      const svgFile = new File(['<svg onload="alert(1)"></svg>'], 'evil.svg', {
        type: 'image/svg+xml',
      });
      const result = validateRasterImageFile(svgFile, maxBytes, '2 MB');
      expect(result.valid).toBe(false);
      expect(result.error).toContain('SVG is not allowed');
    });

    it('should reject files exceeding maxSizeBytes', () => {
      const hugeFile = new File([new Uint8Array(maxBytes + 10)], 'huge.jpg', {
        type: 'image/jpeg',
      });
      const result = validateRasterImageFile(hugeFile, maxBytes, '2 MB');
      expect(result.valid).toBe(false);
      expect(result.error).toContain('max 2 MB');
    });
  });
});
