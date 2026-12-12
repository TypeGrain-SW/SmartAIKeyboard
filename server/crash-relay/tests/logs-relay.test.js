import { test } from 'node:test';
import assert from 'node:assert/strict';
import { gzipSync, gunzipSync } from 'node:zlib';
import { createHash, randomBytes } from 'node:crypto';
import { createRelay, LOG_DAYS, LOG_ROW_DAYS } from '../src/relay.js';
import { LOG_LIMITS } from '../src/logs.js';
import { fakeD1, brokenD1, fakeLimiter, fakeContext, fakeGithub, fakeR2 } from './fakes.js';
import { NOW } from './samples.js';

// POST /v1/logs and its read path (#336): debug logs from the app, stored in R2 per level and install id.

const BASE = 'https://crash-relay.example.workers.dev';
const DAY_MS = 24 * 3600_000;
const INSTALL = '0f8fad5b-d9cb-469f-a165-70867728950e';
const OTHER_INSTALL = '7c9e6679-7425-40de-944b-e07fc1f90ae7';
const READ_TOKEN = 'read-secret-for-tests';
const LOG_TEXT = '{"t":1,"e":"log_start","app":"1.0.0 (build 10000)"}\n{"t":2,"e":"key","k":"a"}\n';

/** The day of [ms] as yyyy-mm-dd (UTC). */
const dayOf = (ms) => new Date(ms).toISOString().slice(0, 10);

function setup({ env = {}, now = NOW, r2 } = {}) {
  const logs = [];
  const log = { warn: (...args) => logs.push(args.join(' ')), info: (...args) => logs.push(args.join(' ')) };
  const clock = { now };
  const relay = createRelay({ fetch: fakeGithub().fetch, now: () => clock.now, log });
  const fullEnv = {
    DB: fakeD1(),
    LOGS: r2 ?? fakeR2({ now: () => clock.now }),
    LOGS_LIMITER: fakeLimiter(),
    INSTALL_LIMITER: fakeLimiter(),
    GLOBAL_LIMITER: fakeLimiter(),
    LOGS_READ_TOKEN: READ_TOKEN,
    ...env,
  };
  /** Uploads [body] (a gzipped log by default) with the query [params], as the app does. */
  async function upload(params = {}, { body = gzipSync(LOG_TEXT), method = 'POST', ip = '203.0.113.7', headers = {} } = {}) {
    const query = new URLSearchParams({ level: 'anon', installId: INSTALL, appVersion: '1.0.0 (build 10000)', day: dayOf(clock.now), file: '20261210-110000-000.jsonl.gz', ...params });
    for (const [k, v] of Object.entries(params)) if (v === undefined) query.delete(k);
    const init = { method, headers: { 'content-type': 'application/gzip', 'cf-connecting-ip': ip, ...headers } };
    if (body !== null && method !== 'GET') init.body = body;
    return answer(await call(`${BASE}/v1/logs?${query}`, init));
  }
  /** A read request with [token] (the right one by default). */
  async function read(path, { token = READ_TOKEN, method = 'GET' } = {}) {
    const headers = token === null ? {} : { authorization: `Bearer ${token}` };
    return call(`${BASE}${path}`, { method, headers });
  }
  async function call(url, init) {
    const ctx = fakeContext();
    const response = await relay.fetch(new Request(url, init), fullEnv, ctx);
    await ctx.settle();
    return response;
  }
  async function answer(response) {
    const text = await response.text();
    return { status: response.status, json: text ? JSON.parse(text) : null, headers: response.headers };
  }
  async function cron() {
    const ctx = fakeContext();
    await relay.scheduled({ scheduledTime: clock.now }, fullEnv, ctx);
    await ctx.settle();
  }
  const rows = () => fullEnv.DB.query('SELECT * FROM log_uploads ORDER BY received, key');
  return { env: fullEnv, logs, upload, read, answer, cron, rows, clock };
}

test('a gzipped log is stored in R2 under logs/<level>/<installId>/<day>/<file>', async () => {
  const { upload, env, rows } = setup();
  const day = dayOf(NOW);
  const { status, json } = await upload();
  assert.equal(status, 202);
  const key = `logs/anon/${INSTALL}/${day}/20261210-110000-000.jsonl.gz`;
  assert.deepEqual(json, { key });
  const stored = env.LOGS.objects.get(key);
  assert.equal(gunzipSync(stored.bytes).toString('utf8'), LOG_TEXT);
  assert.equal(stored.httpMetadata.contentType, 'application/gzip');
  assert.deepEqual(stored.customMetadata, {
    appVersion: '1.0.0 (build 10000)', received: String(NOW), sha256: createHash('sha256').update(stored.bytes).digest('hex'),
  });
  const [row] = rows();
  assert.equal(row.key, key);
  assert.equal(row.install_id, INSTALL);
  assert.equal(row.received_day, day);
  assert.equal(row.bytes, stored.bytes.byteLength);
});

test('the address is never stored: only a hash with a salt of that day', async () => {
  const { upload, env, rows, clock } = setup();
  await upload({}, { ip: '203.0.113.7' });
  await upload({ file: 'b.jsonl.gz' }, { ip: '198.51.100.9' });
  const [a, b] = rows();
  assert.notEqual(a.ip_key, b.ip_key);
  const everything = JSON.stringify([...env.DB.query('SELECT * FROM log_uploads'), ...env.DB.query('SELECT * FROM log_salts')]) +
    JSON.stringify([...env.LOGS.objects.values()].map((o) => o.customMetadata));
  assert.ok(!everything.includes('203.0.113.7'));
  assert.ok(!everything.includes('198.51.100.9'));
  // The same address the next day has another key: the salt is new each day.
  clock.now = NOW + DAY_MS;
  await upload({ file: 'c.jsonl.gz' }, { ip: '203.0.113.7' });
  const later = rows().find((r) => r.key.endsWith('/c.jsonl.gz'));
  assert.notEqual(later.ip_key, a.ip_key);
  assert.equal(env.DB.query('SELECT * FROM log_salts').length, 2);
});

test('each level has its own prefix', async () => {
  const { upload, env } = setup();
  for (const level of ['anon', 'words', 'full']) assert.equal((await upload({ level })).status, 202, level);
  assert.deepEqual([...env.LOGS.objects.keys()].map((k) => k.split('/')[1]).sort(), ['anon', 'full', 'words']);
});

test('the request must have a valid level, install id, app version, day and file name', async () => {
  const bad = [
    { level: undefined },
    { level: '' },
    { level: 'Full' },
    { level: 'anon/../full' },
    { installId: undefined },
    { installId: 'short' },
    { installId: '../../etc' },
    { appVersion: undefined },
    { appVersion: '' },
    { appVersion: 'x'.repeat(101) },
    { appVersion: 'line\nbreak' },
    { day: undefined },
    { day: '2026-13-01' },
    { day: '20261210' },
    { day: dayOf(NOW + 2 * DAY_MS) },
    { day: dayOf(NOW - (LOG_DAYS + 1) * DAY_MS) },
    { file: undefined },
    { file: 'log.txt' },
    { file: '../x.jsonl.gz' },
    { file: '.jsonl.gz' },
    { file: `${'a'.repeat(65)}.jsonl.gz` },
  ];
  for (const params of bad) {
    const { upload, env, rows } = setup();
    const { status, json } = await upload(params);
    assert.equal(status, 400, JSON.stringify(params));
    assert.equal(json.code, 'invalid', JSON.stringify(params));
    assert.equal(rows().length, 0);
    assert.equal(env.LOGS.objects.size, 0);
    // Junk does not use up the limits of real uploads.
    assert.deepEqual(env.LOGS_LIMITER.keys, []);
  }
});

test('a day from yesterday (the phone is behind UTC) and from tomorrow (ahead) are fine', async () => {
  const { upload } = setup();
  assert.equal((await upload({ day: dayOf(NOW - DAY_MS) })).status, 202);
  assert.equal((await upload({ day: dayOf(NOW + DAY_MS), file: 'b.jsonl.gz' })).status, 202);
});

test('only POST of application/gzip, and only gzip within the size caps', async () => {
  const { upload, rows } = setup();
  assert.equal((await upload({}, { method: 'PUT' })).status, 405);
  const wrongType = await upload({}, { headers: { 'content-type': 'application/json' } });
  assert.equal(wrongType.status, 415);
  const notGzip = await upload({}, { body: new TextEncoder().encode(LOG_TEXT) });
  assert.equal(notGzip.status, 400);
  assert.equal(notGzip.json.code, 'invalid');
  // A broken gzip stream: the right start, then junk.
  const broken = gzipSync(LOG_TEXT).subarray(0, 20);
  assert.equal((await upload({}, { body: broken })).status, 400);
  const tooBig = await upload({}, { body: new Uint8Array(LOG_LIMITS.maxBodyBytes + 1) });
  assert.equal(tooBig.status, 413);
  assert.equal(tooBig.json.code, 'too_large');
  // A small body that unpacks to more than the cap (a gzip bomb) is refused.
  const bomb = gzipSync(Buffer.alloc(LOG_LIMITS.maxUnpackedBytes + 1, 'a'));
  assert.ok(bomb.byteLength < LOG_LIMITS.maxBodyBytes);
  const bombed = await upload({}, { body: bomb });
  assert.equal(bombed.status, 413);
  assert.equal(bombed.json.code, 'too_large');
  assert.equal(rows().length, 0);
});

test('one install stores at most its daily number of files, then waits for the next UTC day', async () => {
  const { upload, rows, clock } = setup();
  for (let i = 0; i < LOG_LIMITS.maxFilesPerInstallPerDay; i++) {
    assert.equal((await upload({ file: `f${i}.jsonl.gz` })).status, 202, `file ${i}`);
  }
  const refused = await upload({ file: 'over.jsonl.gz' });
  assert.equal(refused.status, 429);
  assert.equal(refused.json.code, 'install_limit');
  // NOW is 12:00 UTC: twelve hours to the next day.
  assert.equal(refused.headers.get('retry-after'), String(12 * 3600));
  // Another install is not affected.
  assert.equal((await upload({ installId: OTHER_INSTALL, file: 'other.jsonl.gz' })).status, 202);
  clock.now = NOW + 12 * 3600_000;
  assert.equal((await upload({ file: 'next-day.jsonl.gz', day: dayOf(clock.now) })).status, 202);
  assert.equal(rows().length, LOG_LIMITS.maxFilesPerInstallPerDay + 2);
});

test('one install stores at most its daily number of bytes', async () => {
  const { upload } = setup();
  // Random bytes do not compress: each body is about 1,000,000 bytes.
  const body = gzipSync(randomBytes(1_000_000));
  const fits = Math.floor(LOG_LIMITS.maxBytesPerInstallPerDay / body.byteLength);
  for (let i = 0; i < fits; i++) assert.equal((await upload({ file: `big${i}.jsonl.gz` }, { body })).status, 202);
  const refused = await upload({ file: 'one-more.jsonl.gz' }, { body });
  assert.equal(refused.status, 429);
  assert.equal(refused.json.code, 'install_limit');
});

test('one address stores at most its daily number of files, whatever the install ids', async () => {
  const { upload } = setup();
  for (let i = 0; i < LOG_LIMITS.maxFilesPerIpPerDay; i++) {
    const installId = `install-${String(i).padStart(4, '0')}`;
    assert.equal((await upload({ installId }, { ip: '203.0.113.50' })).status, 202, `upload ${i}`);
  }
  const refused = await upload({ installId: 'install-fresh' }, { ip: '203.0.113.50' });
  assert.equal(refused.status, 429);
  assert.equal(refused.json.code, 'ip_limit');
  // Another address still can.
  assert.equal((await upload({ installId: 'install-fresh' }, { ip: '203.0.113.51' })).status, 202);
});

test('everyone together stores at most the daily number of bytes', async () => {
  const { upload, env } = setup();
  // The day's uploads so far, as rows: just under the cap.
  env.DB.query(
    'INSERT INTO log_uploads (key, install_id, ip_key, received_day, received, bytes) VALUES (?, ?, ?, ?, ?, ?)',
    'logs/anon/x/y/z.jsonl.gz', 'someone-else', 'k', dayOf(NOW), NOW - 1000, LOG_LIMITS.maxBytesPerDay - 10,
  );
  const refused = await upload();
  assert.equal(refused.status, 429);
  assert.equal(refused.json.code, 'daily_cap');
  assert.equal(env.LOGS.objects.size, 0);
});

test('the per-minute limiter counts per install and per address, after the checks', async () => {
  const { upload, env, rows } = setup({ env: { LOGS_LIMITER: fakeLimiter(2) } });
  assert.equal((await upload({ file: 'a.jsonl.gz' })).status, 202);
  assert.equal(env.LOGS_LIMITER.keys[0], `install:${INSTALL}`);
  assert.match(env.LOGS_LIMITER.keys[1], /^ip:[0-9a-f]{32}$/);
  assert.equal((await upload({ file: 'b.jsonl.gz' })).status, 202);
  const refused = await upload({ file: 'c.jsonl.gz' });
  assert.equal(refused.status, 429);
  assert.equal(refused.json.code, 'rate_limited');
  assert.equal(refused.headers.get('retry-after'), '60');
  assert.equal(rows().length, 2);
});

test('a retry of a file already stored is a 202, counted and written once', async () => {
  const { upload, rows, env } = setup();
  assert.equal((await upload()).status, 202);
  const again = await upload();
  assert.equal(again.status, 202);
  assert.equal(rows().length, 1);
  assert.equal(env.LOGS.objects.size, 1);
  assert.equal(env.LOGS.puts, 1);
});

/** Two gzipped logs of the same size with different content. */
function sameSizeBodies() {
  const a = gzipSync(LOG_TEXT);
  const b = gzipSync(LOG_TEXT.replace('"k":"a"', '"k":"b"'));
  assert.equal(a.byteLength, b.byteLength);
  assert.notDeepEqual(a, b);
  return [a, b];
}

test('other content of the same size under a stored name is refused, and the stored file kept', async () => {
  const { upload, env, rows } = setup();
  const [a, b] = sameSizeBodies();
  assert.equal((await upload({}, { body: a })).status, 202);
  const replaced = await upload({}, { body: b });
  assert.equal(replaced.status, 409);
  assert.equal(replaced.json.code, 'conflict');
  const [stored] = env.LOGS.objects.values();
  assert.deepEqual(Buffer.from(stored.bytes), a);
  assert.equal(env.LOGS.puts, 1);
  assert.equal(rows().length, 1);
});

test('the content check lasts as long as the file, not only the counting rows', async () => {
  const { upload, env, rows, cron, clock } = setup();
  const [a, b] = sameSizeBodies();
  const big = gzipSync(randomBytes(10_000));
  assert.equal((await upload({}, { body: a })).status, 202);
  const uploaded = [...env.LOGS.objects.values()][0].uploaded;
  // The rows are gone after LOG_ROW_DAYS; the file stays for LOG_DAYS. The upload names the first day.
  const day = dayOf(clock.now);
  clock.now += (LOG_ROW_DAYS + 1) * DAY_MS;
  await cron();
  assert.equal(rows().length, 0);
  clock.now = NOW + DAY_MS; // a time at which the request's day is still taken
  for (const body of [b, big]) assert.equal((await upload({ day }, { body })).status, 409);
  // The same file again is fine, and neither written again nor counted.
  assert.equal((await upload({ day }, { body: a })).status, 202);
  assert.equal(env.LOGS.puts, 1);
  assert.equal([...env.LOGS.objects.values()][0].uploaded, uploaded);
  assert.equal(rows().length, 0);
});

test('a file stored before its digest was kept is compared by its bytes', async () => {
  const { upload, env } = setup();
  const [a, b] = sameSizeBodies();
  const key = `logs/anon/${INSTALL}/${dayOf(NOW)}/20261210-110000-000.jsonl.gz`;
  env.LOGS.objects.set(key, { bytes: new Uint8Array(a), uploaded: NOW, httpMetadata: {}, customMetadata: { appVersion: '1.0.0 (build 10000)' } });
  assert.equal((await upload({}, { body: b })).status, 409);
  assert.equal((await upload({}, { body: a })).status, 202);
  assert.equal(env.LOGS.puts, 0);
  assert.deepEqual(Buffer.from(env.LOGS.objects.get(key).bytes), a);
});

test('two uploads of one file at once: one failing does not take back the count of the one stored', async () => {
  const { upload, env, rows } = setup();
  // The first request's write fails after the second one stored the file.
  let second;
  env.LOGS.beforePut = async () => {
    env.LOGS.beforePut = null;
    second = await upload();
    throw new Error('R2 put failed');
  };
  assert.equal((await upload()).status, 503);
  assert.equal(second.status, 202);
  assert.equal(env.LOGS.objects.size, 1);
  assert.equal(rows().length, 1);
});

test('two uploads of one file at once: a write that ends after the other failed still counts', async () => {
  const { upload, env, rows } = setup();
  // The first request's write fails while the second one's write is under way.
  let release;
  const gate = new Promise((resolve) => { release = resolve; });
  let reached;
  const secondAtPut = new Promise((resolve) => { reached = resolve; });
  let second;
  let calls = 0;
  env.LOGS.beforePut = async () => {
    calls++;
    if (calls === 1) {
      second = upload();
      await secondAtPut;
      throw new Error('R2 put failed');
    }
    reached();
    await gate;
  };
  assert.equal((await upload()).status, 503);
  release();
  assert.equal((await second).status, 202);
  assert.equal(env.LOGS.objects.size, 1);
  assert.equal(rows().length, 1);
});

test('two uploads at once with different content: the second write is refused and the first file kept', async () => {
  const { upload, env } = setup();
  const [a, b] = sameSizeBodies();
  let second;
  env.LOGS.beforePut = async () => {
    env.LOGS.beforePut = null;
    // The other request has counted its row already (same size) and gets to write first.
    second = await upload({}, { body: b });
  };
  assert.equal((await upload({}, { body: a })).status, 409);
  assert.equal(second.status, 202);
  assert.deepEqual(Buffer.from([...env.LOGS.objects.values()][0].bytes), b);
});

test('a file name sent again with another body is refused, so replacements cannot pass the byte caps', async () => {
  const { upload, rows, env } = setup();
  const tiny = gzipSync('{"t":1,"e":"log_start"}\n');
  // Random bytes do not compress: about 1,000,000 bytes each.
  const big = gzipSync(randomBytes(1_000_000));
  const files = Math.ceil(LOG_LIMITS.maxBytesPerInstallPerDay / big.byteLength) + 2;
  for (let i = 0; i < files; i++) assert.equal((await upload({ file: `f${i}.jsonl.gz` }, { body: tiny })).status, 202);
  for (let i = 0; i < files; i++) {
    const replaced = await upload({ file: `f${i}.jsonl.gz` }, { body: big });
    assert.equal(replaced.status, 409, `file ${i}`);
    assert.equal(replaced.json.code, 'conflict');
  }
  // Only the tiny files are stored and counted: the install stays far under its cap.
  const stored = [...env.LOGS.objects.values()].reduce((n, o) => n + o.bytes.byteLength, 0);
  assert.equal(stored, files * tiny.byteLength);
  assert.equal(rows().reduce((n, r) => n + r.bytes, 0), files * tiny.byteLength);
  assert.ok(stored <= LOG_LIMITS.maxBytesPerInstallPerDay);
});

test('when R2 fails, nothing is counted and the app may try again', async () => {
  const r2 = fakeR2({ now: () => NOW, failing: ['put'] });
  const { upload, rows } = setup({ r2 });
  const failed = await upload();
  assert.equal(failed.status, 503);
  assert.equal(failed.json.code, 'unavailable');
  assert.equal(rows().length, 0);
});

test('when D1 is down, the upload is refused for later', async () => {
  const { upload, env } = setup({ env: { DB: brokenD1() } });
  const failed = await upload();
  assert.equal(failed.status, 503);
  assert.equal(env.LOGS.objects.size, 0);
});

test('a relay without the R2 binding says logs are not taken', async () => {
  const { upload } = setup({ env: { LOGS: undefined } });
  const refused = await upload();
  assert.equal(refused.status, 503);
  assert.equal(refused.json.code, 'unavailable');
});

test('the read path lists and downloads with the secret only', async () => {
  const { upload, read, answer } = setup();
  await upload({ file: 'a.jsonl.gz' });
  await upload({ level: 'full', installId: OTHER_INSTALL, file: 'b.jsonl.gz' });

  assert.equal((await read('/v1/logs', { token: null })).status, 401);
  assert.equal((await read('/v1/logs', { token: 'wrong' })).status, 401);
  assert.equal((await read('/v1/logs', { token: `${READ_TOKEN}x` })).status, 401);

  const all = await answer(await read('/v1/logs'));
  assert.equal(all.status, 200);
  assert.deepEqual(all.json.objects.map((o) => o.key).sort(), [
    `logs/anon/${INSTALL}/${dayOf(NOW)}/a.jsonl.gz`,
    `logs/full/${OTHER_INSTALL}/${dayOf(NOW)}/b.jsonl.gz`,
  ].sort());
  const first = all.json.objects.find((o) => o.key.includes(INSTALL));
  assert.equal(first.level, 'anon');
  assert.equal(first.installId, INSTALL);
  assert.equal(first.day, dayOf(NOW));
  assert.equal(first.appVersion, '1.0.0 (build 10000)');
  assert.equal(first.uploaded, NOW);
  assert.equal(typeof first.size, 'number');
  assert.equal(all.json.cursor, null);

  const full = await answer(await read('/v1/logs?prefix=full/'));
  assert.deepEqual(full.json.objects.map((o) => o.installId), [OTHER_INSTALL]);
  const one = await answer(await read(`/v1/logs?prefix=anon/${INSTALL}/`));
  assert.deepEqual(one.json.objects.map((o) => o.installId), [INSTALL]);
  assert.equal((await read('/v1/logs?prefix=../x')).status, 400);

  const file = await read(`/v1/logs/anon/${INSTALL}/${dayOf(NOW)}/a.jsonl.gz`);
  assert.equal(file.status, 200);
  assert.equal(file.headers.get('content-type'), 'application/gzip');
  assert.equal(gunzipSync(Buffer.from(await file.arrayBuffer())).toString('utf8'), LOG_TEXT);
  assert.equal((await read(`/v1/logs/anon/${INSTALL}/${dayOf(NOW)}/missing.jsonl.gz`)).status, 404);
  assert.equal((await read(`/v1/logs/anon/${INSTALL}/${dayOf(NOW)}/a.jsonl.gz`, { token: 'wrong' })).status, 401);
  assert.equal((await read('/v1/logs/..%2F..%2Fsecret')).status, 400);
  assert.equal((await read(`/v1/logs/anon/${INSTALL}/${dayOf(NOW)}/a.jsonl.gz`, { method: 'DELETE' })).status, 405);
});

test('the list goes page by page with a cursor', async () => {
  const { upload, read, answer } = setup();
  for (let i = 0; i < 3; i++) await upload({ file: `p${i}.jsonl.gz` });
  const first = await answer(await read('/v1/logs?limit=2'));
  assert.equal(first.json.objects.length, 2);
  assert.ok(first.json.cursor);
  const second = await answer(await read(`/v1/logs?limit=2&cursor=${encodeURIComponent(first.json.cursor)}`));
  assert.equal(second.json.objects.length, 1);
  assert.equal(second.json.cursor, null);
});

test('without the read secret set, the read path does not exist', async () => {
  const { upload, read } = setup({ env: { LOGS_READ_TOKEN: undefined } });
  await upload();
  assert.equal((await read('/v1/logs')).status, 404);
  assert.equal((await read('/v1/logs', { token: '' })).status, 404);
  assert.equal((await read(`/v1/logs/anon/${INSTALL}/${dayOf(NOW)}/20261210-110000-000.jsonl.gz`)).status, 404);
});

test('the daily cleanup deletes logs older than 30 days, old rows and old salts', async () => {
  const { upload, cron, env, clock, rows } = setup();
  clock.now = NOW - (LOG_DAYS + 1) * DAY_MS;
  await upload({ file: 'old.jsonl.gz', day: dayOf(clock.now) });
  clock.now = NOW - 3 * DAY_MS;
  await upload({ file: 'recent.jsonl.gz', day: dayOf(clock.now) });
  clock.now = NOW;
  await upload({ file: 'today.jsonl.gz' });
  await cron();
  const keys = [...env.LOGS.objects.keys()].map((k) => k.split('/').pop()).sort();
  assert.deepEqual(keys, ['recent.jsonl.gz', 'today.jsonl.gz']);
  // Rows are only for the limits: kept LOG_ROW_DAYS.
  assert.deepEqual(rows().map((r) => r.key.split('/').pop()), ['today.jsonl.gz']);
  assert.ok(LOG_ROW_DAYS < 3);
  // Salts: today's stays (and yesterday's would); older ones go, so their hashes match no address.
  assert.deepEqual(env.DB.query('SELECT day FROM log_salts').map((r) => r.day), [dayOf(NOW)]);
});

test('the cleanup goes on when R2 fails, and says so', async () => {
  const r2 = fakeR2({ now: () => NOW, failing: ['list'] });
  const { cron, logs } = setup({ r2 });
  await cron();
  assert.ok(logs.some((l) => l.includes('log cleanup failed')));
});

/** Puts an object under [key] straight into the fake bucket, uploaded at [uploaded] (ms). */
function stored(env, key, uploaded) {
  env.LOGS.objects.set(key, { bytes: new Uint8Array([0x1f, 0x8b]), uploaded, httpMetadata: {}, customMetadata: {} });
}

test('the cleanup goes on where its last run stopped, so old logs past the first pages are reached', async () => {
  const { cron, env } = setup();
  const day = dayOf(NOW);
  // More live files than one run looks at, all listed before the expired one (anon < full).
  for (let i = 0; i < 20_000; i++) stored(env, `logs/anon/${INSTALL}/${day}/f${String(i).padStart(5, '0')}.jsonl.gz`, NOW);
  const old = NOW - (LOG_DAYS + 1) * DAY_MS;
  const expired = `logs/full/${OTHER_INSTALL}/${dayOf(old)}/old.jsonl.gz`;
  stored(env, expired, old);
  let runs = 0;
  while (env.LOGS.objects.has(expired) && runs < 3) {
    await cron();
    runs++;
  }
  assert.equal(env.LOGS.objects.has(expired), false, `still there after ${runs} runs`);
  assert.equal(env.LOGS.objects.size, 20_000);
  // At the end of the list, the next run starts again from the top.
  assert.deepEqual(env.DB.query('SELECT cursor FROM log_cleanup'), []);
  const older = `logs/anon/${INSTALL}/${dayOf(old)}/a.jsonl.gz`;
  stored(env, older, old);
  await cron();
  assert.equal(env.LOGS.objects.has(older), false);
});

test('a cursor R2 no longer takes starts the cleanup again from the top', async () => {
  const { cron, env, logs } = setup();
  const old = NOW - (LOG_DAYS + 1) * DAY_MS;
  stored(env, `logs/anon/${INSTALL}/${dayOf(old)}/old.jsonl.gz`, old);
  env.DB.query("INSERT INTO log_cleanup (id, cursor) VALUES (1, 'stale')");
  const list = env.LOGS.list.bind(env.LOGS);
  env.LOGS.list = async (options) => {
    if (options.cursor === 'stale') throw new Error('invalid cursor');
    return list(options);
  };
  await cron();
  assert.equal(env.LOGS.objects.size, 0);
  assert.ok(!logs.some((l) => l.includes('log cleanup failed')));
});
