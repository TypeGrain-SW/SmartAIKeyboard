import { test } from 'node:test';
import assert from 'node:assert/strict';
import { issueTitle, issueBody, versionComment, dumpFile } from '../src/github.js';
import { deviceLine } from '../src/validate.js';
import { githubClient } from '../src/github-api.js';
import { fakeGithub } from './fakes.js';
import { NOW, javaReport, nativeReport } from './samples.js';

const SIG = 'ab'.repeat(32);

test('a Java issue title names the exception and the top app frame', () => {
  assert.equal(issueTitle(javaReport()), 'Crash: IllegalStateException in SettingsActivity.onCreate');
});

test('a Java title without frames names the exception only', () => {
  assert.equal(issueTitle(javaReport({ stack: 'java.lang.OutOfMemoryError' })), 'Crash: OutOfMemoryError');
});

test('a native issue title names the signal', () => {
  assert.equal(issueTitle(nativeReport()), 'Engine crash: signal 11 (SIGSEGV)');
  assert.equal(issueTitle(nativeReport({ signal: 42 })), 'Engine crash: signal 42');
});

test('titles keep only name characters from the report, so they cannot link or format', () => {
  const title = issueTitle(javaReport({ stack: 'java.lang.Bad#12<b>*x*Exception\n    at com.github.dm17ryk.smartaikeyboard.A.b[c](A.kt:1)' }));
  assert.doesNotMatch(title, /[#<>*[\]]/);
  assert.match(title, /^Crash: /);
});

test('titles are capped', () => {
  const stack = `java.lang.${'Long'.repeat(100)}Exception`;
  assert.ok(issueTitle(javaReport({ stack })).length <= 200);
});

test('the device line joins maker, model and Android version', () => {
  assert.equal(deviceLine(javaReport()), 'samsung SM-S938B, Android 16 (API 36)');
});

test('the issue body holds the device line, app version, signature and stack', () => {
  const body = issueBody(javaReport(), SIG, NOW);
  assert.match(body, /samsung SM-S938B, Android 16 \(API 36\)/);
  assert.match(body, /1\.4\.0 \(build 10400\)/);
  assert.match(body, new RegExp(SIG));
  assert.match(body, /SettingsActivity\.onCreate\(SettingsActivity\.kt:42\)/);
  assert.match(body, /crash relay/);
});

test('the issue body links no issue, so crash issues do not flood one timeline', () => {
  assert.doesNotMatch(issueBody(javaReport(), SIG, NOW), /#\d/);
});

test('the issue body never holds the dump or the install id', () => {
  const body = issueBody(javaReport({ dump: 'SECRET-DUMP-LINE' }), SIG, NOW);
  assert.doesNotMatch(body, /SECRET-DUMP-LINE/);
  assert.doesNotMatch(body, /a1b2c3d4e5f6a7b8/);
});

test('values outside the code block cannot ping anyone or break out of code', () => {
  const body = issueBody(javaReport({ maker: '@someone `x`', model: 'M' }), SIG, NOW);
  assert.doesNotMatch(body, /(^|[^`])@someone/);
  assert.doesNotMatch(body, /`x`/);
});

test('a stack with a code fence inside stays inside a longer fence', () => {
  const body = issueBody(javaReport({ stack: 'java.lang.Error\n    at a.B.c(```)' }), SIG, NOW);
  assert.match(body, /^````$/m);
});

test('a very long stack is cut to fit an issue body', () => {
  const stack = ['java.lang.Error', ...Array(590).fill(`    at com.example.${'x'.repeat(900)}.run(X.kt:1)`)].join('\n');
  const body = issueBody(javaReport({ stack }), SIG, NOW);
  assert.ok(body.length <= 65_000, `body is ${body.length} characters`);
  assert.match(body, /cut/);
});

test('the version comment names the new version and the phone', () => {
  const text = versionComment(['1.5.0 (build 10500)'], javaReport({ appVersion: '1.5.0 (build 10500)' }));
  assert.match(text, /a new app version: `1\.5\.0 \(build 10500\)`/);
  assert.match(text, /samsung SM-S938B/);
});

test('a version comment can name several versions (after a failed comment)', () => {
  const text = versionComment(['1.5', '1.6'], javaReport({ appVersion: '1.6' }));
  assert.match(text, /new app versions: `1\.5`, `1\.6`/);
});

test('the issue body lists the versions seen when there are others', () => {
  assert.match(issueBody(javaReport(), SIG, NOW, ['1.3', '1.4.0 (build 10400)']), /Seen in versions:\*\* `1\.3`, `1\.4\.0 \(build 10400\)`/);
  assert.doesNotMatch(issueBody(javaReport(), SIG, NOW), /Seen in versions/);
});

test('the issue body says the dump stays private with the relay, in no repository (#257)', () => {
  const body = issueBody(javaReport({ dump: 'State' }), SIG, NOW);
  assert.match(body, /kept privately by the relay/);
  assert.doesNotMatch(body, /crashes\/relay|debug repo/);
});

test('the dump file holds the report head, the stack and the dump', () => {
  const text = dumpFile(javaReport({ dump: 'State\nbattery: 80%' }), SIG, 'r-1', NOW);
  assert.match(text, /r-1/);
  assert.match(text, /IllegalStateException/);
  assert.match(text, /battery: 80%/);
});

test('the client creates an issue with the token, labels and API headers', async () => {
  const github = fakeGithub({ firstIssue: 12 });
  const client = githubClient({ fetch: github.fetch, token: 'test-token' });
  const number = await client.createIssue('owner/repo', { title: 'T', body: 'B', labels: ['type: bug'] });
  assert.equal(number, 12);
  const [call] = github.of('issue');
  assert.equal(call.path, '/repos/owner/repo/issues');
  assert.equal(call.headers.get('authorization'), 'Bearer test-token');
  assert.equal(call.headers.get('accept'), 'application/vnd.github+json');
  assert.ok(call.headers.get('user-agent'));
  assert.deepEqual(call.body, { title: 'T', body: 'B', labels: ['type: bug'] });
});

test('the client comments on an issue', async () => {
  const github = fakeGithub();
  await githubClient({ fetch: github.fetch, token: 't' }).addComment('owner/repo', 7, 'hello');
  const [call] = github.of('comment');
  assert.equal(call.path, '/repos/owner/repo/issues/7/comments');
  assert.deepEqual(call.body, { body: 'hello' });
});

test('the client throws on a failed call', async () => {
  const github = fakeGithub({ failing: ['issue'] });
  const client = githubClient({ fetch: github.fetch, token: 't' });
  await assert.rejects(client.createIssue('owner/repo', { title: 'T', body: 'B', labels: [] }), /500/);
});
