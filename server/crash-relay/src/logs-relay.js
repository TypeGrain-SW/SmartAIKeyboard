// Debug logs (#336): POST /v1/logs stores one gzipped log file from the app in R2, under
// logs/<level>/<installId>/<day>/<file> (level anon, words or full: logs.js LOG_LEVELS); GET /v1/logs
// lists them and GET /v1/logs/<level>/<installId>/<day>/<file> downloads one, for the developer only
// (the LOGS_READ_TOKEN secret). No key ships in the app: abuse is bounded by the caps (logs.js
// LOG_LIMITS), a per-minute limiter, and the daily cleanup.

import { codedError, json, mediaType, readBytesCapped, sameSecret } from './http.js';
import {
  LOG_DAYS, LOG_LIMITS, isListPrefix, isLogKey, logKey, looksGzipped, partsOf, secondsToNextDay, unpackedSize, utcDay,
  validateLogUpload,
} from './logs.js';
import {
  cleanupCursor, daySalt, deleteLogRowsBefore, deleteSaltsBefore, dropLogUpload, ipKeyOf, markLogStored, saveCleanupCursor,
  saveLogUpload,
} from './logs-store.js';

export const LOGS_PATH = '/v1/logs';
/** Rows of uploads are only for the daily limits: kept this many days. */
export const LOG_ROW_DAYS = 2;
/** Objects one cleanup run looks at: R2 lists 1000 a page. */
const CLEANUP_PAGES = 20;
const LIST_MAX = 1000;
const DAY_MS = 24 * 3600 * 1000;
const RETRY_AFTER = { 'retry-after': '60' };
const GZIP = 'application/gzip';

/** Whether [path] is the logs endpoint or one of its files. */
export function isLogsPath(path) {
  return path === LOGS_PATH || path.startsWith(`${LOGS_PATH}/`);
}

/** The logs endpoint: upload (POST), list and download (GET, with the secret). */
export async function handleLogs(request, env, deps) {
  const url = new URL(request.url);
  if (url.pathname === LOGS_PATH && request.method === 'POST') return upload(request, url, env, deps);
  if (request.method !== 'GET') return codedError(405, 'bad_request', 'use POST to upload, GET to read', { allow: url.pathname === LOGS_PATH ? 'GET, POST' : 'GET' });
  // The read path exists only once its secret is set; without it, or with a wrong one, nothing is said.
  if (!env.LOGS_READ_TOKEN) return codedError(404, 'not_found', 'not found');
  const auth = request.headers.get('authorization') ?? '';
  const token = auth.startsWith('Bearer ') ? auth.slice('Bearer '.length) : '';
  if (!(await sameSecret(token, env.LOGS_READ_TOKEN))) return codedError(401, 'unauthorized', 'a valid read token is needed', { 'www-authenticate': 'Bearer' });
  if (!env.LOGS) return codedError(503, 'unavailable', 'no log storage');
  return url.pathname === LOGS_PATH ? list(url, env) : download(url, env);
}

/**
 * Checks, then the per-minute limiter, then the daily limits and the count in one D1 statement, then
 * the file in R2. Only a valid upload uses up the limits. A file whose R2 write fails is not counted.
 *
 * An object is written once and never replaced (#336): its SHA-256 is kept with it (customMetadata
 * sha256) for as long as it lives, longer than the D1 rows. The same name with the same content again
 * (a retry whose answer was lost) is a 202 with nothing written; with other content, a 409 that keeps
 * the stored object. The write itself is conditional (If-None-Match: *), so two requests at once cannot
 * both write either.
 */
async function upload(request, url, env, deps) {
  if (mediaType(request) !== GZIP) return codedError(415, 'bad_request', `content type must be ${GZIP}`);
  const now = deps.now();
  const checked = validateLogUpload(url.searchParams, now);
  if (!checked.ok) return codedError(400, 'invalid', checked.reason);
  const read = await readBytesCapped(request, LOG_LIMITS.maxBodyBytes);
  if (read.tooLarge) return codedError(413, 'too_large', `body is larger than ${LOG_LIMITS.maxBodyBytes} bytes`);
  if (!looksGzipped(read.bytes)) return codedError(400, 'invalid', 'body is not gzip');
  const unpacked = await unpackedSize(read.bytes, LOG_LIMITS.maxUnpackedBytes);
  if (unpacked.invalid) return codedError(400, 'invalid', 'body is not a whole gzip stream');
  if (unpacked.tooLarge) return codedError(413, 'too_large', `the log is larger than ${LOG_LIMITS.maxUnpackedBytes} bytes unpacked`);
  if (!env.LOGS) return codedError(503, 'unavailable', 'this relay takes no logs');

  const { upload: entry } = checked;
  const key = logKey(entry);
  const day = utcDay(now);
  let ipKey;
  try {
    ipKey = await ipKeyOf(await daySalt(env.DB, day), request.headers.get('cf-connecting-ip') ?? 'unknown');
  } catch (e) {
    deps.log.warn(`crash-relay: log salt unavailable: ${e?.message ?? e}`);
    return codedError(503, 'unavailable', 'storage unavailable, try later', RETRY_AFTER);
  }
  if (!(await allowed(env.LOGS_LIMITER, `install:${entry.installId}`)) || !(await allowed(env.LOGS_LIMITER, `ip:${ipKey}`))) {
    return codedError(429, 'rate_limited', 'too many uploads this minute, try later', RETRY_AFTER);
  }
  const digest = await sha256Hex(read.bytes);
  const unavailable = (what, e) => {
    deps.log.warn(`crash-relay: ${what} failed: ${e?.message ?? e}`);
    return codedError(503, 'unavailable', 'storage unavailable, try later', RETRY_AFTER);
  };
  // Stored already, perhaps longer ago than the D1 rows go back: never counted or written again.
  try {
    const stored = await storedAnswer(env.LOGS, key, digest);
    if (stored) return stored;
  } catch (e) {
    return unavailable('reading a stored log', e);
  }
  const row = { key, installId: entry.installId, ipKey, day, received: now, bytes: read.bytes.byteLength };
  let saved;
  try {
    saved = await saveLogUpload(env.DB, row);
  } catch (e) {
    return unavailable('counting a log', e);
  }
  if (saved.conflict) return conflict();
  if (!saved.saved) return limited(saved.limit, now);
  let put;
  try {
    put = await env.LOGS.put(key, read.bytes, {
      httpMetadata: { contentType: GZIP },
      customMetadata: { appVersion: entry.appVersion, received: String(now), sha256: digest },
      onlyIf: new Headers({ 'if-none-match': '*' }),
    });
  } catch (e) {
    // A new file gives its place back, unless another request has stored it since (its row is then
    // marked with that request's time, or the object is there): only this request's own row goes.
    if (!saved.duplicate) await dropOwnRow(env, key, now).catch(() => {});
    return unavailable('storing a log', e);
  }
  // Another request stored this name first: the same content is this file, other content a conflict.
  if (put === null) {
    try {
      return (await storedAnswer(env.LOGS, key, digest)) ?? unavailable('storing a log', new Error('object vanished'));
    } catch (e) {
      return unavailable('reading a stored log', e);
    }
  }
  // The stored object is counted by a row marked as stored by this request, whatever happened to the
  // row the count made (a failed request at once may have taken it back).
  await markLogStored(env.DB, row).catch((e) => deps.log.warn(`crash-relay: marking a log stored failed: ${e?.message ?? e}`));
  return json(202, { key });
}

function conflict() {
  return codedError(409, 'conflict', 'another file is stored under this name');
}

/**
 * The answer for [key] when an object is stored under it: 202 when its content is [digest] (its sha256
 * metadata, or its bytes for an object stored before that was kept), else 409. Null when none is.
 */
async function storedAnswer(bucket, key, digest) {
  const head = await bucket.head(key);
  if (!head) return null;
  let stored = head.customMetadata?.sha256;
  if (!stored) {
    const object = await bucket.get(key);
    if (!object) return null;
    stored = await sha256Hex(new Uint8Array(await object.arrayBuffer()));
  }
  return stored === digest ? json(202, { key }) : conflict();
}

/** Takes back the row this request made for [key] at [received], unless an object is stored under [key] now. */
async function dropOwnRow(env, key, received) {
  if (await env.LOGS.head(key).catch(() => null)) return;
  await dropLogUpload(env.DB, key, received);
}

/** SHA-256 of [bytes], 64 hex digits. */
async function sha256Hex(bytes) {
  const digest = await crypto.subtle.digest('SHA-256', bytes);
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, '0')).join('');
}

/** The 429 of daily limit [limit]: the places come back at the next UTC midnight. */
function limited(limit, now) {
  const retryAfter = { 'retry-after': String(secondsToNextDay(now)) };
  if (limit === 'install') {
    return codedError(429, 'install_limit', `at most ${LOG_LIMITS.maxFilesPerInstallPerDay} files or ${LOG_LIMITS.maxBytesPerInstallPerDay} bytes a day from one install`, retryAfter);
  }
  if (limit === 'ip') return codedError(429, 'ip_limit', `at most ${LOG_LIMITS.maxFilesPerIpPerDay} files a day from one address`, retryAfter);
  return codedError(429, 'daily_cap', `the relay takes at most ${LOG_LIMITS.maxBytesPerDay} bytes of logs a day`, retryAfter);
}

/** True when [limiter] lets [key] through; a missing binding (local runs) lets everything through. */
async function allowed(limiter, key) {
  if (!limiter) return true;
  const { success } = await limiter.limit({ key });
  return success;
}

/**
 * GET /v1/logs?prefix=<level>/<installId>/<day>/&cursor=...&limit=...: one page of stored logs, oldest
 * key first: {objects: [{key, level, installId, day, size, uploaded, appVersion}], cursor} (cursor null
 * at the end).
 */
async function list(url, env) {
  const prefix = url.searchParams.get('prefix') ?? '';
  if (!isListPrefix(prefix)) return codedError(400, 'invalid', 'prefix must be <level>/<installId>/<day>/ or a start of it');
  const limit = Math.min(LIST_MAX, Math.max(1, Number(url.searchParams.get('limit')) || LIST_MAX));
  const cursor = url.searchParams.get('cursor') || undefined;
  const page = await env.LOGS.list({ prefix: `logs/${prefix}`, cursor, limit, include: ['customMetadata'] });
  const objects = page.objects.filter((o) => isLogKey(o.key)).map((o) => ({
    key: o.key,
    ...partsOf(o.key),
    size: o.size,
    uploaded: o.uploaded.getTime(),
    appVersion: o.customMetadata?.appVersion ?? null,
  }));
  return json(200, { objects, cursor: page.truncated ? page.cursor : null });
}

/** GET /v1/logs/<level>/<installId>/<day>/<file>: the gzipped file as it was sent. */
async function download(url, env) {
  let key;
  try {
    key = `logs/${decodeURIComponent(url.pathname.slice(LOGS_PATH.length + 1))}`;
  } catch {
    return codedError(400, 'invalid', 'not a log key');
  }
  if (!isLogKey(key)) return codedError(400, 'invalid', 'not a log key');
  const object = await env.LOGS.get(key);
  if (!object) return codedError(404, 'not_found', 'no such log');
  return new Response(object.body, {
    status: 200,
    headers: { 'content-type': GZIP, 'cache-control': 'no-store', 'content-length': String(object.size) },
  });
}

/**
 * The cron trigger's log work: deletes R2 logs older than LOG_DAYS (in case the bucket's lifecycle
 * rule is missing), the rows older than LOG_ROW_DAYS, and the salts of days before yesterday. Each
 * part on its own; a failure is logged and the next part still runs.
 */
export async function logsCron(env, deps) {
  const now = deps.now();
  if (env.LOGS) {
    try {
      const count = await deleteOldLogs(env.LOGS, env.DB, now - LOG_DAYS * DAY_MS);
      deps.log.info(`crash-relay: deleted ${count} old logs`);
    } catch (e) {
      deps.log.warn(`crash-relay: log cleanup failed: ${e?.message ?? e}`);
    }
  }
  try {
    await deleteLogRowsBefore(env.DB, now - LOG_ROW_DAYS * DAY_MS);
    await deleteSaltsBefore(env.DB, utcDay(now - DAY_MS));
  } catch (e) {
    deps.log.warn(`crash-relay: log rows cleanup failed: ${e?.message ?? e}`);
  }
}

/**
 * Deletes the objects under logs/ uploaded before [before] (ms), up to CLEANUP_PAGES pages a run. A run
 * goes on from where the last one stopped (the cursor kept in D1) and the run that reaches the end of
 * the list sends the next one back to the first key, so every old file is reached within a few runs
 * however many live files come before it.
 */
async function deleteOldLogs(bucket, db, before) {
  let cursor = (await cleanupCursor(db).catch(() => null)) ?? undefined;
  let count = 0;
  for (let page = 0; page < CLEANUP_PAGES; page++) {
    const listed = await listFrom(bucket, cursor);
    const old = listed.objects.filter((o) => o.uploaded.getTime() < before).map((o) => o.key);
    if (old.length > 0) await bucket.delete(old);
    count += old.length;
    cursor = listed.truncated ? listed.cursor : undefined;
    if (!cursor) break;
  }
  await saveCleanupCursor(db, cursor ?? null);
  return count;
}

/** One page of logs/ from [cursor]; a cursor R2 no longer takes starts again from the first key. */
async function listFrom(bucket, cursor) {
  const options = { prefix: 'logs/', limit: LIST_MAX };
  if (!cursor) return bucket.list(options);
  try {
    return await bucket.list({ ...options, cursor });
  } catch {
    return bucket.list(options);
  }
}
