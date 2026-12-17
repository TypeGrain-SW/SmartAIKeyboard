import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { createRelay, DEV_KEEP } from '../src/relay.js';
import { fakeD1, fakeLimiter, fakeContext, fakeGithub, fakeR2 } from './fakes.js';
import { NOW } from './samples.js';

// GET /v1/dev/latest and /v1/dev/<versionCode>.apk (#338): dev builds from R2, with no token.

const BASE = 'https://crash-relay.example.workers.dev';
const APK = new TextEncoder().encode('PK\u0003\u0004 a dev build');

/** latest.json as dev-build.yml writes it for build [code]. */
function latestJson(code, bytes = APK) {
  return JSON.stringify({
    versionCode: code,
    versionName: `dev-${code}-8e3cc50`,
    commit: '8e3cc5000000000000000000000000000000abcd',
    notes: 'master, commit 8e3cc50',
    sha256: createHash('sha256').update(bytes).digest('hex'),
    size: bytes.byteLength,
    url: `/v1/dev/${code}.apk`,
  });
}

function setup({ env = {}, limiter = fakeLimiter() } = {}) {
  const logs = [];
  const log = { warn: (...args) => logs.push(args.join(' ')), info: (...args) => logs.push(args.join(' ')) };
  const relay = createRelay({ fetch: fakeGithub().fetch, now: () => NOW, log });
  const fullEnv = { DB: fakeD1(), DEV: fakeR2({ now: () => NOW }), DEV_LIMITER: limiter, ...env };
  /** Puts build [code] in the bucket as CI does: the APK, its checksum, then latest.json. */
  async function publish(code, { latest = true } = {}) {
    await fullEnv.DEV.put(`dev/${code}.apk`, APK);
    await fullEnv.DEV.put(`dev/${code}.apk.sha256`, `${createHash('sha256').update(APK).digest('hex')}  ${code}.apk\n`);
    if (latest) await fullEnv.DEV.put('dev/latest.json', latestJson(code));
  }
  async function get(path, { method = 'GET', ip = '203.0.113.7', headers = {} } = {}) {
    const ctx = fakeContext();
    const response = await relay.fetch(new Request(`${BASE}${path}`, { method, headers: { 'cf-connecting-ip': ip, ...headers } }), fullEnv, ctx);
    await ctx.settle();
    return response;
  }
  async function cron() {
    const ctx = fakeContext();
    await relay.scheduled({ scheduledTime: NOW }, fullEnv, ctx);
    await ctx.settle();
  }
  return { env: fullEnv, logs, publish, get, cron };
}

test('latest answers latest.json as CI wrote it, cached a minute', async () => {
  const { publish, get } = setup();
  await publish(29951445);
  const response = await get('/v1/dev/latest');
  assert.equal(response.status, 200);
  assert.equal(response.headers.get('content-type'), 'application/json; charset=utf-8');
  assert.equal(response.headers.get('cache-control'), 'public, max-age=60');
  assert.ok(response.headers.get('etag'));
  const body = await response.json();
  assert.equal(body.versionCode, 29951445);
  assert.equal(body.url, '/v1/dev/29951445.apk');
  assert.equal(body.size, APK.byteLength);
});

test('each application id has its own latest; the old id keeps /v1/dev/latest (#456)', async () => {
  const { env, publish, get } = setup();
  await publish(29951445); // the old id's
  await env.DEV.put('dev/29951446.apk', APK);
  await env.DEV.put('dev/latest-com.typegrain.keyboard.json', latestJson(29951446));
  assert.equal((await (await get('/v1/dev/latest')).json()).versionCode, 29951445);
  const own = await get('/v1/dev/latest-com.typegrain.keyboard');
  assert.equal(own.status, 200);
  assert.equal(own.headers.get('cache-control'), 'public, max-age=60');
  assert.equal((await own.json()).versionCode, 29951446);
  const none = await get('/v1/dev/latest-com.example.other');
  assert.equal(none.status, 404);
  assert.equal((await none.json()).error, 'no dev build published');
  for (const path of ['/v1/dev/latest-', '/v1/dev/latest-Com.Typegrain', '/v1/dev/latest-typegrain', '/v1/dev/latest-a..b', '/v1/dev/latest-a.b/c']) {
    assert.equal((await get(path)).status, 404, path);
  }
});

test('the cron keeps the build every latest names (#456)', async () => {
  const { env, publish, cron } = setup();
  await publish(29940000);
  await env.DEV.put('dev/29940001.apk', APK);
  await env.DEV.put('dev/latest-com.typegrain.keyboard.json', latestJson(29940001));
  for (let i = 1; i <= DEV_KEEP + 2; i++) await publish(29950000 + i, { latest: false });
  await cron();
  assert.ok(env.DEV.objects.has('dev/29940000.apk'));
  assert.ok(env.DEV.objects.has('dev/29940001.apk'));
  assert.ok(!env.DEV.objects.has('dev/29950001.apk'));
});

test('with no build published, or no bucket, latest is a 404: the app falls back', async () => {
  const empty = await setup().get('/v1/dev/latest');
  assert.equal(empty.status, 404);
  assert.equal((await empty.json()).code, 'not_found');
  const noBucket = await setup({ env: { DEV: undefined } }).get('/v1/dev/latest');
  assert.equal(noBucket.status, 404);
  assert.equal((await noBucket.json()).code, 'not_found');
});

test('the APK streams from R2 with its type, size and a year of caching', async () => {
  const { publish, get } = setup();
  await publish(29951445);
  const response = await get('/v1/dev/29951445.apk');
  assert.equal(response.status, 200);
  assert.equal(response.headers.get('content-type'), 'application/vnd.android.package-archive');
  assert.equal(response.headers.get('content-length'), String(APK.byteLength));
  assert.equal(response.headers.get('cache-control'), 'public, max-age=31536000, immutable');
  assert.deepEqual(new Uint8Array(await response.arrayBuffer()), APK);
});

test('the checksum file is served too, as text', async () => {
  const { publish, get } = setup();
  await publish(29951445);
  const response = await get('/v1/dev/29951445.apk.sha256');
  assert.equal(response.status, 200);
  assert.equal(response.headers.get('content-type'), 'text/plain; charset=utf-8');
  assert.match(await response.text(), /^[0-9a-f]{64} {2}29951445\.apk\n$/);
});

test('a matching If-None-Match is a 304 without a body; HEAD has no body', async () => {
  const { publish, get } = setup();
  await publish(29951445);
  const etag = (await get('/v1/dev/29951445.apk')).headers.get('etag');
  const again = await get('/v1/dev/29951445.apk', { headers: { 'if-none-match': etag } });
  assert.equal(again.status, 304);
  assert.equal(await again.text(), '');
  const head = await get('/v1/dev/29951445.apk', { method: 'HEAD' });
  assert.equal(head.status, 200);
  assert.equal(head.headers.get('content-length'), String(APK.byteLength));
  assert.equal(await head.text(), '');
});

test('a build that is not there, or a name that is not a build, is a 404', async () => {
  const { publish, get } = setup();
  await publish(29951445);
  for (const path of [
    '/v1/dev/29951446.apk', '/v1/dev/029951445.apk', '/v1/dev/29951445.APK', '/v1/dev/../latest.json',
    '/v1/dev/latest.json', '/v1/dev/x.apk', '/v1/dev/29951445.apk.sha256.x', '/v1/dev', '/v1/dev/',
    '/v1/dev/12345678901.apk',
  ]) {
    const response = await get(path);
    assert.equal(response.status, 404, path);
  }
});

test('only GET and HEAD', async () => {
  const { publish, get } = setup();
  await publish(29951445);
  for (const method of ['POST', 'PUT', 'DELETE']) {
    const response = await get('/v1/dev/29951445.apk', { method });
    assert.equal(response.status, 405, method);
    assert.equal(response.headers.get('allow'), 'GET, HEAD');
  }
});

test('APK downloads are limited per address, which the limiter sees only hashed', async () => {
  const limiter = fakeLimiter(2);
  const { publish, get } = setup({ limiter });
  await publish(29951445);
  assert.equal((await get('/v1/dev/29951445.apk')).status, 200);
  assert.equal((await get('/v1/dev/29951445.apk')).status, 200);
  const limited = await get('/v1/dev/29951445.apk');
  assert.equal(limited.status, 429);
  assert.equal(limited.headers.get('retry-after'), '60');
  assert.equal((await limited.json()).code, 'rate_limited');
  // Another address is not held back, and latest is not limited.
  assert.equal((await get('/v1/dev/29951445.apk', { ip: '198.51.100.9' })).status, 200);
  assert.equal((await get('/v1/dev/latest')).status, 200);
  assert.equal(limiter.keys.length, 4);
  assert.ok(limiter.keys.every((k) => /^ip:[0-9a-f]{64}$/.test(k)));
  assert.ok(!limiter.keys.join().includes('203.0.113.7'));
});

test('an R2 failure is a 500 with a code, logged', async () => {
  const { get, logs } = setup({ env: { DEV: fakeR2({ failing: ['get'] }) } });
  const response = await get('/v1/dev/latest');
  assert.equal(response.status, 500);
  assert.equal((await response.json()).code, 'internal');
  assert.ok(logs.some((l) => l.includes('request failed')));
});

test(`the cron keeps the ${DEV_KEEP} newest builds and deletes the files of older ones`, async () => {
  const { publish, env, cron } = setup();
  const first = 29950000;
  const total = DEV_KEEP + 5;
  for (let i = 0; i < total; i++) await publish(first + i);
  await env.DEV.put('dev/notes.txt', 'not a build');
  await cron();
  const codes = new Set([...env.DEV.objects.keys()].map((k) => /^dev\/(\d+)\.apk/.exec(k)?.[1]).filter(Boolean).map(Number));
  assert.equal(codes.size, DEV_KEEP);
  assert.equal(Math.min(...codes), first + total - DEV_KEEP);
  assert.ok(!env.DEV.objects.has(`dev/${first}.apk`));
  assert.ok(!env.DEV.objects.has(`dev/${first}.apk.sha256`));
  assert.ok(env.DEV.objects.has(`dev/${first + total - 1}.apk.sha256`));
  // Other keys under dev/ stay, latest.json among them.
  assert.ok(env.DEV.objects.has('dev/latest.json'));
  assert.ok(env.DEV.objects.has('dev/notes.txt'));
});

test('the cron never deletes the build latest.json names, even an older one', async () => {
  const { publish, env, cron } = setup();
  await publish(29940000);
  for (let i = 1; i <= DEV_KEEP + 2; i++) await publish(29950000 + i, { latest: false });
  await cron();
  assert.ok(env.DEV.objects.has('dev/29940000.apk'));
  assert.ok(!env.DEV.objects.has('dev/29950001.apk'));
  assert.ok(!env.DEV.objects.has('dev/29950002.apk'));
  assert.ok(env.DEV.objects.has('dev/29950003.apk'));
});

test('the cron does nothing without the bucket, and logs a failure without throwing', async () => {
  await setup({ env: { DEV: undefined } }).cron();
  const { cron, logs } = setup({ env: { DEV: fakeR2({ failing: ['list'] }) } });
  await cron();
  assert.ok(logs.some((l) => l.includes('dev build cleanup failed')));
});
