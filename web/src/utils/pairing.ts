export type ParsedCredential =
  | { kind: 'pairing_code'; code: string }
  | { kind: 'bearer_token'; token: string }
  | { kind: 'invalid_pairing'; error: string };

const PAIRING_CODE_PREFIX = 'gwp_';

function extractPairParamFromHash(hash: string): string | null {
  const cleaned = hash.replace(/^#/, '').replace(/^\?/, '');
  if (!cleaned) return null;
  const params = new URLSearchParams(cleaned);
  return params.get('pair')?.trim() || params.get('code')?.trim() || null;
}

/**
 * Parses a unified credential input into either:
 * - a one-time pairing code (`gravitywell://pair?...`, browser `?pair=`/`#pair=` URL, or bare `gwp_...`),
 * - an invalid pairing link/code with a plain-language error, or
 * - a raw gateway bearer token.
 */
export function parseCredentialInput(raw: string): ParsedCredential {
  const trimmed = raw.trim();
  if (!trimmed) {
    return { kind: 'invalid_pairing', error: 'Enter a pairing code, pairing link, or access token.' };
  }

  // 1. gravitywell://pair?... deep link
  if (/^gravitywell:\/\//i.test(trimmed)) {
    try {
      const parsed = new URL(trimmed);
      const isPairHost = parsed.hostname.toLowerCase() === 'pair';
      const isPairPath = parsed.pathname.replace(/^\/+/, '').toLowerCase() === 'pair';
      if (!isPairHost && !isPairPath) {
        return {
          kind: 'invalid_pairing',
          error: 'Invalid pairing link. Expected a gravitywell://pair?... URI with a pairing code.',
        };
      }
      const code = parsed.searchParams.get('code')?.trim() || '';
      if (!code) {
        return {
          kind: 'invalid_pairing',
          error: 'This pairing link is missing a pairing code. Generate a new link on your host.',
        };
      }
      return { kind: 'pairing_code', code };
    } catch {
      return {
        kind: 'invalid_pairing',
        error: 'Could not read that pairing URI. Copy the full link or pairing code and try again.',
      };
    }
  }

  // 2. Browser pairing URL (https://.../?pair=... or #pair=...)
  if (/^https?:\/\//i.test(trimmed)) {
    try {
      const parsed = new URL(trimmed);
      const nested =
        parsed.searchParams.get('pair')?.trim() ||
        parsed.searchParams.get('code')?.trim() ||
        extractPairParamFromHash(parsed.hash);
      if (!nested) {
        return {
          kind: 'invalid_pairing',
          error:
            'This URL does not include a pairing code. Run python -m gravity_well_gateway.pairing on your host to generate one.',
        };
      }
      // Avoid infinite recursion if the param itself is another http(s) URL
      if (/^https?:\/\//i.test(nested)) {
        return {
          kind: 'invalid_pairing',
          error: 'Invalid pairing link format. Copy the pairing URL or gwp_... code directly.',
        };
      }
      return parseCredentialInput(nested);
    } catch {
      return {
        kind: 'invalid_pairing',
        error: 'Could not read that pairing link. Copy the full URL or pairing code and try again.',
      };
    }
  }

  // 3. Bare gwp_... pairing code
  if (trimmed.startsWith(PAIRING_CODE_PREFIX)) {
    if (trimmed.length <= PAIRING_CODE_PREFIX.length || /\s/.test(trimmed)) {
      return {
        kind: 'invalid_pairing',
        error: 'Incomplete pairing code. Paste the full gwp_... code or pairing link.',
      };
    }
    return { kind: 'pairing_code', code: trimmed };
  }

  // 4. Raw bearer token
  return { kind: 'bearer_token', token: trimmed };
}

/**
 * Extracts a `?pair=` query parameter or `#pair=` hash parameter from the current
 * window location and immediately scrubs it via `window.history.replaceState` so
 * single-use pairing codes never linger in browser history or bookmarks.
 */
export function extractAndScrubBootstrapPairing(): string | null {
  try {
    const url = new URL(window.location.href);
    let pairValue: string | null = null;
    let mutated = false;

    if (url.searchParams.has('pair')) {
      pairValue = url.searchParams.get('pair')?.trim() || null;
      url.searchParams.delete('pair');
      mutated = true;
    }

    if (url.hash) {
      const rawHash = url.hash.replace(/^#/, '');
      const hasLeadingQuestion = rawHash.startsWith('?');
      const hashQuery = hasLeadingQuestion ? rawHash.slice(1) : rawHash;
      const hashParams = new URLSearchParams(hashQuery);
      if (hashParams.has('pair')) {
        if (!pairValue) {
          pairValue = hashParams.get('pair')?.trim() || null;
        }
        hashParams.delete('pair');
        const remaining = hashParams.toString();
        url.hash = remaining ? `#${hasLeadingQuestion ? '?' : ''}${remaining}` : '';
        mutated = true;
      }
    }

    if (mutated) {
      window.history.replaceState(null, '', url.toString());
    }

    return pairValue;
  } catch {
    return null;
  }
}
