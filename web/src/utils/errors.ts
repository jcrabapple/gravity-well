import { GatewayApiError } from '../api/client';

/**
 * Returns true only for confirmed authentication/authorization rejections
 * (HTTP 401 Unauthorized or HTTP 403 Forbidden) from the gateway.
 */
export function isAuthGatewayError(err: unknown): boolean {
  return err instanceof GatewayApiError && (err.status === 401 || err.status === 403);
}

const NETWORK_ERROR_PATTERNS = [
  /^failed to fetch$/i,
  /^networkerror/i,
  /^load failed$/i,
  /^the internet connection appears to be offline/i,
  /^fetch failed$/i,
];

/**
 * Formats an unknown error into a concise, plain-language, single-line message
 * safe for user-facing banners and cards (no stack traces or internal prefixes).
 */
export function formatUserError(err: unknown, fallback: string): string {
  if (err instanceof GatewayApiError) {
    const clean = sanitizeErrorText(err.message);
    if (err.status === 401) {
      return clean || 'Authentication required (401). Please sign in again.';
    }
    if (err.status === 403) {
      return clean || 'Access denied (403). Your token does not have permission for this action.';
    }
    if (clean) {
      if (err.status >= 500 && !clean.includes(String(err.status))) {
        return `Gateway returned a temporary server error (${err.status}): ${clean}`;
      }
      return clean;
    }
    if (err.status >= 500) {
      return `Gateway returned a temporary server error (${err.status}).`;
    }
    return `Request failed (${err.status}).`;
  }

  if (err instanceof Error) {
    const firstLine = sanitizeErrorText(err.message);
    if (!firstLine) return fallback;
    if (NETWORK_ERROR_PATTERNS.some((re) => re.test(firstLine))) {
      return 'Unable to reach the gateway. Check that the service is running and reachable.';
    }
    return firstLine;
  }

  if (typeof err === 'string') {
    const clean = sanitizeErrorText(err);
    if (clean) return clean;
  }

  return fallback;
}

function sanitizeErrorText(raw: string | undefined | null): string {
  if (!raw) return '';
  const firstLine = raw.trim().split(/\r?\n/)[0]?.trim() ?? '';
  // Strip common JS internal error class prefixes like "TypeError: " or "Error: "
  const stripped = firstLine.replace(
    /^(?:TypeError|RangeError|SyntaxError|ReferenceError|AbortError|Error):\s*/i,
    ''
  );
  return stripped.trim();
}
