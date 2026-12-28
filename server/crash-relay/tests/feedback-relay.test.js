import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import {
  createRelay, FEEDBACK_DAYS, FEEDBACK_LOOKUP_PAGES, FEEDBACK_LOOKUP_PER_PAGE, FEEDBACK_RETRIES_PER_RUN, FEEDBACK_RETRY_FETCHES,
  MAX_FEEDBACK_PER_DAY, MAX_FEEDBACK_PER_INSTALL_PER_DAY,
} from '../src/relay.js';
import { FEEDBACK_KINDS, FEEDBACK_LIMITS, feedbackBody, feedbackMarker, validateFeedback } from '../src/feedback.js';
import { FEEDBACK_CLAIM_TIMEOUT_MS } from '../src/feedback-store.js';
import {
  EXPIRY_CRON, EXPIRY_DELETES_PER_RUN, EXPIRY_FETCH_BUDGET, EXPIRY_PAGES, EXPIRY_PER_PAGE, FEEDBACK_KEEP_DAYS, expireFeedbackIssues, hasMarkerLine,
} from '../src/feedback-expiry.js';
import { githubClient } from '../src/github-api.js';
import { fakeD1, flakyD1, brokenD1, fakeLimiter, fakeContext, fakeGithub, fakeR2 } from './fakes.js';
import { NOW, feedbackMessage, javaReport } from './samples.js';

const URL_FEEDBACK = 'https://crash-relay.example.workers.dev/v1/feedback';
const DAY_MS = 24 * 3600_000;

let ids = 0;

/** A relay with fresh fakes, as in relay.test.js; [env] replaces bindings, [now] the clock. */
function setup({ github = fakeGithub(), env = {}, now = NOW } = {}) {
  const logs = [];
  const log = { warn: (...args) => logs.push(args.join(' ')), info: (...args) => logs.push(args.join(' ')) };
  const clock = { now };
  const relay = createRelay({ fetch: github.fetch, now: () => clock.now, newId: () => `f-${++ids}`, log });
  const fullEnv = {
    DB: fakeD1(),
    INSTALL_LIMITER: fakeLimiter(),
    GLOBAL_LIMITER: fakeLimiter(),
    GITHUB_TOKEN: 'public-token',
    DUMP_TOKEN: 'private-token',
    ISSUE_REPO: 'TypeGrain-SW/SmartAIKeyboard',
    DUMP_REPO: 'TypeGrain-SW/SmartAIKeyboard-debug',
    ...env,
  };
  async function send(body, { method = 'POST', url = URL_FEEDBACK, headers = {} } = {}) {
    const ctx = fakeContext();
    const init = { method, headers: { 'content-type': 'application/json', ...headers } };
    if (body !== undefined) init.body = typeof body === 'string' ? body : JSON.stringify(body);
    const response = await relay.fetch(new Request(url, init), fullEnv, ctx);
    await ctx.settle();
    const text = await response.text();
    return { status: response.status, json: text ? JSON.parse(text) : null, headers: response.headers };
  }
  async function cron() {
    const ctx = fakeContext();
    await relay.scheduled({ scheduledTime: clock.now }, fullEnv, ctx);
    await ctx.settle();
  }
  /** The expiry's own trigger (#694): a run of its own, with its own calls. */
  async function expire() {
    const ctx = fakeContext();
    await relay.scheduled({ scheduledTime: clock.now, cron: EXPIRY_CRON }, fullEnv, ctx);
    await ctx.settle();
  }
  const rows = () => fullEnv.DB.query('SELECT * FROM feedback ORDER BY received, id');
  return { relay, env: fullEnv, github, logs, send, cron, expire, rows, clock };
}

test('a valid message of each kind is stored and filed in the private repo with its labels', async () => {
  for (const kind of FEEDBACK_KINDS) {
    const { send, github, rows } = setup();
    const message = feedbackMessage({ kind });
    const { status, json } = await send(message);
    assert.equal(status, 202, kind);
    // The app's messageId is the message's id at the relay.
    assert.equal(json.id, message.messageId);
    assert.deepEqual(Object.keys(json), ['id']);
    const [call] = github.of('issue');
    assert.equal(call.path, '/repos/TypeGrain-SW/SmartAIKeyboard-debug/issues');
    assert.deepEqual(call.body.labels, ['feedback', `feedback: ${kind}`]);
    assert.match(call.body.title, /The space bar stops working$/);
    assert.match(call.body.body, /After a long press on the space bar/);
    const [row] = rows();
    assert.equal(row.kind, kind);
    assert.equal(row.issue_number, 300);
  }
});

test('the private issue uses the private token, never the public one', async () => {
  const { send, github } = setup();
  await send(feedbackMessage());
  assert.equal(github.of('issue')[0].headers.get('authorization'), 'Bearer private-token');
  const own = setup({ env: { FEEDBACK_TOKEN: 'feedback-token', FEEDBACK_REPO: 'TypeGrain-SW/inbox' } });
  await own.send(feedbackMessage());
  const [call] = own.github.of('issue');
  assert.equal(call.headers.get('authorization'), 'Bearer feedback-token');
  assert.equal(call.path, '/repos/TypeGrain-SW/inbox/issues');
});

test('feedback is never filed in the public repo, even when configured so', async () => {
  const { send, github, rows, logs } = setup({ env: { FEEDBACK_REPO: 'TypeGrain-SW/SmartAIKeyboard' } });
  assert.equal((await send(feedbackMessage())).status, 202);
  assert.equal(github.of('issue').length, 0);
  assert.notEqual(rows()[0].payload, null);
  assert.match(logs.join('\n'), /public issue repo/);
});

test('once filed, the message is dropped from D1; the row stays for the limits', async () => {
  const { send, rows } = setup();
  await send(feedbackMessage());
  const [row] = rows();
  assert.equal(row.payload, null);
  assert.equal(row.install_id, 'f1e2d3c4-b5a6-4789-8abc-def012345678');
});

test('the install id and the client address are never posted', async () => {
  const { send, github, rows, logs } = setup({ github: fakeGithub() });
  const ip = '203.0.113.77';
  await send(feedbackMessage(), { headers: { 'cf-connecting-ip': ip, 'x-forwarded-for': ip } });
  const posted = JSON.stringify(github.calls.map((c) => c.body));
  assert.doesNotMatch(posted, /f1e2d3c4/);
  assert.doesNotMatch(posted + JSON.stringify(rows()) + logs.join('\n'), /203\.0\.113\.77/);
});

test('extra fields answer 400 with the code invalid, and nothing is stored', async () => {
  const { send, rows, github } = setup();
  const { status, json } = await send(feedbackMessage({ logs: 'x' }));
  assert.equal(status, 400);
  assert.equal(json.code, 'invalid');
  assert.match(json.error, /unknown field "logs"/);
  assert.equal(rows().length, 0);
  assert.equal(github.calls.length, 0);
});

test('a wrong kind and a missing install id answer 400 invalid', async () => {
  const { send } = setup();
  assert.equal((await send(feedbackMessage({ kind: 'crash' }))).json.code, 'invalid');
  assert.equal((await send(feedbackMessage({ installId: undefined }))).json.code, 'invalid');
});

test('the size caps answer 400 for a field and 413 for the body', async () => {
  const { send } = setup();
  const long = await send(feedbackMessage({ text: 'x'.repeat(FEEDBACK_LIMITS.maxTextChars + 1) }));
  assert.equal(long.status, 400);
  assert.match(long.json.error, /text is longer/);
  const huge = await send(feedbackMessage({ text: 'x'.repeat(FEEDBACK_LIMITS.maxBodyBytes) }));
  assert.equal(huge.status, 413);
  assert.equal(huge.json.code, 'too_large');
  const declared = await send(feedbackMessage(), { headers: { 'content-length': String(FEEDBACK_LIMITS.maxBodyBytes + 1) } });
  assert.equal(declared.status, 413);
});

test('broken requests answer with the code bad_request', async () => {
  const { send } = setup();
  const notJson = await send('{"schema": 1,');
  assert.equal(notJson.status, 400);
  assert.equal(notJson.json.code, 'bad_request');
  const wrongType = await send(JSON.stringify(feedbackMessage()), { headers: { 'content-type': 'text/plain' } });
  assert.equal(wrongType.status, 415);
  assert.equal(wrongType.json.code, 'bad_request');
  const get = await send(undefined, { method: 'GET' });
  assert.equal(get.status, 405);
  assert.equal(get.headers.get('allow'), 'POST');
});

test('one install may send a few messages a day; the next answers 429 install_limit', async () => {
  const { send, clock, rows } = setup();
  for (let i = 0; i < MAX_FEEDBACK_PER_INSTALL_PER_DAY; i++) {
    clock.now = NOW + i * 60_000;
    assert.equal((await send(feedbackMessage())).status, 202);
  }
  clock.now = NOW + 3600_000;
  const refused = await send(feedbackMessage());
  assert.equal(refused.status, 429);
  assert.equal(refused.json.code, 'install_limit');
  // A place frees when the first message is a day old: 23 hours from now.
  assert.equal(refused.headers.get('retry-after'), String(23 * 3600));
  assert.equal(rows().length, MAX_FEEDBACK_PER_INSTALL_PER_DAY);
  // Another install still gets through, and the first one again a day later.
  assert.equal((await send(feedbackMessage({ installId: 'another-install-0001' }))).status, 202);
  clock.now = NOW + DAY_MS + 1;
  assert.equal((await send(feedbackMessage())).status, 202);
});

test('the daily cap for everyone answers 429 daily_cap', async () => {
  const { send, rows } = setup({ github: fakeGithub({ failing: ['issue'] }) });
  for (let i = 0; i < MAX_FEEDBACK_PER_DAY; i++) {
    assert.equal((await send(feedbackMessage({ installId: `install-${String(i).padStart(4, '0')}` }))).status, 202);
  }
  const refused = await send(feedbackMessage({ installId: 'one-more-install' }));
  assert.equal(refused.status, 429);
  assert.equal(refused.json.code, 'daily_cap');
  assert.ok(Number(refused.headers.get('retry-after')) > 0);
  assert.equal(rows().length, MAX_FEEDBACK_PER_DAY);
});

test('refused messages do not count against the limits', async () => {
  const { send } = setup();
  for (let i = 0; i < MAX_FEEDBACK_PER_INSTALL_PER_DAY * 2; i++) await send(feedbackMessage({ kind: 'nope' }));
  assert.equal((await send(feedbackMessage())).status, 202);
});

test('feedback limits are apart from the crash limits', async () => {
  const { send } = setup({ env: { INSTALL_LIMITER: fakeLimiter(0), GLOBAL_LIMITER: fakeLimiter(0) } });
  assert.equal((await send(feedbackMessage())).status, 202);
  assert.equal((await send(javaReport(), { url: 'https://crash-relay.example.workers.dev/v1/crash' })).status, 429);
});

test('a GitHub failure keeps the message; the cron trigger files it later, once', async () => {
  const github = fakeGithub({ failing: ['issue'] });
  const { send, cron, rows } = setup({ github });
  assert.equal((await send(feedbackMessage())).status, 202);
  assert.equal(github.of('issue').length, 1);
  assert.equal(rows()[0].issue_number, null);
  assert.notEqual(rows()[0].payload, null);
  assert.equal(rows()[0].issue_claim, null);
  github.heal('issue');
  await cron();
  assert.equal(github.of('issue').length, 2);
  assert.equal(rows()[0].issue_number, 300);
  assert.equal(rows()[0].payload, null);
  await cron();
  assert.equal(github.of('issue').length, 2);
});

test('without any token the message waits in D1', async () => {
  const { send, github, rows } = setup({ env: { GITHUB_TOKEN: undefined, DUMP_TOKEN: undefined } });
  assert.equal((await send(feedbackMessage())).status, 202);
  assert.equal(github.calls.length, 0);
  assert.notEqual(rows()[0].payload, null);
});

test('the cron trigger files the oldest waiting messages first, a limited number per run', async () => {
  const github = fakeGithub({ failing: ['issue'] });
  const { send, cron, rows, clock } = setup({ github });
  const count = FEEDBACK_RETRIES_PER_RUN + 2;
  for (let i = 0; i < count; i++) {
    clock.now = NOW + i * 1000;
    await send(feedbackMessage({ installId: `install-${String(i).padStart(4, '0')}`, title: `Message ${i}` }));
  }
  github.heal('issue');
  const before = github.of('issue').length;
  await cron();
  const filed = github.of('issue').slice(before);
  assert.equal(filed.length, FEEDBACK_RETRIES_PER_RUN);
  assert.match(filed[0].body.title, /Message 0$/);
  assert.equal(rows().filter((r) => r.issue_number === null).length, 2);
});

test('the cron trigger deletes feedback older than the kept days, filed or not', async () => {
  const github = fakeGithub({ failing: ['issue'] });
  const { send, cron, rows, clock } = setup({ github });
  await send(feedbackMessage());
  clock.now = NOW + FEEDBACK_DAYS * DAY_MS + 1;
  await send(feedbackMessage({ installId: 'later-install-01' }));
  await cron();
  assert.equal(rows().length, 1);
  assert.equal(rows()[0].install_id, 'later-install-01');
});

test('a replayed message (the phone never got the 202) is one row, one issue and one place in the limits', async () => {
  const { send, github, rows } = setup();
  const message = feedbackMessage();
  const first = await send(message);
  // The connection drops before the phone reads the answer: the outbox sends the same body again.
  const again = await send(message);
  const third = await send(message);
  for (const answer of [first, again, third]) {
    assert.equal(answer.status, 202);
    assert.deepEqual(answer.json, { id: message.messageId });
  }
  assert.equal(rows().length, 1);
  assert.equal(github.of('issue').length, 1);
  // The retries took no place: the install still has all but one of its messages for the day.
  for (let i = 1; i < MAX_FEEDBACK_PER_INSTALL_PER_DAY; i++) assert.equal((await send(feedbackMessage())).status, 202);
  assert.equal((await send(feedbackMessage())).json.code, 'install_limit');
});

test('a replay is answered 202 even when the install has reached its limit since', async () => {
  const { send, rows } = setup();
  const message = feedbackMessage();
  await send(message);
  for (let i = 1; i < MAX_FEEDBACK_PER_INSTALL_PER_DAY; i++) await send(feedbackMessage());
  assert.equal((await send(feedbackMessage())).status, 429);
  const replay = await send(message);
  assert.equal(replay.status, 202);
  assert.equal(replay.json.id, message.messageId);
  assert.equal(rows().length, MAX_FEEDBACK_PER_INSTALL_PER_DAY);
});

test('a replay of a message still waiting for its issue is not filed twice', async () => {
  const github = fakeGithub({ failing: ['issue'] });
  const { send, cron, rows } = setup({ github });
  const message = feedbackMessage();
  await send(message);
  github.heal('issue');
  assert.equal((await send(message)).status, 202);
  // The replay files nothing itself; the cron trigger files the one row once.
  assert.equal(github.of('issue').length, 1);
  await cron();
  assert.equal(github.of('issue').length, 2);
  assert.equal(rows().length, 1);
  assert.equal(rows()[0].issue_number, 300);
});

test('a late replay on day 89 is still known by its row, after the daily cleanup', async () => {
  assert.equal(FEEDBACK_DAYS, 90);
  const { send, cron, rows, clock, github } = setup();
  const message = feedbackMessage();
  await send(message);
  // The app gives up after 30 days, so a retry comes well before this; the row is still there.
  clock.now = NOW + (FEEDBACK_DAYS - 1) * DAY_MS;
  await cron();
  const late = await send(message);
  assert.equal(late.status, 202);
  assert.equal(late.json.id, message.messageId);
  assert.equal(rows().length, 1);
  assert.equal(github.of('issue').length, 1);
});

test('a message id is the same message whatever its case', async () => {
  const { send, rows } = setup();
  const message = feedbackMessage();
  await send(message);
  assert.equal((await send({ ...message, messageId: message.messageId.toUpperCase() })).status, 202);
  assert.equal(rows().length, 1);
});

test('a message without a message id, or with one that is not a UUID, answers 400 invalid', async () => {
  const { send, rows } = setup();
  assert.equal((await send(feedbackMessage({ messageId: undefined }))).json.code, 'invalid');
  assert.equal((await send(feedbackMessage({ messageId: 'f-1' }))).json.code, 'invalid');
  assert.equal((await send(feedbackMessage({ messageId: `${'a'.repeat(36)}` }))).json.code, 'invalid');
  assert.equal(rows().length, 0);
});

test('a storage outage answers 503 unavailable so the phone keeps the message', async () => {
  const { send, github } = setup({ env: { DB: brokenD1() } });
  const { status, json, headers } = await send(feedbackMessage());
  assert.equal(status, 503);
  assert.equal(json.code, 'unavailable');
  assert.equal(headers.get('retry-after'), '60');
  assert.equal(github.calls.length, 0);
});

// --- GitHub's outcome not known (#278): an issue made once, found again by its hidden marker ---

test('the issue body ends with the hidden marker of the message id, and nothing else of it', async () => {
  const { send, github } = setup();
  const message = feedbackMessage();
  await send(message);
  const [issue] = github.issues;
  assert.ok(issue.body.trimEnd().endsWith(feedbackMarker(message.messageId)));
  assert.equal(feedbackMarker(message.messageId), `<!-- feedback-id: ${message.messageId} -->`);
  assert.ok(!issue.body.includes(message.installId));
});

test('an issue whose answer from GitHub was lost is found by its marker, not filed again', async () => {
  const github = fakeGithub({ lost: ['issue'] });
  const { send, cron, rows } = setup({ github });
  const message = feedbackMessage();
  assert.equal((await send(message)).status, 202);
  // GitHub made the issue, but its answer never came: the row does not know it.
  assert.equal(github.issues.length, 1);
  assert.equal(rows()[0].issue_number, null);
  assert.notEqual(rows()[0].issue_tried, null);
  assert.equal(rows()[0].issue_claim, null);
  github.heal('issue');
  await cron();
  assert.equal(github.of('issue').length, 1);
  assert.equal(github.of('list').length, 1);
  assert.equal(rows()[0].issue_number, 300);
  assert.equal(rows()[0].payload, null);
  // The look-up asks only for issues since the message arrived (a minute earlier, for clock skew).
  assert.equal(github.of('list')[0].query.get('since'), new Date(NOW - 60_000).toISOString());
  assert.equal(github.of('list')[0].query.get('state'), 'all');
});

test('an issue filed whose number could not be stored is found after the claim lapses, not filed again', async () => {
  const db = flakyD1(fakeD1(), /SET issue_number/);
  const { send, cron, rows, clock, github, logs } = setup({ env: { DB: db } });
  assert.equal((await send(feedbackMessage())).status, 202);
  assert.equal(github.issues.length, 1);
  assert.equal(rows()[0].issue_number, null);
  assert.match(logs.join('\n'), /issue #300 filed but not stored/);
  // The claim still holds: the cron trigger leaves the message alone meanwhile.
  db.heal();
  await cron();
  // (Only the filing call so far; the daily expiry's look-up by label is not a filing.)
  assert.equal(github.calls.length - github.of('labelled').length, 1);
  assert.equal(rows()[0].issue_number, null);
  // Once it lapses, the issue is found by its marker and its number stored.
  clock.now = NOW + FEEDBACK_CLAIM_TIMEOUT_MS + 1;
  await cron();
  assert.equal(github.of('issue').length, 1);
  assert.equal(rows()[0].issue_number, 300);
  assert.equal(rows()[0].payload, null);
});

test('a number that fails to store once is stored again at once, with no second issue', async () => {
  const db = flakyD1(fakeD1(), /SET issue_number/, 1);
  const { send, rows, github } = setup({ env: { DB: db } });
  await send(feedbackMessage());
  assert.equal(github.of('issue').length, 1);
  assert.equal(rows()[0].issue_number, 300);
  assert.equal(rows()[0].issue_claim, null);
});

test('when the look-up fails, nothing is filed blind: the message waits', async () => {
  const github = fakeGithub({ lost: ['issue'], failing: ['list'] });
  const { send, cron, rows } = setup({ github });
  await send(feedbackMessage());
  github.heal('issue');
  await cron();
  await cron();
  assert.equal(github.of('issue').length, 1);
  assert.equal(github.issues.length, 1);
  assert.equal(rows()[0].issue_number, null);
  assert.equal(rows()[0].issue_claim, null);
  github.heal('list');
  await cron();
  assert.equal(github.of('issue').length, 1);
  assert.equal(rows()[0].issue_number, 300);
});

test('a message tried before but never made is filed once the look-up finds nothing', async () => {
  const github = fakeGithub({ failing: ['issue'] });
  const { send, cron, rows } = setup({ github });
  await send(feedbackMessage());
  assert.equal(github.issues.length, 0);
  github.heal('issue');
  await cron();
  assert.equal(github.of('list').length, 1);
  assert.equal(github.issues.length, 1);
  assert.equal(rows()[0].issue_number, 300);
});

// Look-ups with many issues in the private repo (#734).

/** A relay whose fake GitHub dates the issues it makes by the relay's clock, so creation times follow the test. */
function setupDated(options = {}) {
  let relay = null;
  const github = fakeGithub({ ...options, clock: () => relay.clock.now });
  relay = setup({ github });
  return relay;
}
const lookupMax = FEEDBACK_LOOKUP_PAGES * FEEDBACK_LOOKUP_PER_PAGE;

test('a message with too many older issues to look through waits, and the retry goes on with the later ones (#734)', async () => {
  const { send, cron, rows, clock, github, logs } = setupDated({ failing: ['issue'] });
  const stuck = feedbackMessage({ installId: 'install-stuck', title: 'Stuck' });
  await send(stuck);
  // More old issues than the look-up reads, all updated after the first message arrived but before the next ones.
  for (let i = 0; i <= lookupMax; i++) github.seed({ createdAt: NOW - 30 * DAY_MS + i, updatedAt: NOW + 3600_000, labels: ['other'] });
  clock.now = NOW + 2 * 3600_000;
  await send(feedbackMessage({ installId: 'install-later', title: 'Later' }));
  github.heal('issue');
  clock.now = NOW + 3 * 3600_000;
  await cron();
  // The first message's look-up read its pages and gave up: it waits, filed nowhere, its claim free.
  assert.equal(github.of('list').filter((c) => c.query.get('since') === new Date(NOW - 60_000).toISOString()).length, FEEDBACK_LOOKUP_PAGES);
  const row = (id) => rows().find((r) => r.id === id);
  assert.equal(row(stuck.messageId).issue_number, null);
  assert.equal(row(stuck.messageId).issue_claim, null);
  assert.match(logs.join('\n'), /not filed again blind/);
  // The later message is filed all the same, once.
  const filed = github.issues.filter((i) => i.labels.includes('feedback'));
  assert.equal(filed.length, 1);
  assert.match(filed[0].title, /Later$/);
  assert.notEqual(rows().find((r) => r.install_id === 'install-later').issue_number, null);
  // Nothing is filed blind for the first one at the next run either.
  await cron();
  assert.equal(github.issues.filter((i) => i.labels.includes('feedback')).length, 1);
});

test('an issue whose answer was lost is found on the first page, however many issues were made after it (#734)', async () => {
  const { send, cron, rows, clock, github } = setupDated({ lost: ['issue'] });
  await send(feedbackMessage());
  assert.equal(github.issues.length, 1);
  for (let i = 0; i < lookupMax + 500; i++) github.seed({ createdAt: NOW + 3600_000 + i, labels: ['other'] });
  github.heal('issue');
  clock.now = NOW + 2 * 3600_000;
  await cron();
  assert.equal(github.of('list').length, 1);
  assert.equal(github.of('issue').length, 1);
  assert.equal(rows()[0].issue_number, 300);
});

test('a message never made is filed after one page, however many issues were made after its send (#734)', async () => {
  const { send, cron, rows, clock, github } = setupDated({ failing: ['issue'] });
  await send(feedbackMessage());
  for (let i = 0; i < lookupMax + 500; i++) github.seed({ createdAt: NOW + 3600_000 + i, labels: ['other'] });
  github.heal('issue');
  clock.now = NOW + 2 * 3600_000;
  await cron();
  assert.equal(github.of('list').length, 1);
  assert.equal(github.of('issue').length, 2);
  assert.equal(github.issues.filter((i) => i.labels.includes('feedback')).length, 1);
  assert.notEqual(rows()[0].issue_number, null);
});

test('the look-up reaches the issue of the latest send, past issues made after the first one (#734)', async () => {
  const { send, cron, rows, clock, github } = setupDated({ failing: ['issue'] });
  await send(feedbackMessage());
  // Another issue an hour after the first send, which made none.
  github.seed({ createdAt: NOW + 3600_000, labels: ['other'] });
  // A day later the cron sends it again: GitHub makes the issue, but its answer is lost.
  github.heal('issue');
  github.lose('issue');
  clock.now = NOW + DAY_MS;
  await cron();
  assert.equal(github.issues.filter((i) => i.labels.includes('feedback')).length, 1);
  assert.equal(rows()[0].issue_number, null);
  assert.equal(rows()[0].issue_tried, NOW);
  assert.equal(rows()[0].issue_sent, NOW + DAY_MS);
  // The next day's look-up finds it, so no second issue is made.
  github.heal('issue');
  clock.now = NOW + 2 * DAY_MS;
  await cron();
  assert.equal(github.issues.filter((i) => i.labels.includes('feedback')).length, 1);
  assert.equal(rows()[0].issue_number, github.issues.find((i) => i.labels.includes('feedback')).number);
});

test('a message sent by the Worker before issue_sent is looked up among all the issues since it arrived (#734)', async () => {
  const { send, cron, rows, clock, github, env } = setupDated({ failing: ['issue'] });
  const message = feedbackMessage();
  await send(message);
  // The row as that Worker leaves it: issue_tried is the first send only, issue_sent is not there.
  env.DB.query('UPDATE feedback SET issue_sent = NULL');
  assert.equal(rows()[0].issue_tried, NOW);
  // Another issue an hour after the first send; a day later that Worker sent the message again, and
  // GitHub made its issue, but the answer was lost.
  github.seed({ createdAt: NOW + 3600_000, labels: ['other'] });
  const made = github.seed({ createdAt: NOW + DAY_MS, body: `Feedback\n\n${feedbackMarker(message.messageId)}` });
  github.heal('issue');
  clock.now = NOW + 2 * DAY_MS;
  await cron();
  // Found past the other issue, so no second issue is made.
  assert.equal(github.of('issue').length, 1); // the first, failed send
  assert.equal(github.issues.filter((i) => i.labels.includes('feedback')).length, 1);
  assert.equal(rows()[0].issue_number, made);
});

test('a message sent by the Worker before issue_sent, with no issue, is filed once and keeps its latest send (#734)', async () => {
  const { send, cron, rows, clock, github, env } = setupDated({ failing: ['issue'] });
  await send(feedbackMessage());
  env.DB.query('UPDATE feedback SET issue_sent = NULL');
  github.seed({ createdAt: NOW + 3600_000, labels: ['other'] });
  github.heal('issue');
  github.lose('issue');
  clock.now = NOW + 2 * DAY_MS;
  await cron();
  // Not found: sent again, its answer lost. From now on the row knows its latest send.
  assert.equal(rows()[0].issue_tried, NOW);
  assert.equal(rows()[0].issue_sent, NOW + 2 * DAY_MS);
  github.heal('issue');
  clock.now = NOW + 3 * DAY_MS;
  await cron();
  assert.equal(github.issues.filter((i) => i.labels.includes('feedback')).length, 1);
  assert.equal(rows()[0].issue_number, github.issues.find((i) => i.labels.includes('feedback')).number);
});

test('a marker quoted in another message (its contact) is not taken for the issue of this one', async () => {
  const github = fakeGithub({ failing: ['issue'] });
  const { send, cron, rows, clock } = setup({ github });
  const victim = '0f0f0f0f-0f0f-4f0f-8f0f-0f0f0f0f0f0f';
  // Someone puts the other message's marker in their contact (inline code in their issue's body).
  await send(feedbackMessage({ contact: feedbackMarker(victim) }));
  clock.now = NOW + 1000;
  await send(feedbackMessage({ messageId: victim, title: 'The real one' }));
  // Neither reached GitHub; both were tried, so the cron looks each one up before filing it.
  github.heal('issue');
  await cron();
  assert.ok(github.issues[0].body.includes(feedbackMarker(victim)));
  assert.equal(github.issues.length, 2);
  assert.equal(rows().find((r) => r.id === victim).issue_number, 301);
  assert.ok(github.issues[1].body.trimEnd().endsWith(feedbackMarker(victim)));
});

// Deleting feedback issues a year old (#694): the privacy policy says "deleted one year after it arrived".

const YEAR_MS = FEEDBACK_KEEP_DAYS * DAY_MS;
let uuids = 0;
const uuid = () => `00000000-0000-4000-8000-${String(++uuids).padStart(12, '0')}`;
/** The body the relay files: some text, then the hidden marker as its last line. */
const filedBody = (id = uuid()) => `Sent from the app.\n\nThe text of the message.\n\n${feedbackMarker(id)}\n`;
const seedFeedback = (github, ageMs, extra = {}) => github.seed({ createdAt: NOW - ageMs, body: filedBody(), ...extra });
const remaining = (github) => github.issues.map((issue) => issue.number);

test('a year is 365 days', () => {
  assert.equal(FEEDBACK_KEEP_DAYS, 365);
});

test('feedback a year old is deleted, newer feedback is kept', async () => {
  const github = fakeGithub();
  const old = seedFeedback(github, YEAR_MS + DAY_MS);
  const older = seedFeedback(github, 2 * YEAR_MS);
  const newer = seedFeedback(github, YEAR_MS - DAY_MS);
  const fresh = seedFeedback(github, 0);
  const { expire } = setup({ github, env: { FEEDBACK_EXPIRY: 'delete' } });
  await expire();
  assert.deepEqual(remaining(github), [newer, fresh]);
  assert.equal(github.of('delete').length, 2);
  assert.ok(![old, older].some((n) => remaining(github).includes(n)));
});

test('a message one second younger than the limit is NOT deleted; the limit day itself is', async () => {
  const github = fakeGithub();
  const youngerBySecond = seedFeedback(github, YEAR_MS - 1000);
  const onTheLimit = seedFeedback(github, YEAR_MS);
  const { expire } = setup({ github, env: { FEEDBACK_EXPIRY: 'delete' } });
  await expire();
  assert.deepEqual(remaining(github), [youngerBySecond]);
  assert.ok(onTheLimit !== youngerBySecond);
});

test('messages that were stored before, with no row in D1, are deleted too', async () => {
  const github = fakeGithub();
  const old = seedFeedback(github, YEAR_MS + 1000, { state: 'closed' });
  const { expire, rows } = setup({ github, env: { FEEDBACK_EXPIRY: 'delete' } });
  assert.equal(rows().length, 0);
  await expire();
  assert.equal(remaining(github).includes(old), false);
});

test('only issues the relay filed are touched: no label, no marker, a pull request, or a marker inside a line stay', async () => {
  const github = fakeGithub();
  const age = 2 * YEAR_MS;
  const keep = [
    github.seed({ createdAt: NOW - age, labels: ['crash'], body: filedBody() }),
    github.seed({ createdAt: NOW - age, labels: ['feedback'], body: 'A note written by hand.' }),
    github.seed({ createdAt: NOW - age, labels: ['feedback'], body: filedBody(), pull: true }),
    github.seed({ createdAt: NOW - age, labels: ['feedback'], body: `Quoted ${feedbackMarker(uuid())} in the middle.` }),
    github.seed({ createdAt: NOW - age, labels: ['feedback'], body: `\`${feedbackMarker(uuid())}\`` }),
  ];
  const { expire, logs } = setup({ github, env: { FEEDBACK_EXPIRY: 'delete' } });
  await expire();
  assert.deepEqual(remaining(github), keep);
  assert.equal(github.of('delete').length, 0);
  // The ones that are old but not deletable are counted in the log line (the labelled ones: four).
  assert.match(logs.find((l) => l.includes('feedback expiry')), /0 due, 0 deleted, 4 old but not deletable$/);
});

test('an issue whose body was edited keeps being found: a note below the marker, a Windows line end, a marker in the middle', async () => {
  const github = fakeGithub();
  const age = 2 * YEAR_MS;
  const edited = [
    github.seed({ createdAt: NOW - age, body: `${filedBody()}\nTriage: asked the user for a log.\n` }),
    github.seed({ createdAt: NOW - age, body: filedBody().replaceAll('\n', '\r\n') }),
    github.seed({ createdAt: NOW - age, body: `Note first.\n${feedbackMarker(uuid())}\nand a note after it.` }),
    github.seed({ createdAt: NOW - age, body: `${feedbackMarker(uuid())}  ` }),
  ];
  const { expire } = setup({ github, env: { FEEDBACK_EXPIRY: 'delete' } });
  await expire();
  assert.deepEqual(remaining(github).filter((n) => edited.includes(n)), []);
});

test('no text of a message can make the marker line: the marker put into every field never stands alone', () => {
  const id = '11111111-2222-4333-8444-555555555555';
  const marker = feedbackMarker(id);
  const separators = ['', '\n', '\n\n', '  ', '\t', ' ', ' ', '\u0085', '\n> ', '\n- ', '`', '`\n', '*\n', '\\\n'];
  let accepted = 0;
  for (const sep of separators) {
    const probes = [
      `${sep}${marker}`, `${marker}${sep}`, `x${sep}${marker}${sep}y`, `${sep}${marker}${sep}`,
    ];
    for (const probe of probes) {
      const message = feedbackMessage({
        title: probe, text: probe, contact: probe,
        device: { build: probe, model: probe, android: probe },
      });
      const checked = validateFeedback(message);
      if (!checked.ok) continue; // refused fields never reach an issue
      accepted++;
      const body = feedbackBody(checked.feedback, NOW, 'aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee');
      const lines = body.split('\n').filter((l) => hasMarkerLine(l));
      assert.equal(lines.length, 1, JSON.stringify(probe));
      assert.equal(lines[0], feedbackMarker('aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee'));
      // The same under every field alone, so one field's cover cannot hide another's hole.
      for (const fields of [{ title: probe }, { text: probe }, { contact: probe }, { device: { build: probe, model: 'm', android: 'a' } }]) {
        const one = validateFeedback(feedbackMessage(fields));
        if (!one.ok) continue;
        const text = feedbackBody(one.feedback, NOW, 'aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee');
        assert.equal(text.split('\n').filter((l) => hasMarkerLine(l)).length, 1, JSON.stringify(fields));
      }
    }
  }
  assert.ok(accepted > 10, 'the probes must pass the check at least sometimes, or the test proves nothing');
});

test('the dry run deletes nothing and logs counts only, never the text', async () => {
  const github = fakeGithub();
  const secret = 'my-secret-wish-text';
  github.seed({ createdAt: NOW - 2 * YEAR_MS, title: secret, body: `${secret}\n\n${feedbackMarker(uuid())}\n` });
  const { expire, logs } = setup({ github });
  await expire();
  assert.equal(github.issues.length, 1);
  assert.equal(github.of('delete').length, 0);
  const line = logs.find((l) => l.includes('feedback expiry'));
  assert.match(line, /dry run\): 1 due, 0 deleted/);
  assert.ok(!logs.join('\n').includes(secret));
  assert.ok(!logs.join('\n').includes('private-token'));
});

test('anything but "delete" in FEEDBACK_EXPIRY is a dry run', async () => {
  for (const value of [undefined, '', 'dry', 'DELETE', 'true']) {
    const github = fakeGithub();
    seedFeedback(github, 2 * YEAR_MS);
    const { expire } = setup({ github, env: { FEEDBACK_EXPIRY: value } });
    await expire();
    assert.equal(github.issues.length, 1, String(value));
  }
});

test('a failed delete is tried again at the next run; the run stops at the first failure', async () => {
  const github = fakeGithub({ failing: ['delete'] });
  const a = seedFeedback(github, 2 * YEAR_MS);
  const b = seedFeedback(github, 2 * YEAR_MS + 1000);
  const { expire, logs } = setup({ github, env: { FEEDBACK_EXPIRY: 'delete' } });
  await expire();
  assert.equal(github.issues.filter((i) => i.labels.includes('feedback')).length, 2);
  assert.equal(github.of('delete').length, 1, 'stops at the first failure');
  assert.ok(logs.some((l) => l.includes('feedback expiry failed')));
  github.heal('delete');
  await expire();
  assert.deepEqual(remaining(github).filter((n) => n === a || n === b), []);
});

test('a refusal inside a 200 answer (no right to delete) counts as a failure', async () => {
  const github = fakeGithub({ refuseDeletes: true });
  seedFeedback(github, 2 * YEAR_MS);
  const { expire, logs } = setup({ github, env: { FEEDBACK_EXPIRY: 'delete' } });
  await expire();
  assert.ok(logs.some((l) => l.includes('refused: FORBIDDEN')));
  assert.equal(github.issues.filter((i) => i.labels.includes('feedback')).length, 1);
});

test('a failure raises one alert issue, and a second failure does not make another', async () => {
  const github = fakeGithub({ failing: ['delete'] });
  seedFeedback(github, 2 * YEAR_MS);
  const { expire } = setup({ github, env: { FEEDBACK_EXPIRY: 'delete' } });
  await expire();
  await expire();
  const alerts = github.issues.filter((i) => i.labels.includes('relay-alert'));
  assert.equal(alerts.length, 1);
  assert.ok(!/feedback-id|Sent from the app/.test(alerts[0].body));
  assert.match(alerts[0].body, /answered 500/);
});

test('a dry run that fails files no alert, and the log line holds no query', async () => {
  const github = fakeGithub({ failing: ['labelled'] });
  const { expire, logs } = setup({ github });
  await expire();
  assert.equal(github.of('issue').length, 0);
  const line = logs.find((l) => l.includes('feedback expiry failed'));
  assert.match(line, /GitHub GET \/repos\/TypeGrain-SW\/SmartAIKeyboard-debug\/issues answered 500$/);
});

test('the daily run makes no expiry call, and the expiry run does not clean the relay\'s own rows', async () => {
  const github = fakeGithub();
  seedFeedback(github, 2 * YEAR_MS);
  const { send, cron, expire, rows, clock } = setup({ github, env: { FEEDBACK_EXPIRY: 'delete' } });
  await send(feedbackMessage());
  assert.equal(rows().length, 1);
  clock.now = NOW + (FEEDBACK_DAYS + 1) * DAY_MS;
  await expire();
  assert.equal(rows().length, 1, 'the expiry run leaves the D1 rows');
  assert.equal(github.of('delete').length, 1);
  const seeded = seedFeedback(github, 3 * YEAR_MS);
  await cron();
  assert.equal(rows().length, 0, 'the daily run cleans them');
  assert.equal(github.of('delete').length, 1, 'and makes no expiry call');
  assert.ok(remaining(github).includes(seeded));
});

test('NOT_FOUND on a delete is a failure: GitHub also says it when the token may not reach the issue', async () => {
  const github = fakeGithub();
  github.refuseDeletes('NOT_FOUND');
  seedFeedback(github, 2 * YEAR_MS);
  seedFeedback(github, 2 * YEAR_MS + 1000);
  const { expire, logs } = setup({ github, env: { FEEDBACK_EXPIRY: 'delete' } });
  await expire();
  assert.match(logs.find((l) => l.includes('feedback expiry (')), /\(delete\): 2 due, 0 deleted/);
  assert.ok(logs.some((l) => l.includes('refused: NOT_FOUND')));
  assert.equal(github.issues.filter((i) => i.labels.includes('relay-alert')).length, 1);
  assert.equal(github.of('delete').length, 1, 'stops at the first failure');
});

test('a 200 answer with no result and no errors is a failure, not a deletion', async () => {
  const github = fakeGithub();
  github.emptyDeletes();
  seedFeedback(github, 2 * YEAR_MS);
  const { expire, logs } = setup({ github, env: { FEEDBACK_EXPIRY: 'delete' } });
  await expire();
  assert.match(logs.find((l) => l.includes('feedback expiry (')), /1 due, 0 deleted/);
  assert.ok(logs.some((l) => l.includes('answered without a result')));
  assert.equal(github.issues.filter((i) => i.labels.includes('relay-alert')).length, 1);
});

test('an issue with a time that cannot be read is never taken for old, and is counted', async () => {
  const github = fakeGithub();
  const odd = github.seed({ rawCreatedAt: 'not a time', body: filedBody() });
  const old = seedFeedback(github, 2 * YEAR_MS);
  const { expire, logs } = setup({ github, env: { FEEDBACK_EXPIRY: 'delete' } });
  await expire();
  assert.deepEqual(remaining(github), [odd]);
  assert.ok(old);
  assert.match(logs.find((l) => l.includes('feedback expiry')), /1 due, 1 deleted, 1 old but not deletable/);
});

test('more than a page of old issues: every page is read, deletes are capped per run, all go within a few runs', async () => {
  const github = fakeGithub();
  const total = 130;
  for (let i = 0; i < total; i++) seedFeedback(github, 2 * YEAR_MS + i * 1000);
  const { expire, logs } = setup({ github, env: { FEEDBACK_EXPIRY: 'delete' } });
  await expire();
  assert.match(logs.find((l) => l.includes('feedback expiry')), new RegExp(`${total} due, ${EXPIRY_DELETES_PER_RUN} deleted`));
  assert.equal(github.of('labelled').length, 2, 'the second page was read');
  for (let run = 0; run < Math.ceil(total / EXPIRY_DELETES_PER_RUN) && github.issues.length > 0; run++) await expire();
  assert.equal(github.issues.length, 0);
});

test('a window full of issues that cannot be deleted is reported, in delete mode by the alert', async () => {
  const github = fakeGithub();
  for (let i = 0; i < EXPIRY_PAGES * EXPIRY_PER_PAGE; i++) github.seed({ createdAt: NOW - 2 * YEAR_MS + i * 1000, body: 'Edited by hand, no marker.' });
  const reachedLater = seedFeedback(github, YEAR_MS + DAY_MS);
  const dry = setup({ github });
  await dry.expire();
  const window = EXPIRY_PAGES * EXPIRY_PER_PAGE;
  assert.match(dry.logs.find((l) => l.includes('feedback expiry (')), new RegExp(`0 due, 0 deleted, ${window} old but not deletable, window full$`));
  assert.equal(github.of('issue').length, 0, 'a dry run files no alert');
  const live = setup({ github, env: { FEEDBACK_EXPIRY: 'delete' } });
  await live.expire();
  const alerts = github.issues.filter((i) => i.labels.includes('relay-alert'));
  assert.equal(alerts.length, 1);
  assert.match(alerts[0].body, new RegExp(`hold none that can be deleted \\(${window} not deletable\\)`));
  assert.ok(remaining(github).includes(reachedLater), 'not reached, not deleted');
});

test('a full window that still holds deletable issues is no alert: it is making progress', async () => {
  const github = fakeGithub();
  for (let i = 0; i < EXPIRY_PAGES * EXPIRY_PER_PAGE; i++) seedFeedback(github, 2 * YEAR_MS + i * 1000);
  const { expire, logs } = setup({ github, env: { FEEDBACK_EXPIRY: 'delete' } });
  await expire();
  const window = EXPIRY_PAGES * EXPIRY_PER_PAGE;
  assert.match(logs.find((l) => l.includes('feedback expiry (')), new RegExp(`${window} due, ${EXPIRY_DELETES_PER_RUN} deleted, 0 old but not deletable, window full$`));
  assert.equal(github.issues.filter((i) => i.labels.includes('relay-alert')).length, 0);
});

test('a clock that is not a number is refused before anything is read', async () => {
  const github = fakeGithub();
  const client = githubClient({ fetch: github.fetch, token: 't' });
  for (const now of [NaN, undefined, Infinity, '1767225600000', null]) {
    await assert.rejects(expireFeedbackIssues(client, 'o/r', { now, apply: true }), TypeError);
  }
  assert.equal(github.calls.length, 0);
});

test('each run stays within the 50 GitHub calls of an invocation: the daily retry, and the expiry with the most it can do', async () => {
  const github = fakeGithub({ failing: ['issue'] });
  const { send, cron, expire, clock } = setup({ github, env: { FEEDBACK_EXPIRY: 'delete' } });
  // 20 messages that GitHub did not take, each already tried (so each needs a look-up before filing).
  for (let i = 0; i < FEEDBACK_RETRIES_PER_RUN; i++) {
    clock.now = NOW + i * 1000;
    await send(feedbackMessage({ installId: `install-${String(i).padStart(4, '0')}` }));
  }
  github.heal('issue');
  for (let i = 0; i < 100; i++) seedFeedback(github, 2 * YEAR_MS + i * 1000);
  clock.now = NOW + 60_000;
  let before = github.calls.length;
  await cron();
  const daily = github.calls.length - before;
  assert.ok(daily <= 50 && daily > 0, `${daily} GitHub calls in the daily run`);
  assert.equal(github.of('delete').length, 0, 'the daily run does not expire');
  before = github.calls.length;
  await expire();
  const expiry = github.calls.length - before;
  assert.ok(expiry <= 50, `${expiry} GitHub calls in an expiry run`);
  assert.equal(github.of('delete').length, EXPIRY_DELETES_PER_RUN);
});

test('look-ups of two pages each: a run makes at most the retry\'s calls, and every message is filed exactly once in the end', async () => {
  const github = fakeGithub({ failing: ['issue'] });
  const { send, cron, clock } = setup({ github });
  const count = FEEDBACK_RETRIES_PER_RUN;
  for (let i = 0; i < count; i++) {
    clock.now = NOW + i * 1000;
    await send(feedbackMessage({ installId: `install-${String(i).padStart(4, '0')}` }));
  }
  github.heal('issue');
  // More than a page of other issues since the messages arrived, so each look-up reads two pages.
  for (let i = 0; i < 150; i++) github.seed({ createdAt: NOW + i, labels: ['other'], body: 'unrelated' });
  clock.now = NOW + 60_000;
  const retryCalls = () => github.of('list').length + github.of('issue').length;
  let previous = retryCalls();
  const afterSends = previous;
  let runs = 0;
  const filedCount = () => github.issues.filter((i) => i.labels.includes('feedback')).length;
  while (filedCount() < count && runs < 10) {
    await cron();
    runs++;
    assert.ok(retryCalls() - previous <= FEEDBACK_RETRY_FETCHES, `run ${runs}: ${retryCalls() - previous} retry calls`);
    previous = retryCalls();
  }
  assert.ok(runs >= 2, 'one run cannot file them all with two pages per look-up');
  assert.ok(github.of('list').length > 0 && previous > afterSends);
  const filed = github.issues.filter((i) => i.labels.includes('feedback'));
  assert.equal(filed.length, count);
  assert.equal(new Set(filed.map((i) => i.body.trimEnd().split('\n').at(-1))).size, count, 'each message once');
});

test('no run may make more than 50 GitHub calls: the budgets of the retry and of the expiry are each within it', () => {
  assert.ok(FEEDBACK_RETRY_FETCHES <= 50);
  assert.ok(EXPIRY_FETCH_BUDGET <= 50);
});

test('the expiry deletes as many a day as the relay accepts: 100 due issues go within one day of runs', async () => {
  const runsPerDay = EXPIRY_CRON.split(' ')[1].split(',').length;
  assert.ok(runsPerDay * EXPIRY_DELETES_PER_RUN >= MAX_FEEDBACK_PER_DAY, `${runsPerDay} runs of ${EXPIRY_DELETES_PER_RUN}`);
  const github = fakeGithub();
  for (let i = 0; i < MAX_FEEDBACK_PER_DAY; i++) seedFeedback(github, 2 * YEAR_MS + i * 1000);
  const { expire } = setup({ github, env: { FEEDBACK_EXPIRY: 'delete' } });
  for (let run = 0; run < runsPerDay; run++) await expire();
  assert.equal(github.issues.length, 0);
});

test('the trigger string of the expiry is the one in wrangler.toml, beside the daily one', () => {
  const toml = readFileSync(new URL('../wrangler.toml', import.meta.url), 'utf8');
  // The strings hold commas themselves: read the quoted items.
  const quoted = [...toml.match(/^crons\s*=\s*\[(.*)\]/m)[1].matchAll(/"([^"]+)"/g)].map((m) => m[1]);
  assert.ok(quoted.includes(EXPIRY_CRON), 'EXPIRY_CRON is not in wrangler.toml');
  assert.equal(quoted.length, 2, 'the Workers Free plan allows 5 triggers per account; this Worker uses 2');
});

test('a scheduled run with another trigger is the daily run and expires nothing', async () => {
  const github = fakeGithub();
  seedFeedback(github, 2 * YEAR_MS);
  const { relay, env } = setup({ github, env: { FEEDBACK_EXPIRY: 'delete' } });
  const ctx = fakeContext();
  await relay.scheduled({ scheduledTime: NOW, cron: '17 3 * * *' }, env, ctx);
  await ctx.settle();
  assert.equal(github.of('delete').length, 0);
});

test('a run deletes at most a fixed number, and the rest go on the next run', async () => {
  const github = fakeGithub();
  for (let i = 0; i < EXPIRY_DELETES_PER_RUN + 5; i++) seedFeedback(github, 2 * YEAR_MS + i * 1000);
  const { expire } = setup({ github, env: { FEEDBACK_EXPIRY: 'delete' } });
  await expire();
  assert.equal(github.of('delete').length, EXPIRY_DELETES_PER_RUN);
  assert.equal(github.issues.length, 5);
  await expire();
  assert.equal(github.issues.length, 0);
});

test('the expiry only talks to the private repo and needs a token', async () => {
  const github = fakeGithub();
  seedFeedback(github, 2 * YEAR_MS);
  const { expire } = setup({ github, env: { FEEDBACK_EXPIRY: 'delete' } });
  await expire();
  assert.ok(github.of('labelled').every((c) => c.path.startsWith('/repos/TypeGrain-SW/SmartAIKeyboard-debug/')));
  const bare = fakeGithub();
  seedFeedback(bare, 2 * YEAR_MS);
  const without = setup({ github: bare, env: { FEEDBACK_EXPIRY: 'delete', GITHUB_TOKEN: undefined, DUMP_TOKEN: undefined } });
  await without.expire();
  assert.equal(bare.calls.length, 0);
  assert.equal(bare.issues.length, 1);
});

test('the expiry never touches logs, crash dumps or dev builds (R2): they have their own terms', async () => {
  const github = fakeGithub();
  seedFeedback(github, 2 * YEAR_MS);
  // A bucket that throws on every call: the expiry must not use one, so it still deletes the issue.
  const everything = ['list', 'delete', 'put', 'get', 'head'];
  const { expire } = setup({ github, env: { FEEDBACK_EXPIRY: 'delete', LOGS: fakeR2({ failing: everything }), DEV: fakeR2({ failing: everything }) } });
  await expire();
  assert.equal(github.issues.length, 0);
});