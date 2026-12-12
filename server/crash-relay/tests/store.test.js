import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  saveReport, claimIssue, setIssue, releaseIssueClaim, deleteReportsBefore, dropStoredDump, dumpsWaiting, dropDumpsBefore,
  takePendingVersions, restorePendingVersions,
  CLAIM_TIMEOUT_MS, MAX_VERSIONS, MAX_DUMPS_PER_SIGNATURE, MAX_NEW_ISSUES_PER_DAY,
} from '../src/store.js';
import { fakeD1 } from './fakes.js';
import { NOW, javaReport } from './samples.js';

const SIG = 'cd'.repeat(32);
const DAY_MS = 24 * 3600 * 1000;

const save = (db, { id = crypto.randomUUID(), received = NOW, report = javaReport(), signature = SIG } = {}) =>
  saveReport(db, { id, signature, received, report });

/** A signature name for [i], distinct from SIG. */
const sig = (i) => i.toString(16).padStart(64, '0');

/** Opens [n] issues at [now] for fresh signatures, through the claim as the relay does. */
async function openIssues(db, n, now = NOW) {
  for (let i = 1; i <= n; i++) {
    await save(db, { signature: sig(i), received: now });
    assert.equal(await claimIssue(db, sig(i), now), true, `claim ${i}`);
    await setIssue(db, sig(i), 1000 + i, now);
  }
}

test('the first report of a signature is new and has no issue', async () => {
  const db = fakeD1();
  assert.deepEqual(await save(db), {
    isNew: true, newVersion: false, issueNumber: null, count: 1, dumpKept: false, versions: ['1.4.0 (build 10400)'],
  });
  const [row] = db.query('SELECT * FROM signatures');
  assert.equal(row.count, 1);
  assert.equal(row.first_seen, NOW);
  assert.equal(row.last_seen, NOW);
  assert.deepEqual(JSON.parse(row.versions), ['1.4.0 (build 10400)']);
  assert.deepEqual(JSON.parse(row.pending_versions), []);
});

test('a repeat counts and moves last_seen, not first_seen', async () => {
  const db = fakeD1();
  await save(db);
  const saved = await save(db, { received: NOW + 1000 });
  assert.equal(saved.isNew, false);
  assert.equal(saved.count, 2);
  const [row] = db.query('SELECT * FROM signatures');
  assert.equal(row.count, 2);
  assert.equal(row.first_seen, NOW);
  assert.equal(row.last_seen, NOW + 1000);
});

test('a new app version is reported once, listed, and waits as a pending comment', async () => {
  const db = fakeD1();
  await save(db);
  const next = javaReport({ appVersion: '1.5.0 (build 10500)' });
  assert.equal((await save(db, { report: next })).newVersion, true);
  assert.equal((await save(db, { report: next })).newVersion, false);
  const [row] = db.query('SELECT versions, pending_versions FROM signatures');
  assert.deepEqual(JSON.parse(row.versions), ['1.4.0 (build 10400)', '1.5.0 (build 10500)']);
  assert.deepEqual(JSON.parse(row.pending_versions), ['1.5.0 (build 10500)']);
});

test('the versions list stops growing at its cap, and so do the pending comments', async () => {
  const db = fakeD1();
  for (let i = 0; i < MAX_VERSIONS + 3; i++) await save(db, { report: javaReport({ appVersion: `0.${i}` }) });
  const [row] = db.query('SELECT versions, pending_versions FROM signatures');
  assert.equal(JSON.parse(row.versions).length, MAX_VERSIONS);
  assert.equal(JSON.parse(row.pending_versions).length, MAX_VERSIONS - 1);
  assert.equal((await save(db, { report: javaReport({ appVersion: '9.9' }) })).newVersion, false);
});

test('pending versions are taken once, and come back when the comment failed', async () => {
  const db = fakeD1();
  await save(db);
  await save(db, { report: javaReport({ appVersion: '1.5' }) });
  await save(db, { report: javaReport({ appVersion: '1.6' }) });
  assert.deepEqual(await takePendingVersions(db, SIG), ['1.5', '1.6']);
  assert.deepEqual(await takePendingVersions(db, SIG), []);
  await restorePendingVersions(db, SIG, ['1.5', '1.6']);
  assert.deepEqual(await takePendingVersions(db, SIG), ['1.5', '1.6']);
});

test('restoring keeps versions that arrived meanwhile, without doubles', async () => {
  const db = fakeD1();
  await save(db);
  await save(db, { report: javaReport({ appVersion: '1.5' }) });
  const taken = await takePendingVersions(db, SIG);
  await save(db, { report: javaReport({ appVersion: '1.6' }) });
  await restorePendingVersions(db, SIG, taken);
  await restorePendingVersions(db, SIG, taken);
  assert.deepEqual(await takePendingVersions(db, SIG), ['1.6', '1.5']);
});

test('pending versions are taken by one of two concurrent requests only', async () => {
  const db = fakeD1();
  await save(db);
  await save(db, { report: javaReport({ appVersion: '1.5' }) });
  const [a, b] = await Promise.all([takePendingVersions(db, SIG), takePendingVersions(db, SIG)]);
  assert.deepEqual([...a, ...b], ['1.5']);
});

test('opening the issue clears the pending versions its body names', async () => {
  const db = fakeD1();
  await save(db);
  const saved = await save(db, { report: javaReport({ appVersion: '1.5' }) });
  assert.deepEqual(saved.versions, ['1.4.0 (build 10400)', '1.5']);
  await claimIssue(db, SIG, NOW);
  await setIssue(db, SIG, 7, NOW, saved.versions);
  assert.deepEqual(await takePendingVersions(db, SIG), []);
});

test('versions that arrive while the issue is being created stay pending', async () => {
  const db = fakeD1();
  await save(db);
  await save(db, { report: javaReport({ appVersion: '1.5' }) });
  const snapshot = (await save(db, { report: javaReport({ appVersion: '1.6' }) })).versions;
  await claimIssue(db, SIG, NOW);
  await save(db, { report: javaReport({ appVersion: '1.7' }) });
  await save(db, { report: javaReport({ appVersion: '1.8' }) });
  await setIssue(db, SIG, 7, NOW, snapshot);
  assert.deepEqual(await takePendingVersions(db, SIG), ['1.7', '1.8']);
});

test('each report is stored with its payload, without the client address', async () => {
  const db = fakeD1();
  await save(db, { id: 'r-1', report: javaReport({ dump: 'State' }) });
  const [row] = db.query('SELECT * FROM reports');
  assert.equal(row.id, 'r-1');
  assert.equal(row.signature, SIG);
  assert.equal(row.received, NOW);
  assert.equal(row.app_version, '1.4.0 (build 10400)');
  assert.equal(row.device, 'samsung SM-S938B, Android 16 (API 36)');
  const payload = JSON.parse(row.payload);
  assert.equal(payload.dump, 'State');
  assert.equal(payload.installId, 'a1b2c3d4e5f6a7b8');
  assert.deepEqual(Object.keys(row).sort(), ['app_version', 'device', 'id', 'payload', 'received', 'signature']);
});

test('dumps are kept only for the first reports of a signature', async () => {
  const db = fakeD1();
  for (let i = 1; i <= MAX_DUMPS_PER_SIGNATURE + 1; i++) await save(db, { id: `r-${i}`, report: javaReport({ dump: 'State' }) });
  const payload = (id) => JSON.parse(db.query('SELECT payload FROM reports WHERE id = ?', id)[0].payload);
  assert.equal(payload(`r-${MAX_DUMPS_PER_SIGNATURE}`).dump, 'State');
  assert.equal('dump' in payload(`r-${MAX_DUMPS_PER_SIGNATURE + 1}`), false);
  assert.equal((await save(db, { report: javaReport({ dump: 'State' }) })).dumpKept, false);
});

test('a dump can be dropped from a stored report once it is safe elsewhere', async () => {
  const db = fakeD1();
  await save(db, { id: 'r-1', report: javaReport({ dump: 'State' }) });
  await dropStoredDump(db, 'r-1');
  const payload = JSON.parse(db.query('SELECT payload FROM reports')[0].payload);
  assert.equal('dump' in payload, false);
  assert.equal(payload.kind, 'java');
});

test('dumps still waiting in D1 are listed oldest first since a time, and old ones dropped (#257)', async () => {
  const db = fakeD1();
  await save(db, { id: 'old', received: NOW - 40 * DAY_MS, report: javaReport({ dump: 'Old' }) });
  await save(db, { id: 'a', received: NOW - 2 * DAY_MS, report: javaReport({ dump: 'A' }) });
  await save(db, { id: 'none', received: NOW - DAY_MS });
  await save(db, { id: 'b', received: NOW, report: javaReport({ dump: 'B' }) });
  const since = NOW - 30 * DAY_MS;
  const waiting = await dumpsWaiting(db, since, 10);
  assert.deepEqual(waiting.map((w) => [w.id, w.signature, w.received, w.report.dump]), [['a', SIG, NOW - 2 * DAY_MS, 'A'], ['b', SIG, NOW, 'B']]);
  assert.deepEqual((await dumpsWaiting(db, since, 1)).map((w) => w.id), ['a']);
  assert.equal(await dropDumpsBefore(db, since), 1);
  const payload = (id) => JSON.parse(db.query('SELECT payload FROM reports WHERE id = ?', id)[0].payload);
  assert.equal('dump' in payload('old'), false);
  assert.equal(payload('old').kind, 'java');
  assert.equal(payload('a').dump, 'A');
  assert.equal(await dropDumpsBefore(db, since), 0);
});

test('a failed report insert changes no counts (one transaction)', async () => {
  const db = fakeD1();
  await save(db, { id: 'same' });
  await assert.rejects(save(db, { id: 'same', report: javaReport({ appVersion: '2.0' }) }));
  const [row] = db.query('SELECT count, versions, pending_versions FROM signatures');
  assert.equal(row.count, 1);
  assert.deepEqual(JSON.parse(row.versions), ['1.4.0 (build 10400)']);
  assert.deepEqual(JSON.parse(row.pending_versions), []);
});

test('the issue number and its opening time are kept', async () => {
  const db = fakeD1();
  await save(db);
  assert.equal(await claimIssue(db, SIG, NOW), true);
  await setIssue(db, SIG, 321, NOW + 5);
  assert.equal((await save(db)).issueNumber, 321);
  const [row] = db.query('SELECT issue_opened, issue_claim FROM signatures');
  assert.equal(row.issue_opened, NOW + 5);
  assert.equal(row.issue_claim, null);
});

test('only one claim on a missing issue at a time', async () => {
  const db = fakeD1();
  await save(db);
  assert.equal(await claimIssue(db, SIG, NOW), true);
  assert.equal(await claimIssue(db, SIG, NOW + 1), false);
});

test('a released claim can be taken again', async () => {
  const db = fakeD1();
  await save(db);
  await claimIssue(db, SIG, NOW);
  await releaseIssueClaim(db, SIG);
  assert.equal(await claimIssue(db, SIG, NOW + 1), true);
});

test('a stale claim (the Worker died mid-call) can be taken again', async () => {
  const db = fakeD1();
  await save(db);
  await claimIssue(db, SIG, NOW);
  assert.equal(await claimIssue(db, SIG, NOW + CLAIM_TIMEOUT_MS + 1), true);
});

test('no claim once the issue exists', async () => {
  const db = fakeD1();
  await save(db);
  await claimIssue(db, SIG, NOW);
  await setIssue(db, SIG, 5, NOW);
  assert.equal(await claimIssue(db, SIG, NOW + CLAIM_TIMEOUT_MS + 1), false);
});

test('no claim once the day\'s issues are used up; the next day there is room again', async () => {
  const db = fakeD1();
  await openIssues(db, MAX_NEW_ISSUES_PER_DAY);
  await save(db);
  assert.equal(await claimIssue(db, SIG, NOW + 1), false);
  assert.equal(await claimIssue(db, SIG, NOW + DAY_MS + 1), true);
});

test('issues count by when they were opened, not when their signature was first seen', async () => {
  const db = fakeD1();
  await save(db, { received: NOW - 3 * DAY_MS });
  await claimIssue(db, SIG, NOW);
  await setIssue(db, SIG, 1, NOW);
  await openIssues(db, MAX_NEW_ISSUES_PER_DAY - 1);
  const late = 'ee'.repeat(32);
  await save(db, { signature: late });
  assert.equal(await claimIssue(db, late, NOW + 1), false);
});

test('a claim in progress holds a slot of the day; releasing it frees the slot', async () => {
  const db = fakeD1();
  await openIssues(db, MAX_NEW_ISSUES_PER_DAY - 1);
  const [a, b] = ['aa'.repeat(32), 'bb'.repeat(32)];
  await save(db, { signature: a });
  await save(db, { signature: b });
  assert.equal(await claimIssue(db, a, NOW), true);
  assert.equal(await claimIssue(db, b, NOW), false);
  await releaseIssueClaim(db, a);
  assert.equal(await claimIssue(db, b, NOW), true);
});

test('a stale claim holds no slot', async () => {
  const db = fakeD1();
  await openIssues(db, MAX_NEW_ISSUES_PER_DAY - 1);
  const [a, b] = ['aa'.repeat(32), 'bb'.repeat(32)];
  await save(db, { signature: a });
  await save(db, { signature: b });
  await claimIssue(db, a, NOW);
  assert.equal(await claimIssue(db, b, NOW + CLAIM_TIMEOUT_MS + 1), true);
});

test('old reports are deleted, newer ones and the signatures stay', async () => {
  const db = fakeD1();
  await save(db, { id: 'old', received: NOW - 1 });
  await save(db, { id: 'new', received: NOW });
  assert.equal(await deleteReportsBefore(db, NOW), 1);
  assert.deepEqual(db.query('SELECT id FROM reports').map((r) => r.id), ['new']);
  assert.equal(db.query('SELECT count FROM signatures')[0].count, 2);
});
