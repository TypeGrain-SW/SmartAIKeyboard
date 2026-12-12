import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRelay, REPORT_DAYS, MAX_NEW_ISSUES_PER_DAY } from '../src/relay.js';
import { LIMITS } from '../src/validate.js';
import { fakeD1, brokenD1, fakeLimiter, fakeContext, fakeGithub, fakeR2 } from './fakes.js';
import { NOW, javaReport, nativeReport } from './samples.js';

const URL_CRASH = 'https://crash-relay.example.workers.dev/v1/crash';

/** Report ids, unique across the tests (two relays can share one database). */
let reportIds = 0;

/** A relay with fresh fakes; [overrides] replace env bindings. */
function setup({ github = fakeGithub(), env = {}, now = NOW } = {}) {
  const logs = [];
  const log = { warn: (...args) => logs.push(args.join(' ')), info: (...args) => logs.push(args.join(' ')) };
  const relay = createRelay({ fetch: github.fetch, now: () => now, newId: () => `r-${++reportIds}`, log });
  const fullEnv = {
    DB: fakeD1(),
    INSTALL_LIMITER: fakeLimiter(),
    GLOBAL_LIMITER: fakeLimiter(),
    GITHUB_TOKEN: 'test-token',
    ISSUE_REPO: 'TypeGrain-SW/SmartAIKeyboard',
    ...env,
  };
  /** Sends [body] (an object is sent as JSON) and waits for the GitHub work too. */
  async function send(body, { method = 'POST', url = URL_CRASH, headers = {} } = {}) {
    const ctx = fakeContext();
    const init = { method, headers: { 'content-type': 'application/json', ...headers } };
    if (body !== undefined) init.body = typeof body === 'string' ? body : JSON.stringify(body);
    const response = await relay.fetch(new Request(url, init), fullEnv, ctx);
    await ctx.settle();
    const text = await response.text();
    return { status: response.status, json: text ? JSON.parse(text) : null, headers: response.headers };
  }
  return { relay, env: fullEnv, github, logs, send };
}

test('a valid report is accepted with 202, its signature and no issue yet', async () => {
  const { send } = setup();
  const { status, json } = await send(javaReport());
  assert.equal(status, 202);
  assert.match(json.signature, /^[0-9a-f]{64}$/);
  assert.equal(json.issue, null);
});

test('a new signature opens one labelled issue without the dump', async () => {
  const { send, github, env } = setup();
  const { json } = await send(javaReport({ dump: 'PRIVATE-DUMP' }));
  const [call] = github.of('issue');
  assert.equal(call.path, '/repos/TypeGrain-SW/SmartAIKeyboard/issues');
  assert.deepEqual(call.body.labels, ['type: bug', 'area: release']);
  assert.equal(call.body.title, 'Crash: IllegalStateException in SettingsActivity.onCreate');
  assert.doesNotMatch(call.body.body, /PRIVATE-DUMP/);
  const [row] = env.DB.query('SELECT issue_number FROM signatures WHERE signature = ?', json.signature);
  assert.equal(row.issue_number, 300);
});

test('the next report of a known signature answers with its issue', async () => {
  const { send, github } = setup();
  await send(javaReport());
  const { json } = await send(javaReport());
  assert.equal(json.issue, 300);
  assert.equal(github.of('issue').length, 1);
  assert.equal(github.of('comment').length, 0);
});

test('a known signature in a new app version adds one comment', async () => {
  const { send, github } = setup();
  await send(javaReport());
  await send(javaReport({ appVersion: '1.5.0 (build 10500)' }));
  await send(javaReport({ appVersion: '1.5.0 (build 10500)' }));
  const comments = github.of('comment');
  assert.equal(comments.length, 1);
  assert.equal(comments[0].path, '/repos/TypeGrain-SW/SmartAIKeyboard/issues/300/comments');
  assert.match(comments[0].body.body, /1\.5\.0 \(build 10500\)/);
});

test('a failed version comment is posted by a later report of the signature', async () => {
  const github = fakeGithub({ failing: ['comment'] });
  const { send, env } = setup({ github });
  await send(javaReport());
  await send(javaReport({ appVersion: '1.5.0 (build 10500)' }));
  assert.equal(github.of('comment').length, 1);
  github.heal('comment');
  await send(javaReport({ appVersion: '1.5.0 (build 10500)' }));
  await send(javaReport({ appVersion: '1.5.0 (build 10500)' }));
  const comments = github.of('comment');
  assert.equal(comments.length, 2);
  assert.match(comments[1].body.body, /1\.5\.0 \(build 10500\)/);
  assert.deepEqual(JSON.parse(env.DB.query('SELECT pending_versions FROM signatures')[0].pending_versions), []);
});

test('a version that arrives while the issue is being created is commented on later', async () => {
  const github = fakeGithub();
  const { send } = setup({ github });
  github.hold('issue');
  const first = send(javaReport());
  await new Promise((resolve) => setTimeout(resolve, 50)); // its issue is now being created
  await send(javaReport({ appVersion: '2.0' }));
  github.release();
  await first;
  const [issue] = github.of('issue');
  assert.doesNotMatch(issue.body.body, /`2\.0`/);
  await send(javaReport({ appVersion: '2.0' }));
  const comments = github.of('comment');
  assert.equal(comments.length, 1);
  assert.match(comments[0].body.body, /a new app version: `2\.0`/);
});

test('versions seen before the issue opened are in its body, not in comments', async () => {
  const github = fakeGithub({ failing: ['issue'] });
  const { send } = setup({ github });
  await send(javaReport());
  await send(javaReport({ appVersion: '1.5.0 (build 10500)' }));
  github.heal('issue');
  await send(javaReport({ appVersion: '1.5.0 (build 10500)' }));
  await send(javaReport());
  const issues = github.of('issue');
  assert.match(issues[issues.length - 1].body.body, /1\.4\.0 \(build 10400\)[\s\S]*1\.5\.0 \(build 10500\)/);
  assert.equal(github.of('comment').length, 0);
});

test('no dump, no file', async () => {
  const { send, github } = setup();
  await send(javaReport());
  assert.equal(github.of('file').length, 0);
});

test('a GitHub failure keeps the report, and the next report retries the issue', async () => {
  const github = fakeGithub({ failing: ['issue'] });
  const { send, env } = setup({ github });
  const first = await send(javaReport());
  assert.equal(first.status, 202);
  assert.equal(env.DB.query('SELECT * FROM reports').length, 1);
  assert.equal(env.DB.query('SELECT issue_number FROM signatures')[0].issue_number, null);
  github.heal('issue');
  await send(javaReport());
  assert.equal(github.of('issue').length, 2);
  assert.equal(env.DB.query('SELECT issue_number FROM signatures')[0].issue_number, 300);
});

test('a failed dump write does not stop the issue (#257: the dump goes to R2, dumps-relay.test.js)', async () => {
  const github = fakeGithub();
  const { send } = setup({ github, env: { LOGS: fakeR2({ failing: ['put'] }) } });
  await send(javaReport({ dump: 'State' }));
  assert.equal(github.of('issue').length, 1);
  assert.equal(github.of('file').length, 0);
});

test('without a GitHub token the report is still stored', async () => {
  const { send, github, env } = setup({ env: { GITHUB_TOKEN: undefined } });
  assert.equal((await send(javaReport())).status, 202);
  assert.equal(github.calls.length, 0);
  assert.equal(env.DB.query('SELECT * FROM reports').length, 1);
});

test('native reports are accepted', async () => {
  const { send, github } = setup();
  assert.equal((await send(nativeReport())).status, 202);
  assert.equal(github.of('issue')[0].body.title, 'Engine crash: signal 11 (SIGSEGV)');
});

test('other paths are 404 and other methods 405', async () => {
  const { send } = setup();
  assert.equal((await send(undefined, { url: 'https://x.example/' })).status, 404);
  assert.equal((await send(javaReport(), { url: 'https://x.example/v1/crash/extra' })).status, 404);
  const get = await send(undefined, { method: 'GET' });
  assert.equal(get.status, 405);
  assert.equal(get.headers.get('allow'), 'POST');
});

test('non-JSON content is refused', async () => {
  const { send } = setup();
  const wrongType = await send(JSON.stringify(javaReport()), { headers: { 'content-type': 'text/plain' } });
  assert.equal(wrongType.status, 415);
  const broken = await send('{"schema": 1,');
  assert.equal(broken.status, 400);
  assert.match(broken.json.error, /JSON/);
});

test('a JSON content type with a charset is fine', async () => {
  const { send } = setup();
  assert.equal((await send(javaReport(), { headers: { 'content-type': 'application/json; charset=utf-8' } })).status, 202);
});

test('bad fields answer 400 with a short reason', async () => {
  const { send, env } = setup();
  const { status, json } = await send(javaReport({ kind: 'other' }));
  assert.equal(status, 400);
  assert.match(json.error, /kind/);
  assert.equal(env.DB.query('SELECT * FROM reports').length, 0);
});

test('an oversize body is refused by its declared length', async () => {
  const { send } = setup();
  const { status } = await send(javaReport(), { headers: { 'content-length': String(LIMITS.maxBodyBytes + 1) } });
  assert.equal(status, 413);
});

test('an oversize body is refused by its actual size', async () => {
  const { send } = setup();
  const { status } = await send(javaReport({ dump: 'x'.repeat(LIMITS.maxBodyBytes) }));
  assert.equal(status, 413);
});

test('the per-install limit answers 429', async () => {
  const { send, env } = setup({ env: { INSTALL_LIMITER: fakeLimiter(1) } });
  assert.equal((await send(javaReport())).status, 202);
  assert.equal((await send(javaReport())).status, 429);
  assert.equal((await send(javaReport({ installId: 'other-install-0001' }))).status, 202);
  assert.deepEqual(env.INSTALL_LIMITER.keys, ['a1b2c3d4e5f6a7b8', 'a1b2c3d4e5f6a7b8', 'other-install-0001']);
});

test('reports without an install id share the "anon" key', async () => {
  const { send, env } = setup();
  const report = javaReport();
  delete report.installId;
  await send(report);
  assert.deepEqual(env.INSTALL_LIMITER.keys, ['anon']);
});

test('the global limit answers 429', async () => {
  const { send } = setup({ env: { GLOBAL_LIMITER: fakeLimiter(1) } });
  assert.equal((await send(javaReport())).status, 202);
  assert.equal((await send(javaReport({ installId: 'other-install-0001' }))).status, 429);
});

test('invalid requests do not use up the global limit', async () => {
  const { send } = setup({ env: { GLOBAL_LIMITER: fakeLimiter(1) } });
  assert.equal((await send(javaReport({ kind: 'other' }))).status, 400);
  assert.equal((await send('not json')).status, 400);
  assert.equal((await send(javaReport())).status, 202);
});

test('new issues stop at the daily cap; the reports are still stored', async () => {
  const { send, github, env } = setup();
  const stack = (i) => `java.lang.IllegalStateException\n    at com.github.dm17ryk.smartaikeyboard.Bug${i}.run(Bug${i}.kt:1)`;
  for (let i = 0; i <= MAX_NEW_ISSUES_PER_DAY; i++) assert.equal((await send(javaReport({ stack: stack(i) }))).status, 202);
  assert.equal(github.of('issue').length, MAX_NEW_ISSUES_PER_DAY);
  assert.equal(env.DB.query('SELECT * FROM reports').length, MAX_NEW_ISSUES_PER_DAY + 1);
});

/** A Java stack of its own signature for [i]. */
const bugStack = (i) => `java.lang.IllegalStateException\n    at com.github.dm17ryk.smartaikeyboard.Bug${i}.run(Bug${i}.kt:1)`;
const openedIssues = (env) => env.DB.query('SELECT count(*) AS n FROM signatures WHERE issue_number IS NOT NULL')[0].n;

test('two concurrent new signatures at one issue below the cap end at the cap', async () => {
  const github = fakeGithub();
  const { send, env } = setup({ github });
  for (let i = 0; i < MAX_NEW_ISSUES_PER_DAY - 1; i++) await send(javaReport({ stack: bugStack(i) }));
  assert.equal(openedIssues(env), MAX_NEW_ISSUES_PER_DAY - 1);
  // Both requests get past their checks while GitHub is still creating the first issue.
  github.hold('issue');
  const both = Promise.all([send(javaReport({ stack: bugStack('A') })), send(javaReport({ stack: bugStack('B') }))]);
  await new Promise((resolve) => setTimeout(resolve, 50));
  github.release();
  await both;
  assert.equal(openedIssues(env), MAX_NEW_ISSUES_PER_DAY);
});

test('an old signature that gets its issue late counts against that day', async () => {
  const github = fakeGithub({ failing: ['issue'] });
  const earlier = NOW - 3 * 24 * 3600_000;
  const early = setup({ github, now: earlier });
  assert.equal((await early.send(javaReport({ stack: bugStack('old'), time: earlier - 60_000 }))).status, 202);
  github.heal('issue');
  const { send, env } = setup({ github, env: { DB: early.env.DB } });
  for (let i = 0; i < MAX_NEW_ISSUES_PER_DAY - 1; i++) await send(javaReport({ stack: bugStack(i) }));
  await send(javaReport({ stack: bugStack('old') }));
  assert.equal(openedIssues(env), MAX_NEW_ISSUES_PER_DAY);
  await send(javaReport({ stack: bugStack('new') }));
  assert.equal(openedIssues(env), MAX_NEW_ISSUES_PER_DAY);
});

test('an unexpected failure answers 500 without details', async () => {
  const throwing = { limit: async () => { throw new Error('limiter exploded'); } };
  const { send, logs } = setup({ env: { INSTALL_LIMITER: throwing } });
  const { status, json } = await send(javaReport());
  assert.equal(status, 500);
  assert.doesNotMatch(json.error, /exploded/);
  assert.match(logs.join('\n'), /limiter exploded/);
});

test('the client address is never read, stored or logged', async () => {
  const { send, env, logs } = setup({ github: fakeGithub({ failing: ['issue'] }) });
  const ip = '203.0.113.77';
  await send(javaReport(), { headers: { 'cf-connecting-ip': ip, 'x-forwarded-for': ip, 'x-real-ip': ip } });
  const stored = JSON.stringify(env.DB.query('SELECT * FROM reports')) + JSON.stringify(env.DB.query('SELECT * FROM signatures'));
  assert.doesNotMatch(stored, /203\.0\.113\.77/);
  assert.doesNotMatch(logs.join('\n'), /203\.0\.113\.77/);
});

test('a storage outage answers 503 so the phone tries later', async () => {
  const { send, github } = setup({ env: { DB: brokenD1() } });
  assert.equal((await send(javaReport())).status, 503);
  assert.equal(github.calls.length, 0);
});

test('the scheduled cleanup deletes reports older than the kept days', async () => {
  const github = fakeGithub();
  const early = setup({ github });
  await early.send(javaReport());
  const later = setup({ github, env: { DB: early.env.DB }, now: NOW + REPORT_DAYS * 24 * 3600_000 + 1 });
  await later.send(javaReport());
  const ctx = fakeContext();
  await later.relay.scheduled({ scheduledTime: NOW }, later.env, ctx);
  await ctx.settle();
  assert.equal(later.env.DB.query('SELECT * FROM reports').length, 1);
});
