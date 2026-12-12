// Crash dumps (#257): the dump of a crash report is kept in R2 (binding LOGS, bucket typegrain-logs)
// under dumps/<day>/<signature>/<reportId>.txt, never in a git repository. The developer's hourly check
// lists them with GET /v1/dumps, reads one with GET /v1/dumps/<day>/<signature>/<reportId>.txt, and
// deletes it with DELETE on the same path once it is processed; all three need the logs' read secret
// (LOGS_READ_TOKEN). The daily cron deletes any dump that arrived more than DUMP_DAYS ago, also those
// the check never processed, and the bucket's lifecycle rule on dumps/ is the backstop (README.md).
//
// The arrival day leads the key, so a list goes oldest day first and the cleanup reaches the old dumps
// in its first pages, without a cursor kept between runs.

import { allowed, codedError, json, readAuthFailure, sha256Hex } from './http.js';
import { dumpFile } from './github.js';
import { utcDay } from './logs.js';
import { dropDumpsBefore, dropStoredDump, dumpsWaiting } from './store.js';

export const DUMPS_PATH = '/v1/dumps';
/** A dump is deleted at most this many days after it arrived, processed or not. */
export const DUMP_DAYS = 30;
/** Dumps still in D1 (their R2 write failed) that one cron run stores, oldest first. */
export const DUMP_RETRIES_PER_RUN = 20;
/** Pages of 1000 keys one cleanup run looks at; the oldest days come first. */
const CLEANUP_PAGES = 10;
const LIST_MAX = 1000;
const DAY_MS = 24 * 3600 * 1000;
const PREFIX = 'dumps/';
const TEXT = 'text/plain; charset=utf-8';
const RETRY_AFTER = { 'retry-after': '60' };
const DAY = '\\d{4}-\\d{2}-\\d{2}';
const SIGNATURE = '[0-9a-f]{64}';
/** A report id: the relay's UUID (crypto.randomUUID), or the tests' "d-1". */
const REPORT_ID = '[A-Za-z0-9-]{1,64}';
const KEY = new RegExp(`^${PREFIX}(${DAY})/(${SIGNATURE})/(${REPORT_ID})\\.txt$`);
/** A list prefix after dumps/: nothing, a day, or a day and a signature. */
const LIST_PREFIX = new RegExp(`^(?:${DAY}/(?:${SIGNATURE}/)?)?$`);

/** Whether [path] is the dumps read path or one of its dumps. */
export function isDumpsPath(path) {
  return path === DUMPS_PATH || path.startsWith(`${DUMPS_PATH}/`);
}

/** The R2 key of the dump of report [id] of [signature], received at [received] (ms). */
export function dumpKey(signature, id, received) {
  return `${PREFIX}${utcDay(received)}/${signature}/${id}.txt`;
}

/**
 * Stores the dump of report [job] in [bucket], written once and never replaced: the write is
 * conditional (If-None-Match: *), and the dump's SHA-256 is kept with it. The same dump again (a cron
 * retry after a request that wrote it but could not drop it from D1) changes nothing; another dump under
 * the name throws and leaves the stored one. Returns the key.
 * @param {R2Bucket} bucket
 * @param {{report: import('./validate.js').CrashReport, signature: string, id: string, received: number}} job
 */
export async function storeDump(bucket, { report, signature, id, received }) {
  const key = dumpKey(signature, id, received);
  const bytes = new TextEncoder().encode(dumpFile(report, signature, id, received));
  const digest = await sha256Hex(bytes);
  const put = await bucket.put(key, bytes, {
    httpMetadata: { contentType: TEXT },
    customMetadata: { signature, reportId: id, appVersion: report.appVersion, received: String(received), sha256: digest },
    onlyIf: new Headers({ 'if-none-match': '*' }),
  });
  if (put !== null) return key;
  const head = await bucket.head(key);
  if (head?.customMetadata?.sha256 === digest) return key;
  throw new Error(`another dump is stored under ${key}; it is kept`);
}

/**
 * The dumps read path, for the developer's hourly check only. The order of the checks follows the
 * logs' read path: the method, then whether the secret is set at all (404 when not: the path does not
 * exist), then the per-address limiter (so wrong tokens cannot be tried fast), then the token (401).
 */
export async function handleDumps(request, env) {
  const url = new URL(request.url);
  const isList = url.pathname === DUMPS_PATH;
  if (request.method !== 'GET' && (isList || request.method !== 'DELETE')) {
    return isList
      ? codedError(405, 'bad_request', 'use GET to list', { allow: 'GET' })
      : codedError(405, 'bad_request', 'use GET to read, DELETE once processed', { allow: 'GET, DELETE' });
  }
  if (!env.LOGS_READ_TOKEN) return codedError(404, 'not_found', 'not found');
  if (!(await allowed(env.LOGS_LIMITER, `dumps:${await addressKey(request)}`))) {
    return codedError(429, 'rate_limited', 'too many requests this minute, try later', RETRY_AFTER);
  }
  const refused = await readAuthFailure(request, env.LOGS_READ_TOKEN);
  if (refused) return refused;
  if (!env.LOGS) return codedError(503, 'unavailable', 'no dump storage');
  if (isList) return list(url, env.LOGS);
  const key = keyOf(url);
  if (key === null) return codedError(400, 'invalid', 'not a dump key');
  return request.method === 'DELETE' ? remove(env, key) : download(env.LOGS, key);
}

/** The dump key a read path names, or null when it names none. */
function keyOf(url) {
  let key;
  try {
    key = `${PREFIX}${decodeURIComponent(url.pathname.slice(DUMPS_PATH.length + 1))}`;
  } catch {
    return null;
  }
  return KEY.test(key) ? key : null;
}

/**
 * GET /v1/dumps?prefix=<day>/<signature>/&cursor=...&limit=...: one page of stored dumps, oldest day
 * first: {objects: [{key, day, signature, id, size, uploaded, received, appVersion}], cursor} (cursor
 * null at the end).
 */
async function list(url, bucket) {
  const prefix = url.searchParams.get('prefix') ?? '';
  if (!LIST_PREFIX.test(prefix)) return codedError(400, 'invalid', 'prefix must be <yyyy-mm-dd>/<signature>/ or a start of it');
  const limit = Math.min(LIST_MAX, Math.max(1, Number(url.searchParams.get('limit')) || LIST_MAX));
  const cursor = url.searchParams.get('cursor') || undefined;
  const page = await bucket.list({ prefix: `${PREFIX}${prefix}`, cursor, limit, include: ['customMetadata'] });
  const objects = page.objects.flatMap((o) => {
    const parts = KEY.exec(o.key);
    if (!parts) return [];
    return [{
      key: o.key,
      day: parts[1],
      signature: parts[2],
      id: parts[3],
      size: o.size,
      uploaded: o.uploaded.getTime(),
      received: receivedOf(o),
      appVersion: o.customMetadata?.appVersion ?? null,
    }];
  });
  return json(200, { objects, cursor: page.truncated ? page.cursor : null });
}

/** GET /v1/dumps/<day>/<signature>/<id>.txt: the dump's text. */
async function download(bucket, key) {
  const object = await bucket.get(key);
  if (!object) return codedError(404, 'not_found', 'no such dump');
  return new Response(object.body, {
    status: 200,
    headers: { 'content-type': TEXT, 'cache-control': 'no-store', 'content-length': String(object.size) },
  });
}

/**
 * DELETE /v1/dumps/<day>/<signature>/<id>.txt, once the dump is processed: 204, or 404 when it is gone
 * already. The report's copy in D1 goes first: a request that wrote the dump to R2 but could not drop
 * it from D1 leaves one there, and the cron would store it again after this delete. When D1 fails the
 * dump stays in R2 (503), so the next check deletes it again.
 */
async function remove(env, key) {
  const bucket = env.LOGS;
  if (!(await bucket.head(key))) return codedError(404, 'not_found', 'no such dump');
  try {
    await dropStoredDump(env.DB, KEY.exec(key)[3]);
  } catch {
    return codedError(503, 'unavailable', 'could not delete the dump now, try later', RETRY_AFTER);
  }
  await bucket.delete(key);
  return new Response(null, { status: 204, headers: { 'cache-control': 'no-store' } });
}

/** When a listed dump arrived: its received metadata, else its upload time. */
function receivedOf(object) {
  const received = Number(object.customMetadata?.received);
  return Number.isFinite(received) && received > 0 ? received : object.uploaded.getTime();
}

/**
 * The rate limiter's key for the request's address: a SHA-256 of it, never the address itself. It
 * lives only in the limiter, for its minute; nothing of a read is stored.
 */
async function addressKey(request) {
  return sha256Hex(`typegrain-dumps:${request.headers.get('cf-connecting-ip') ?? 'unknown'}`);
}

/**
 * The cron trigger's dump work, each part on its own (a failure is logged and the next part runs):
 * - drops from D1 the dumps of reports that arrived more than DUMP_DAYS ago and never reached R2;
 * - stores in R2 up to DUMP_RETRIES_PER_RUN dumps still waiting in D1, oldest first;
 * - deletes from R2 the dumps that arrived more than DUMP_DAYS ago (in case the hourly check did not
 *   process them, or the bucket's lifecycle rule is missing).
 */
export async function dumpsCron(env, deps) {
  const before = deps.now() - DUMP_DAYS * DAY_MS;
  try {
    const count = await dropDumpsBefore(env.DB, before);
    deps.log.info(`crash-relay: dropped ${count} old dumps from D1`);
  } catch (e) {
    deps.log.warn(`crash-relay: dropping old dumps from D1 failed: ${e?.message ?? e}`);
  }
  if (!env.LOGS) return;
  try {
    const count = await storeWaitingDumps(env, before);
    deps.log.info(`crash-relay: stored ${count} waiting dumps`);
  } catch (e) {
    deps.log.warn(`crash-relay: storing waiting dumps failed: ${e?.message ?? e}`);
  }
  try {
    const count = await deleteOldDumps(env.LOGS, before);
    deps.log.info(`crash-relay: deleted ${count} old dumps`);
  } catch (e) {
    deps.log.warn(`crash-relay: dump cleanup failed: ${e?.message ?? e}`);
  }
}

/** Stores the dumps still in D1 that arrived at or after [since]; stops at the first failure. */
async function storeWaitingDumps(env, since) {
  const waiting = await dumpsWaiting(env.DB, since, DUMP_RETRIES_PER_RUN);
  let count = 0;
  for (const job of waiting) {
    await storeDump(env.LOGS, job);
    await dropStoredDump(env.DB, job.id);
    count++;
  }
  return count;
}

/**
 * Deletes the dumps that arrived before [before] (ms). Keys start with the arrival day, so the list
 * goes oldest first and stops at the first key of a later day than [before]'s: every key after it is
 * newer. Up to CLEANUP_PAGES pages a run; more old dumps than that are still first in the next run.
 */
async function deleteOldDumps(bucket, before) {
  const lastDay = utcDay(before);
  let cursor;
  let count = 0;
  for (let page = 0; page < CLEANUP_PAGES; page++) {
    const listed = await bucket.list({ prefix: PREFIX, cursor, limit: LIST_MAX, include: ['customMetadata'] });
    const old = listed.objects.filter((o) => receivedOf(o) < before).map((o) => o.key);
    if (old.length > 0) await bucket.delete(old);
    count += old.length;
    const pastLastDay = listed.objects.some((o) => (KEY.exec(o.key)?.[1] ?? '') > lastDay);
    if (pastLastDay || !listed.truncated) break;
    cursor = listed.cursor;
  }
  return count;
}
