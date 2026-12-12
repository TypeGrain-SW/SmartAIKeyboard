import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { createRelay, DUMP_DAYS, DUMP_RETRIES_PER_RUN } from '../src/relay.js';
import { MAX_DUMPS_PER_SIGNATURE } from '../src/store.js';
import { fakeD1, fakeLimiter, fakeContext, fakeGithub, fakeR2 } from './fakes.js';
import { NOW, javaReport } from './samples.js';

// Crash dumps in R2 (#257): the relay keeps each dump in the LOGS bucket under dumps/, never in a git
// repository; the hourly check lists, reads and deletes them with the logs' read secret; the daily cron
// deletes any dump older than DUMP_DAYS.

const BASE = 'https://crash-relay.example.workers.dev';
const DAY_MS = 24 * 3600_000;
const READ_TOKEN = 'read-secret-for-tests';

/** The day of [ms] as yyyy-mm-dd (UTC). */
const dayOf = (ms) => new Date(ms).toISOString().slice(0, 10);

let reportIds = 0;

function setup({ env = {}, now = NOW, github = fakeGithub(), r2 } = {}) {
  const logs = [];
  const log = { warn: (...args) => logs.push(args.join(' ')), info: (...args) => logs.push(args.join(' ')) };
  const clock = { now };
  const relay = createRelay({ fetch: github.fetch, now: () => clock.now, newId: () => `d-${++reportIds}`, log });
  const fullEnv = {
    DB: fakeD1(),
    LOGS: r2 ?? fakeR2({ now: () => clock.now }),
    LOGS_LIMITER: fakeLimiter(),
    INSTALL_LIMITER: fakeLimiter(),
    GLOBAL_LIMITER: fakeLimiter(),
    GITHUB_TOKEN: 'test-token',
    LOGS_READ_TOKEN: READ_TOKEN,
    ...env,
  };
  async function call(url, init) {
    const ctx = fakeContext();
    const response = await relay.fetch(new Request(url, init), fullEnv, ctx);
    await ctx.settle();
    return response;
  }
  /** Sends crash report [report]; answers its JSON. */
  async function crash(report) {
    const response = await call(`${BASE}/v1/crash`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(report) });
    return { status: response.status, json: await response.json() };
  }
  /** A request to the dumps read path with [token] (the right one by default). */
  async function dumps(path = '', { token = READ_TOKEN, method = 'GET', ip = '203.0.113.7' } = {}) {
    const headers = { 'cf-connecting-ip': ip };
    if (token !== null) headers.authorization = `Bearer ${token}`;
    return call(`${BASE}/v1/dumps${path}`, { method, headers });
  }
  async function listed(path = '') {
    const response = await dumps(path);
    return { status: response.status, json: await response.json() };
  }
  async function cron() {
    const ctx = fakeContext();
    await relay.scheduled({ scheduledTime: clock.now }, fullEnv, ctx);
    await ctx.settle();
  }
  const dumpKeys = () => [...fullEnv.LOGS.objects.keys()].filter((k) => k.startsWith('dumps/')).sort();
  const payloads = () => fullEnv.DB.query('SELECT id, payload FROM reports ORDER BY received, id').map((r) => ({ id: r.id, ...JSON.parse(r.payload) }));
  return { env: fullEnv, logs, clock, github, crash, dumps, listed, cron, dumpKeys, payloads };
}

/** A stack of its own signature for [i]. */
const bugStack = (i) => `java.lang.IllegalStateException\n    at com.github.dm17ryk.smartaikeyboard.Bug${i}.run(Bug${i}.kt:1)`;

test('a dump is stored in R2 under dumps/<day>/<signature>/<report id>.txt, with its metadata', async () => {
  const { crash, env, dumpKeys, payloads } = setup();
  const { status, json } = await crash(javaReport({ dump: 'State\nbattery: 80%' }));
  assert.equal(status, 202);
  const [key] = dumpKeys();
  assert.match(key, new RegExp(`^dumps/${dayOf(NOW)}/${json.signature}/d-\\d+\\.txt$`));
  const stored = env.LOGS.objects.get(key);
  const text = new TextDecoder().decode(stored.bytes);
  assert.match(text, /battery: 80%/);
  assert.match(text, /IllegalStateException/);
  assert.equal(stored.httpMetadata.contentType, 'text/plain; charset=utf-8');
  const id = key.split('/').pop().replace('.txt', '');
  assert.deepEqual(stored.customMetadata, {
    signature: json.signature, reportId: id, appVersion: '1.4.0 (build 10400)', received: String(NOW),
    sha256: createHash('sha256').update(stored.bytes).digest('hex'),
  });
  // Safe in R2: the copy in D1 is dropped.
  assert.equal('dump' in payloads()[0], false);
});

test('the crash path never writes the dump through GitHub; the issue holds no dump and no install id', async () => {
  const { crash, github, dumpKeys } = setup({ env: { DUMP_TOKEN: 'dump-token', DUMP_REPO: 'TypeGrain-SW/SmartAIKeyboard-debug' } });
  await crash(javaReport({ dump: 'PRIVATE-DUMP-LINE' }));
  assert.equal(github.of('file').length, 0);
  assert.ok(github.calls.every((c) => !c.path.includes('/contents/')));
  assert.ok(github.calls.every((c) => !c.path.includes('SmartAIKeyboard-debug')));
  const [issue] = github.of('issue');
  assert.doesNotMatch(issue.body.body, /PRIVATE-DUMP-LINE/);
  assert.doesNotMatch(issue.body.body, /a1b2c3d4e5f6a7b8/);
  assert.doesNotMatch(issue.body.body, /crashes\/relay|debug repo/);
  assert.equal(dumpKeys().length, 1);
});

test('the dump needs no GitHub token', async () => {
  const { crash, dumpKeys, github } = setup({ env: { GITHUB_TOKEN: undefined } });
  await crash(javaReport({ dump: 'State' }));
  assert.equal(dumpKeys().length, 1);
  assert.equal(github.calls.length, 0);
});

test('no dump, nothing in R2; only the first dumps of a signature are kept', async () => {
  const { crash, dumpKeys } = setup();
  await crash(javaReport({ stack: bugStack('no-dump') }));
  assert.equal(dumpKeys().length, 0);
  for (let i = 0; i <= MAX_DUMPS_PER_SIGNATURE; i++) await crash(javaReport({ dump: 'State' }));
  assert.equal(dumpKeys().length, MAX_DUMPS_PER_SIGNATURE);
});

test('when R2 fails, the dump waits in D1 and the issue still opens; the cron moves it later', async () => {
  const r2 = fakeR2({ now: () => NOW, failing: ['put'] });
  const { crash, github, payloads, cron, env, dumpKeys } = setup({ r2 });
  await crash(javaReport({ dump: 'State' }));
  assert.equal(github.of('issue').length, 1);
  assert.equal(payloads()[0].dump, 'State');
  // R2 is back: the daily cron stores it and drops it from D1.
  env.LOGS = fakeR2({ now: () => NOW });
  await cron();
  assert.equal(dumpKeys().length, 1);
  assert.equal('dump' in payloads()[0], false);
});

test('a relay without the bucket keeps the dump in D1 and says why', async () => {
  const { crash, payloads, logs } = setup({ env: { LOGS: undefined } });
  assert.equal((await crash(javaReport({ dump: 'State' }))).status, 202);
  assert.equal(payloads()[0].dump, 'State');
  assert.ok(logs.some((l) => l.includes('no LOGS bucket')));
});

test('a dump is written once: the same content again is fine, other content is refused and the stored one kept', async () => {
  const { crash, env, cron, payloads, dumpKeys, logs } = setup();
  // The request wrote the dump, but dropping it from D1 failed: the cron writes it again.
  const db = env.DB;
  env.DB = { ...db, prepare: (sql) => (/json_remove\(payload, '\$\.dump'\) WHERE id = \?/.test(sql) ? failing() : db.prepare(sql)) };
  function failing() {
    const statement = { bind: () => statement, run: async () => { throw new Error('D1 write failed'); } };
    return statement;
  }
  await crash(javaReport({ dump: 'State' }));
  env.DB = db;
  const [key] = dumpKeys();
  const first = env.LOGS.objects.get(key);
  assert.equal(payloads()[0].dump, 'State');
  await cron();
  assert.equal(env.LOGS.puts, 1, 'written once');
  assert.equal(env.LOGS.objects.get(key), first);
  assert.equal('dump' in payloads()[0], false);

  // Another dump under the same name: never replaced, the D1 copy stays for the 30-day rule.
  const other = setup();
  await other.crash(javaReport({ stack: bugStack('x'), dump: 'State' }));
  const [otherKey] = other.dumpKeys();
  const id = otherKey.split('/').pop().replace('.txt', '');
  other.env.LOGS.objects.get(otherKey).customMetadata.sha256 = '0'.repeat(64);
  other.env.DB.query(`UPDATE reports SET payload = json_set(payload, '$.dump', 'State') WHERE id = ?`, id);
  const stored = other.env.LOGS.objects.get(otherKey);
  await other.cron();
  assert.equal(other.env.LOGS.objects.get(otherKey), stored);
  assert.equal(other.payloads()[0].dump, 'State');
  assert.ok(other.logs.some((l) => l.includes('another dump is stored')));
  assert.ok(logs.every((l) => !l.includes('another dump is stored')));
});

test('the read path needs the secret: 404 without it set, 401 without or with a wrong token', async () => {
  const unset = setup({ env: { LOGS_READ_TOKEN: undefined } });
  await unset.crash(javaReport({ dump: 'State' }));
  const [key] = unset.dumpKeys();
  const path = `/${key.slice('dumps/'.length)}`;
  assert.equal((await unset.dumps()).status, 404);
  assert.equal((await unset.dumps(path)).status, 404);
  assert.equal((await unset.dumps(path, { method: 'DELETE' })).status, 404);

  const { crash, dumps, dumpKeys } = setup();
  await crash(javaReport({ dump: 'State' }));
  const [stored] = dumpKeys();
  const one = `/${stored.slice('dumps/'.length)}`;
  for (const token of [null, 'wrong', `${READ_TOKEN}x`, '']) {
    for (const [p, method] of [['', 'GET'], [one, 'GET'], [one, 'DELETE']]) {
      const response = await dumps(p, { token, method });
      assert.equal(response.status, 401, `${method} ${p || '/'} with ${token}`);
      assert.equal((await response.json()).code, 'unauthorized');
      assert.equal(response.headers.get('www-authenticate'), 'Bearer');
    }
  }
  assert.equal(dumpKeys().length, 1, 'nothing deleted without the secret');
});

test('the hourly check lists, reads and deletes a dump', async () => {
  const { crash, dumps, listed, dumpKeys } = setup();
  const { json: sent } = await crash(javaReport({ dump: 'State\nbattery: 80%' }));
  const list = await listed();
  assert.equal(list.status, 200);
  assert.equal(list.json.cursor, null);
  assert.equal(list.json.objects.length, 1);
  const [entry] = list.json.objects;
  assert.equal(entry.signature, sent.signature);
  assert.equal(entry.day, dayOf(NOW));
  assert.match(entry.id, /^d-\d+$/);
  assert.equal(entry.key, `dumps/${dayOf(NOW)}/${sent.signature}/${entry.id}.txt`);
  assert.equal(entry.appVersion, '1.4.0 (build 10400)');
  assert.equal(entry.received, NOW);
  assert.equal(entry.uploaded, NOW);
  assert.equal(typeof entry.size, 'number');

  const path = `/${entry.key.slice('dumps/'.length)}`;
  const file = await dumps(path);
  assert.equal(file.status, 200);
  assert.equal(file.headers.get('content-type'), 'text/plain; charset=utf-8');
  assert.equal(file.headers.get('cache-control'), 'no-store');
  assert.match(await file.text(), /battery: 80%/);

  const deleted = await dumps(path, { method: 'DELETE' });
  assert.equal(deleted.status, 204);
  assert.deepEqual(dumpKeys(), []);
  assert.equal((await dumps(path)).status, 404);
  const again = await dumps(path, { method: 'DELETE' });
  assert.equal(again.status, 404);
  assert.equal((await again.json()).code, 'not_found');
  assert.deepEqual((await listed()).json.objects, []);
});

test('deleting a dump also drops its copy left in D1, so the cron never brings it back', async () => {
  const { crash, dumps, dumpKeys, payloads, cron, env } = setup();
  await crash(javaReport({ dump: 'State' }));
  const [key] = dumpKeys();
  const id = key.split('/').pop().replace('.txt', '');
  // The request wrote the dump to R2 but could not drop it from D1.
  env.DB.query(`UPDATE reports SET payload = json_set(payload, '$.dump', 'State') WHERE id = ?`, id);
  const path = `/${key.slice('dumps/'.length)}`;
  assert.equal((await dumps(path, { method: 'DELETE' })).status, 204);
  assert.equal('dump' in payloads()[0], false);
  await cron();
  assert.deepEqual(dumpKeys(), []);
});

test('when D1 fails, a delete keeps the dump for the next check', async () => {
  const { crash, dumps, dumpKeys, env } = setup();
  await crash(javaReport({ dump: 'State' }));
  const [key] = dumpKeys();
  const db = env.DB;
  env.DB = { ...db, prepare: () => { throw new Error('D1 down'); } };
  const response = await dumps(`/${key.slice('dumps/'.length)}`, { method: 'DELETE' });
  env.DB = db;
  assert.equal(response.status, 503);
  assert.equal(response.headers.get('retry-after'), '60');
  assert.deepEqual(dumpKeys(), [key]);
});

test('the list goes page by page, and can be narrowed to a day or a signature', async () => {
  const { crash, listed, clock } = setup();
  const signatures = [];
  for (let i = 0; i < 3; i++) signatures.push((await crash(javaReport({ stack: bugStack(i), dump: 'State' }))).json.signature);
  clock.now = NOW + DAY_MS;
  await crash(javaReport({ stack: bugStack('later'), dump: 'State', time: clock.now - 60_000 }));

  const first = await listed('?limit=2');
  assert.equal(first.json.objects.length, 2);
  assert.ok(first.json.cursor);
  const second = await listed(`?limit=2&cursor=${encodeURIComponent(first.json.cursor)}`);
  assert.equal(second.json.objects.length, 2);
  assert.equal(second.json.cursor, null);
  const keys = [...first.json.objects, ...second.json.objects].map((o) => o.key);
  assert.equal(new Set(keys).size, 4);
  assert.deepEqual(keys, [...keys].sort(), 'oldest day first');

  const today = await listed(`?prefix=${dayOf(NOW)}/`);
  assert.equal(today.json.objects.length, 3);
  const one = await listed(`?prefix=${dayOf(NOW)}/${signatures[1]}/`);
  assert.deepEqual(one.json.objects.map((o) => o.signature), [signatures[1]]);
  for (const bad of ['../', 'logs/', 'x', `${dayOf(NOW)}/zz/`, `${dayOf(NOW)}`]) {
    const refused = await listed(`?prefix=${encodeURIComponent(bad)}`);
    assert.equal(refused.status, 400, bad);
    assert.equal(refused.json.code, 'invalid');
  }
});

test('the read path never reaches the logs or other keys', async () => {
  const { crash, dumps, env } = setup();
  await crash(javaReport({ dump: 'State' }));
  env.LOGS.objects.set('logs/anon/x/2026-12-10/a.jsonl.gz', { bytes: new Uint8Array([1]), uploaded: NOW, httpMetadata: {}, customMetadata: {} });
  for (const path of ['/..%2Flogs%2Fanon%2Fx%2F2026-12-10%2Fa.jsonl.gz', '/logs/anon/x/2026-12-10/a.jsonl.gz', '/2026-12-10/abc/d.txt', '/%E0%A4%A']) {
    assert.equal((await dumps(path)).status, 400, path);
    assert.equal((await dumps(path, { method: 'DELETE' })).status, 400, path);
  }
  assert.ok(env.LOGS.objects.has('logs/anon/x/2026-12-10/a.jsonl.gz'));
});

test('other methods are 405', async () => {
  const { crash, dumps, dumpKeys } = setup();
  await crash(javaReport({ dump: 'State' }));
  const list = await dumps('', { method: 'DELETE' });
  assert.equal(list.status, 405);
  assert.equal(list.headers.get('allow'), 'GET');
  const one = await dumps(`/${dumpKeys()[0].slice('dumps/'.length)}`, { method: 'POST' });
  assert.equal(one.status, 405);
  assert.equal(one.headers.get('allow'), 'GET, DELETE');
});

test('the read path is rate-limited per address (hashed), like the logs', async () => {
  const { crash, dumps, env } = setup({ env: { LOGS_LIMITER: fakeLimiter(2) } });
  await crash(javaReport({ dump: 'State' }));
  assert.equal((await dumps()).status, 200);
  assert.equal((await dumps()).status, 200);
  const refused = await dumps();
  assert.equal(refused.status, 429);
  assert.equal((await refused.json()).code, 'rate_limited');
  assert.equal(refused.headers.get('retry-after'), '60');
  // Another address has its own count; the limiter never gets the address itself.
  assert.equal((await dumps('', { ip: '198.51.100.9' })).status, 200);
  assert.ok(env.LOGS_LIMITER.keys.every((k) => /^dumps:[0-9a-f]{64}$/.test(k)));
  // A flood with wrong tokens counts too, so it cannot try many.
  assert.equal((await dumps('', { token: 'wrong', ip: '192.0.2.1' })).status, 401);
  assert.equal((await dumps('', { token: 'wrong', ip: '192.0.2.1' })).status, 401);
  assert.equal((await dumps('', { token: 'wrong', ip: '192.0.2.1' })).status, 429);
});

test('without the bucket the read path says the storage is unavailable', async () => {
  const { dumps } = setup({ env: { LOGS: undefined } });
  const response = await dumps();
  assert.equal(response.status, 503);
  assert.equal((await response.json()).code, 'unavailable');
});

test('the daily cron deletes dumps older than 30 days and keeps newer ones', async () => {
  const { crash, cron, clock, dumpKeys, env } = setup();
  clock.now = NOW - (DUMP_DAYS + 1) * DAY_MS;
  await crash(javaReport({ stack: bugStack('old'), dump: 'State', time: clock.now - 60_000 }));
  clock.now = NOW - (DUMP_DAYS - 1) * DAY_MS;
  await crash(javaReport({ stack: bugStack('recent'), dump: 'State', time: clock.now - 60_000 }));
  clock.now = NOW;
  await crash(javaReport({ stack: bugStack('today'), dump: 'State' }));
  // A log of the same age under logs/ is the logs cleanup's business, not this one's.
  const log = `logs/anon/x/${dayOf(NOW)}/a.jsonl.gz`;
  env.LOGS.objects.set(log, { bytes: new Uint8Array([1]), uploaded: NOW, httpMetadata: {}, customMetadata: {} });
  await cron();
  const days = dumpKeys().map((k) => k.split('/')[1]);
  assert.deepEqual(days, [dayOf(NOW - (DUMP_DAYS - 1) * DAY_MS), dayOf(NOW)]);
  assert.ok(env.LOGS.objects.has(log));
});

test('the cron counts a dump from its arrival, not from a late write to R2', async () => {
  const { crash, cron, clock, dumpKeys, payloads, env } = setup({ r2: fakeR2({ now: () => NOW, failing: ['put'] }) });
  clock.now = NOW - (DUMP_DAYS - 2) * DAY_MS;
  await crash(javaReport({ dump: 'State', time: clock.now - 60_000 }));
  assert.equal(payloads()[0].dump, 'State');
  // R2 is back two days before the 30 days are up: the cron moves it then.
  env.LOGS = fakeR2({ now: () => clock.now });
  clock.now = NOW - 2 * DAY_MS;
  await cron();
  assert.equal(dumpKeys().length, 1);
  // 31 days after it arrived it goes, though it was written to R2 only five days before.
  clock.now = NOW + 3 * DAY_MS;
  await cron();
  assert.deepEqual(dumpKeys(), []);
});

test('a dump that could not reach R2 within 30 days is dropped from D1 instead', async () => {
  const r2 = fakeR2({ now: () => NOW, failing: ['put'] });
  const { crash, cron, clock, payloads } = setup({ r2 });
  clock.now = NOW - (DUMP_DAYS + 1) * DAY_MS;
  await crash(javaReport({ stack: bugStack('old'), dump: 'State', time: clock.now - 60_000 }));
  clock.now = NOW - DAY_MS;
  await crash(javaReport({ stack: bugStack('new'), dump: 'State', time: clock.now - 60_000 }));
  clock.now = NOW;
  await cron();
  const [old, recent] = payloads();
  assert.equal('dump' in old, false, 'older than 30 days: gone from D1');
  assert.equal(recent.dump, 'State', 'still waits for R2');
});

test('one cron run moves at most DUMP_RETRIES_PER_RUN waiting dumps, oldest first', async () => {
  const r2 = fakeR2({ now: () => NOW, failing: ['put'] });
  const { crash, cron, env, payloads, clock } = setup({ r2 });
  for (let i = 0; i <= DUMP_RETRIES_PER_RUN; i++) {
    clock.now = NOW + i;
    await crash(javaReport({ stack: bugStack(i), dump: 'State' }));
  }
  env.LOGS = fakeR2({ now: () => NOW });
  await cron();
  const waiting = payloads().filter((p) => 'dump' in p);
  assert.equal(waiting.length, 1);
  assert.equal(waiting[0].id, payloads().at(-1).id);
  await cron();
  assert.equal(payloads().filter((p) => 'dump' in p).length, 0);
});

test('the cron cleanup reaches old dumps behind many pages, oldest day first', async () => {
  const { cron, env } = setup();
  const old = NOW - (DUMP_DAYS + 2) * DAY_MS;
  const sig = 'a'.repeat(64);
  const put = (key, received) => env.LOGS.objects.set(key, {
    bytes: new Uint8Array([1]), uploaded: received, httpMetadata: {}, customMetadata: { received: String(received) },
  });
  for (let i = 0; i < 2500; i++) put(`dumps/${dayOf(old)}/${sig}/o${String(i).padStart(5, '0')}.txt`, old);
  for (let i = 0; i < 1500; i++) put(`dumps/${dayOf(NOW)}/${sig}/n${String(i).padStart(5, '0')}.txt`, NOW);
  await cron();
  const keys = [...env.LOGS.objects.keys()];
  assert.equal(keys.length, 1500);
  assert.ok(keys.every((k) => k.includes(dayOf(NOW))));
});

test('the cron dump work goes on when R2 fails, and says so', async () => {
  const r2 = fakeR2({ now: () => NOW, failing: ['list'] });
  const { cron, logs } = setup({ r2 });
  await cron();
  assert.ok(logs.some((l) => l.includes('dump cleanup failed')));
});
