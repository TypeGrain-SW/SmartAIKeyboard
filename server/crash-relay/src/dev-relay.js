// Dev builds (#338): CI (.github/workflows/dev-build.yml) puts each development APK in R2 (binding DEV,
// bucket typegrain-dev) as dev/<versionCode>.apk, its sha256sum line as dev/<versionCode>.apk.sha256,
// and then dev/latest.json, which names the newest. The app's Debug mode reads GET /v1/dev/latest and
// downloads GET /v1/dev/<versionCode>.apk with no token: dev APKs are debug builds of public source.
// Downloads are limited per address (DEV_LIMITER, keyed by a hash of it); the daily cron keeps the
// newest DEV_KEEP builds.
//
// One newest build per application id (#456): dev/latest.json (GET /v1/dev/latest) is the old id's,
// which installs made before the move read, and dev/latest-<id>.json (GET /v1/dev/latest-<id>) any
// other id's. The build files share one numbering (tools/dev_release.sh), so they stay side by side.

import { codedError } from './http.js';

export const DEV_PATH = '/v1/dev';
/** Builds the cron keeps, newest first by versionCode; older ones are deleted. */
export const DEV_KEEP = 30;
const PREFIX = 'dev/';
/** An application id: dot-separated lowercase Java names, as Android ids are written here. */
const APP_ID = '[a-z][a-z0-9_]*(?:\\.[a-z][a-z0-9_]*)+';
const LATEST_NAME = new RegExp(`^latest(?:-(${APP_ID}))?$`);
const LATEST_STORED = new RegExp(`^${PREFIX}latest(?:-${APP_ID})?\\.json$`);
const APK_TYPE = 'application/vnd.android.package-archive';
/** A versionCode as CI makes it (tools/dev_release.sh): digits, no leading zero, within Android's int. */
const CODE = '[1-9][0-9]{0,9}';
const FILE = new RegExp(`^(${CODE})\\.apk(\\.sha256)?$`);
const STORED = new RegExp(`^${PREFIX}(${CODE})\\.apk(?:\\.sha256)?$`);
/** latest.json changes with every build: phones may reuse it a minute. A build's files never change. */
const LATEST_CACHE = 'public, max-age=60';
const BUILD_CACHE = 'public, max-age=31536000, immutable';
const RETRY_AFTER = { 'retry-after': '60' };
const LIST_MAX = 1000;

/** Whether [path] is the dev builds endpoint or one of its files. */
export function isDevPath(path) {
  return path === DEV_PATH || path.startsWith(`${DEV_PATH}/`);
}

/**
 * GET (or HEAD) /v1/dev/latest, /v1/dev/latest-<applicationId>, /v1/dev/<versionCode>.apk and
 * /v1/dev/<versionCode>.apk.sha256.
 */
export async function handleDev(request, env) {
  if (request.method !== 'GET' && request.method !== 'HEAD') return codedError(405, 'bad_request', 'use GET', { allow: 'GET, HEAD' });
  const name = new URL(request.url).pathname.slice(DEV_PATH.length + 1);
  if (LATEST_NAME.test(name)) return serve(request, env, `${PREFIX}${name}.json`, 'application/json; charset=utf-8', LATEST_CACHE);
  const file = FILE.exec(name);
  if (!file) return codedError(404, 'not_found', 'not found');
  if (file[2]) return serve(request, env, `${PREFIX}${name}`, 'text/plain; charset=utf-8', BUILD_CACHE);
  // Only the APK itself is limited: it is the large one, and the one a flood would aim at.
  if (!(await allowed(env.DEV_LIMITER, `ip:${await addressKey(request)}`))) {
    return codedError(429, 'rate_limited', 'too many downloads this minute, try later', RETRY_AFTER);
  }
  return serve(request, env, `${PREFIX}${name}`, APK_TYPE, BUILD_CACHE);
}

/**
 * The object [key] of the DEV bucket as [type], streamed, with [cache] and its ETag; a matching
 * If-None-Match is a 304. A relay without the bucket, or without the object, has no such build: 404.
 */
async function serve(request, env, key, type, cache) {
  if (!env.DEV) return codedError(404, 'not_found', 'this relay has no dev builds');
  const object = await env.DEV.get(key);
  if (!object) return codedError(404, 'not_found', LATEST_STORED.test(key) ? 'no dev build published' : 'no such build');
  const headers = { 'content-type': type, 'cache-control': cache, 'content-length': String(object.size) };
  if (object.httpEtag) headers.etag = object.httpEtag;
  if (object.httpEtag && request.headers.get('if-none-match') === object.httpEtag) {
    await object.body?.cancel?.();
    delete headers['content-length'];
    return new Response(null, { status: 304, headers });
  }
  if (request.method === 'HEAD') {
    await object.body?.cancel?.();
    return new Response(null, { status: 200, headers });
  }
  return new Response(object.body, { status: 200, headers });
}

/**
 * The rate limiter's key for the request's address: a SHA-256 of it, never the address itself. It
 * lives only in the limiter, for its minute; the relay stores nothing of a download.
 */
async function addressKey(request) {
  const address = request.headers.get('cf-connecting-ip') ?? 'unknown';
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(`typegrain-dev:${address}`));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, '0')).join('');
}

/** True when [limiter] lets [key] through; a missing binding (local runs) lets everything through. */
async function allowed(limiter, key) {
  if (!limiter) return true;
  const { success } = await limiter.limit({ key });
  return success;
}

/**
 * The cron trigger's dev work: keeps the DEV_KEEP newest builds by versionCode, and the ones every
 * latest*.json names whatever their number, and deletes the APKs and checksums of the others. Other
 * keys under dev/ are left alone. A failure is logged; the next day's run tries again.
 */
export async function devCron(env, deps) {
  if (!env.DEV) return;
  try {
    const count = await deleteOldBuilds(env.DEV);
    deps.log.info(`crash-relay: deleted ${count} old dev build files`);
  } catch (e) {
    deps.log.warn(`crash-relay: dev build cleanup failed: ${e?.message ?? e}`);
  }
}

async function deleteOldBuilds(bucket) {
  const keysByCode = new Map();
  const latestKeys = [];
  let cursor;
  do {
    const page = await bucket.list({ prefix: PREFIX, cursor, limit: LIST_MAX });
    for (const { key } of page.objects) {
      if (LATEST_STORED.test(key)) latestKeys.push(key);
      const match = STORED.exec(key);
      if (!match) continue;
      const code = Number(match[1]);
      keysByCode.set(code, [...(keysByCode.get(code) ?? []), key]);
    }
    cursor = page.truncated ? page.cursor : undefined;
  } while (cursor);
  const keep = new Set([...keysByCode.keys()].sort((a, b) => b - a).slice(0, DEV_KEEP));
  for (const key of latestKeys) {
    const latest = await latestCode(bucket, key);
    if (latest !== null) keep.add(latest);
  }
  const old = [...keysByCode].filter(([code]) => !keep.has(code)).flatMap(([, keys]) => keys);
  for (let i = 0; i < old.length; i += LIST_MAX) await bucket.delete(old.slice(i, i + LIST_MAX));
  return old.length;
}

/** The versionCode the latest file [key] names, or null when there is none or it cannot be read. */
async function latestCode(bucket, key) {
  try {
    const object = await bucket.get(key);
    if (!object) return null;
    const code = JSON.parse(new TextDecoder().decode(await object.arrayBuffer())).versionCode;
    return Number.isSafeInteger(code) && code > 0 ? code : null;
  } catch {
    return null;
  }
}
