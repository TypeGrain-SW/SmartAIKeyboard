// Small HTTP helpers for the relay (#248, #278, #336, #257). The request's address headers are never
// read here; only the logs upload (logs-relay.js), the dev APK download (dev-relay.js) and the dumps
// read path (dumps-relay.js) read the address, each only to hash it for a limiter.

/** A JSON response that is never cached. */
export function json(status, body, headers = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store', ...headers },
  });
}

/** An error answer: {"error": reason}. */
export function error(status, reason, headers = {}) {
  return json(status, { error: reason }, headers);
}

/**
 * An error answer with a stable [code] the app turns into its own message (#278):
 * {"error": reason, "code": code}. The reason is for people reading logs; the app reads the code.
 */
export function codedError(status, code, reason, headers = {}) {
  return json(status, { error: reason, code }, headers);
}

/**
 * The checks every endpoint makes before its own: POST, a JSON content type, a body of at most
 * [maxBytes] in UTF-8, and valid JSON. Returns {input} (the parsed JSON) or {fail}: the status,
 * a stable code, the reason and any headers of the error answer.
 * @returns {Promise<{input: unknown} | {fail: {status: number, code: string, reason: string, headers?: Record<string, string>}}>}
 */
export async function readJsonBody(request, maxBytes) {
  if (request.method !== 'POST') return { fail: { status: 405, code: 'bad_request', reason: 'use POST', headers: { allow: 'POST' } } };
  if (mediaType(request) !== 'application/json') return { fail: { status: 415, code: 'bad_request', reason: 'content type must be application/json' } };
  const body = await readBodyCapped(request, maxBytes);
  if (body.tooLarge) return { fail: { status: 413, code: 'too_large', reason: `body is larger than ${maxBytes} bytes` } };
  if (body.text === null) return { fail: { status: 400, code: 'bad_request', reason: 'body is not UTF-8' } };
  try {
    return { input: JSON.parse(body.text) };
  } catch {
    return { fail: { status: 400, code: 'bad_request', reason: 'body is not valid JSON' } };
  }
}

/** The request's media type without parameters, lower case: "application/json". */
export function mediaType(request) {
  return (request.headers.get('content-type') ?? '').split(';')[0].trim().toLowerCase();
}

/**
 * The body as UTF-8 text, read up to [maxBytes]. A body larger than that, by its Content-Length
 * or by what actually arrives, is not read further: {tooLarge: true}. {text: null} when the bytes
 * are not UTF-8.
 * @returns {Promise<{tooLarge: true} | {tooLarge: false, text: string | null}>}
 */
export async function readBodyCapped(request, maxBytes) {
  const read = await readBytesCapped(request, maxBytes);
  if (read.tooLarge) return read;
  try {
    return { tooLarge: false, text: new TextDecoder('utf-8', { fatal: true }).decode(read.bytes) };
  } catch {
    return { tooLarge: false, text: null };
  }
}

/**
 * The body's bytes, read up to [maxBytes] (#336): {tooLarge: true} past that, by its Content-Length
 * or by what actually arrives.
 * @returns {Promise<{tooLarge: true} | {tooLarge: false, bytes: Uint8Array}>}
 */
export async function readBytesCapped(request, maxBytes) {
  const declared = Number(request.headers.get('content-length'));
  if (Number.isFinite(declared) && declared > maxBytes) return { tooLarge: true };
  if (request.body === null) return { tooLarge: false, bytes: new Uint8Array(0) };
  const reader = request.body.getReader();
  const chunks = [];
  let size = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    size += value.byteLength;
    if (size > maxBytes) {
      await reader.cancel();
      return { tooLarge: true };
    }
    chunks.push(value);
  }
  const bytes = new Uint8Array(size);
  let offset = 0;
  for (const chunk of chunks) {
    bytes.set(chunk, offset);
    offset += chunk.byteLength;
  }
  return { tooLarge: false, bytes };
}

/** SHA-256 of [bytes] (or of [bytes]' UTF-8 when it is a string), 64 hex digits. */
export async function sha256Hex(bytes) {
  const data = typeof bytes === 'string' ? new TextEncoder().encode(bytes) : bytes;
  const digest = await crypto.subtle.digest('SHA-256', data);
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, '0')).join('');
}

/** True when [limiter] lets [key] through; a missing binding (local runs) lets everything through. */
export async function allowed(limiter, key) {
  if (!limiter) return true;
  const { success } = await limiter.limit({ key });
  return success;
}

/**
 * Checks the read secret of the developer's read paths (#336 logs, #257 dumps): the header
 * `Authorization: Bearer <LOGS_READ_TOKEN>`, compared in constant time. Null when it matches, else the
 * 401 answer.
 */
export async function readAuthFailure(request, secret) {
  const auth = request.headers.get('authorization') ?? '';
  const token = auth.startsWith('Bearer ') ? auth.slice('Bearer '.length) : '';
  if (await sameSecret(token, secret)) return null;
  return codedError(401, 'unauthorized', 'a valid read token is needed', { 'www-authenticate': 'Bearer' });
}

/**
 * Whether [given] equals [expected], in a time that does not depend on where they differ: both are
 * hashed first, then every byte is compared. False when [expected] is empty.
 */
export async function sameSecret(given, expected) {
  if (!expected) return false;
  const hash = async (text) => new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text)));
  const [a, b] = await Promise.all([hash(given ?? ''), hash(expected)]);
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a[i] ^ b[i];
  return diff === 0;
}
