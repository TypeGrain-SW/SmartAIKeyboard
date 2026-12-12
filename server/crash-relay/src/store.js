// The relay's D1 queries (#248). Tables are in schema.sql. Nothing here holds a client address.

import { deviceLine } from './validate.js';

/** A claim on creating a missing issue lapses after this long (the Worker may have stopped mid-call). */
export const CLAIM_TIMEOUT_MS = 10 * 60 * 1000;
/** App versions listed per signature; later versions are neither listed nor commented on. */
export const MAX_VERSIONS = 20;
/** Reports of one signature that keep their dump; later dumps add little and fill D1 and R2. */
export const MAX_DUMPS_PER_SIGNATURE = 10;
/**
 * New public issues in any 24 hours at most, so crafted reports cannot flood the repo. Over the
 * cap the report is stored, and a later report of its signature opens the issue.
 */
export const MAX_NEW_ISSUES_PER_DAY = 20;
const DAY_MS = 24 * 3600 * 1000;

/**
 * Stores one report and counts it under its signature, in one transaction.
 * - isNew: the first report of this signature.
 * - newVersion: a known signature seen in an app version it was not seen in before; true for one
 *   report only, even when several arrive together.
 * - issueNumber: the signature's GitHub issue, or null while there is none.
 * - count: the signature's reports so far.
 * - dumpKept: the report has a dump and it was kept (one of the first MAX_DUMPS_PER_SIGNATURE).
 * - versions: the app versions the signature was seen in, oldest first.
 * A version added to a known signature also waits in pending_versions until its comment is posted
 * (takePendingVersions).
 * @param {D1Database} db
 * @param {{id: string, signature: string, received: number, report: import('./validate.js').CrashReport}} entry
 * @returns {Promise<{isNew: boolean, newVersion: boolean, issueNumber: number | null, count: number, dumpKept: boolean, versions: string[]}>}
 */
export async function saveReport(db, { id, signature, received, report }) {
  const [, versionAdded, , dumpDropped] = await db.batch([
    db
      .prepare(
        `INSERT INTO signatures (signature, first_seen, last_seen, count, versions)
         VALUES (?, ?, ?, 1, json_array(?))
         ON CONFLICT (signature) DO UPDATE SET last_seen = max(last_seen, excluded.last_seen), count = count + 1`,
      )
      .bind(signature, received, received, report.appVersion),
    // Adds the version only when it is not listed yet (and the list is not full), and keeps its
    // comment pending until one is posted.
    db
      .prepare(
        `UPDATE signatures SET versions = json_insert(versions, '$[#]', ?),
           pending_versions = json_insert(pending_versions, '$[#]', ?)
         WHERE signature = ? AND json_array_length(versions) < ?
           AND NOT EXISTS (SELECT 1 FROM json_each(signatures.versions) WHERE json_each.value = ?)`,
      )
      .bind(report.appVersion, report.appVersion, signature, MAX_VERSIONS, report.appVersion),
    db
      .prepare('INSERT INTO reports (id, signature, received, app_version, device, payload) VALUES (?, ?, ?, ?, ?, ?)')
      .bind(id, signature, received, report.appVersion, deviceLine(report), JSON.stringify(report)),
    db
      .prepare(
        `UPDATE reports SET payload = json_remove(payload, '$.dump')
         WHERE id = ? AND json_type(payload, '$.dump') IS NOT NULL
           AND (SELECT count FROM signatures WHERE signature = ?) > ?`,
      )
      .bind(id, signature, MAX_DUMPS_PER_SIGNATURE),
  ]);
  const row = await db.prepare('SELECT count, issue_number, versions FROM signatures WHERE signature = ?').bind(signature).first();
  return {
    isNew: row.count === 1,
    newVersion: versionAdded.meta.changes === 1,
    issueNumber: row.issue_number ?? null,
    count: row.count,
    dumpKept: report.dump !== undefined && dumpDropped.meta.changes === 0,
    versions: JSON.parse(row.versions),
  };
}

/**
 * Takes the versions of [signature] whose comment is still to be posted, and empties the list.
 * Only one of several requests at once gets them (the list is swapped only if it did not change).
 * Give them back with restorePendingVersions when the comment fails.
 * @returns {Promise<string[]>}
 */
export async function takePendingVersions(db, signature) {
  const pending = await db.prepare('SELECT pending_versions FROM signatures WHERE signature = ?').bind(signature).first('pending_versions');
  if (pending === null || pending === '[]') return [];
  const taken = await db
    .prepare(`UPDATE signatures SET pending_versions = '[]' WHERE signature = ? AND pending_versions = ?`)
    .bind(signature, pending)
    .run();
  return taken.meta.changes === 1 ? JSON.parse(pending) : [];
}

/** Puts [versions] back as pending (after a failed comment), keeping any added meanwhile, once each. */
export async function restorePendingVersions(db, signature, versions) {
  if (versions.length === 0) return;
  await db.batch(
    versions.map((version) =>
      db
        .prepare(
          `UPDATE signatures SET pending_versions = json_insert(pending_versions, '$[#]', ?)
           WHERE signature = ? AND NOT EXISTS (SELECT 1 FROM json_each(signatures.pending_versions) WHERE json_each.value = ?)`,
        )
        .bind(version, signature, version),
    ),
  );
}

/** Drops the dump from report [id] in D1, once it is safe in R2 (#257). */
export async function dropStoredDump(db, id) {
  await db.prepare(`UPDATE reports SET payload = json_remove(payload, '$.dump') WHERE id = ?`).bind(id).run();
}

/**
 * Up to [limit] reports received at or after [since] (ms) whose dump is still in D1 (its write to R2
 * failed), oldest first: {id, signature, received, report}. A dump over MAX_DUMPS_PER_SIGNATURE is
 * dropped as it arrives, so every dump still here is one to store.
 */
export async function dumpsWaiting(db, since, limit) {
  const { results } = await db
    .prepare(
      `SELECT id, signature, received, payload FROM reports
       WHERE received >= ? AND json_type(payload, '$.dump') IS NOT NULL ORDER BY received, id LIMIT ?`,
    )
    .bind(since, limit)
    .all();
  return results.map((row) => ({ id: row.id, signature: row.signature, received: row.received, report: JSON.parse(row.payload) }));
}

/** Drops the dumps still in D1 of reports received before [before] (ms); returns how many. The reports stay. */
export async function dropDumpsBefore(db, before) {
  const dropped = await db
    .prepare(`UPDATE reports SET payload = json_remove(payload, '$.dump') WHERE received < ? AND json_type(payload, '$.dump') IS NOT NULL`)
    .bind(before)
    .run();
  return dropped.meta.changes;
}

/**
 * Takes the right to create the missing issue of [signature] at [now], and with it one of the
 * day's MAX_NEW_ISSUES_PER_DAY slots. False when the issue exists, another request holds a claim
 * younger than CLAIM_TIMEOUT_MS (one issue per signature), or the slots of the last 24 hours are
 * used up: issues opened in them plus live claims. One statement checks and claims, so two
 * requests for different signatures cannot both take the last slot.
 */
export async function claimIssue(db, signature, now) {
  const stale = now - CLAIM_TIMEOUT_MS;
  const claimed = await db
    .prepare(
      `UPDATE signatures SET issue_claim = ?
       WHERE signature = ? AND issue_number IS NULL AND (issue_claim IS NULL OR issue_claim < ?)
         AND (SELECT count(*) FROM signatures WHERE issue_opened >= ?)
           + (SELECT count(*) FROM signatures WHERE issue_claim >= ? AND issue_number IS NULL) < ?`,
    )
    .bind(now, signature, stale, now - DAY_MS, stale, MAX_NEW_ISSUES_PER_DAY)
    .run();
  return claimed.meta.changes === 1;
}

/**
 * Keeps the created issue's [number] and when it was opened ([now], for the daily cap), and ends
 * the claim. Of the versions waiting for a comment, only those the issue's body names
 * ([namedVersions], the snapshot it was built from) are cleared; versions that arrived while it
 * was being created stay pending, so a later report comments on them. One statement, so a version
 * added at the same moment is not lost.
 */
export async function setIssue(db, signature, number, now, namedVersions = []) {
  await db
    .prepare(
      `UPDATE signatures SET issue_number = ?, issue_opened = ?, issue_claim = NULL,
         pending_versions = (
           SELECT json_group_array(value) FROM (
             SELECT value FROM json_each(signatures.pending_versions)
             WHERE value NOT IN (SELECT value FROM json_each(?))
             ORDER BY key
           )
         )
       WHERE signature = ?`,
    )
    .bind(number, now, JSON.stringify(namedVersions), signature)
    .run();
}

/** Ends a claim whose issue could not be created, freeing its slot; the next report tries again. */
export async function releaseIssueClaim(db, signature) {
  await db.prepare('UPDATE signatures SET issue_claim = NULL WHERE signature = ? AND issue_number IS NULL').bind(signature).run();
}

/** Deletes the reports received before [before] (ms); returns how many. Signatures stay. */
export async function deleteReportsBefore(db, before) {
  const deleted = await db.prepare('DELETE FROM reports WHERE received < ?').bind(before).run();
  return deleted.meta.changes;
}
