// The D1 queries of feedback (#278). The table is in migrations/0001_feedback.sql. No client address.

/** Messages one install may send in any 24 hours. */
export const MAX_FEEDBACK_PER_INSTALL_PER_DAY = 5;
/** Messages from everyone together in any 24 hours: a flood of fresh install ids stops here. */
export const MAX_FEEDBACK_PER_DAY = 100;
/** A claim on filing a message lapses after this long (the Worker may have stopped mid-call). */
export const FEEDBACK_CLAIM_TIMEOUT_MS = 10 * 60 * 1000;
const DAY_MS = 24 * 3600 * 1000;

/**
 * Stores one message unless it is stored already or a limit is reached, in one statement, so two
 * requests at once cannot both take the last place. [id] is the app's messageId: a retry of a message
 * the relay already has (the phone never got the 202) is a duplicate, stored, filed and counted once.
 * [payload] is the validated message without its install id and message id.
 *
 * The row itself is the dedup record; no separate table of seen ids is needed. The row stays
 * FEEDBACK_DAYS (90) from arrival, and the app deletes a message it could not send 30 days after the
 * first Send (FeedbackOutbox.EXPIRY_DAYS), so every retry arrives while the row is still there.
 * @param {D1Database} db
 * @param {{id: string, installId: string, received: number, kind: string, payload: object}} entry
 * @returns {Promise<{saved: true, duplicate?: true} | {saved: false, limit: 'install' | 'global', retryAfterMs: number}>}
 */
export async function saveFeedback(db, { id, installId, received, kind, payload }) {
  const since = received - DAY_MS;
  const inserted = await db
    .prepare(
      `INSERT OR IGNORE INTO feedback (id, install_id, received, kind, payload)
       SELECT ?, ?, ?, ?, ?
       WHERE NOT EXISTS (SELECT 1 FROM feedback WHERE id = ?)
         AND (SELECT count(*) FROM feedback WHERE install_id = ? AND received > ?) < ?
         AND (SELECT count(*) FROM feedback WHERE received > ?) < ?`,
    )
    .bind(id, installId, received, kind, JSON.stringify(payload), id, installId, since, MAX_FEEDBACK_PER_INSTALL_PER_DAY, since, MAX_FEEDBACK_PER_DAY)
    .run();
  if (inserted.meta.changes === 1) return { saved: true };
  if (await feedbackStored(db, id)) return { saved: true, duplicate: true };
  const mine = await db
    .prepare('SELECT count(*) AS n, min(received) AS oldest FROM feedback WHERE install_id = ? AND received > ?')
    .bind(installId, since)
    .first();
  if (mine.n >= MAX_FEEDBACK_PER_INSTALL_PER_DAY) return { saved: false, limit: 'install', retryAfterMs: waitFor(mine.oldest, received) };
  const all = await db.prepare('SELECT min(received) AS oldest FROM feedback WHERE received > ?').bind(since).first();
  return { saved: false, limit: 'global', retryAfterMs: waitFor(all.oldest, received) };
}

/** Whether message [id] was stored before: its row is there. */
async function feedbackStored(db, id) {
  const row = await db.prepare('SELECT 1 AS stored FROM feedback WHERE id = ?').bind(id).first();
  return row !== null && row !== undefined;
}

/** How long until the oldest message of the last 24 hours drops out of the count, freeing a place. */
function waitFor(oldest, now) {
  return Math.max(1000, (oldest ?? now) + DAY_MS - now);
}

/**
 * Takes the right to file message [id] at [now]: false when it is filed already or another request
 * holds a claim younger than FEEDBACK_CLAIM_TIMEOUT_MS, so a message never becomes two issues.
 */
export async function claimFeedback(db, id, now) {
  const claimed = await db
    .prepare(
      `UPDATE feedback SET issue_claim = ?
       WHERE id = ? AND issue_number IS NULL AND payload IS NOT NULL AND (issue_claim IS NULL OR issue_claim < ?)`,
    )
    .bind(now, id, now - FEEDBACK_CLAIM_TIMEOUT_MS)
    .run();
  return claimed.meta.changes === 1;
}

/**
 * Keeps the filed issue's [number] and drops the message from D1: it is in the private repo now.
 * The row stays (kind, time, install id) for the limits until the daily cleanup.
 */
export async function setFeedbackIssue(db, id, number) {
  await db.prepare('UPDATE feedback SET issue_number = ?, issue_claim = NULL, payload = NULL WHERE id = ?').bind(number, id).run();
}

/**
 * Notes that message [id] is being sent to GitHub at [now]. From then on an issue may exist even when
 * no answer came back, so a later try looks for it before filing again. issue_tried keeps the first
 * send, issue_sent the latest (#734, migrations/0003_feedback_sent.sql): a message is sent again only
 * after a look-up found no issue, so an issue of it can only be the one of its latest send.
 */
export async function markFeedbackTried(db, id, now) {
  await db.prepare('UPDATE feedback SET issue_tried = coalesce(issue_tried, ?), issue_sent = ? WHERE id = ?').bind(now, now, id).run();
}

/**
 * Whether message [id] was sent to GitHub before ([markFeedbackTried]): null when it never was, else
 * `{ latest }`, the time of its latest send in ms. `latest` is null for a message sent only by a
 * Worker from before issue_sent, which kept the first send alone: when its issue was made is not known.
 * @returns {Promise<{latest: number | null} | null>}
 */
export async function feedbackSent(db, id) {
  const row = await db.prepare('SELECT issue_tried, issue_sent FROM feedback WHERE id = ?').bind(id).first();
  if (row === null || row === undefined || (row.issue_tried === null && row.issue_sent === null)) return null;
  return { latest: row.issue_sent ?? null };
}

/** Ends a claim whose issue could not be created; the cron trigger tries again. */
export async function releaseFeedbackClaim(db, id) {
  await db.prepare('UPDATE feedback SET issue_claim = NULL WHERE id = ? AND issue_number IS NULL').bind(id).run();
}

/**
 * Up to [limit] messages still waiting for their issue (GitHub failed or had no token), oldest first.
 * @returns {Promise<{id: string, received: number, feedback: import('./feedback.js').Feedback}[]>}
 */
export async function unfiledFeedback(db, limit) {
  const { results } = await db
    .prepare('SELECT id, received, payload FROM feedback WHERE issue_number IS NULL AND payload IS NOT NULL ORDER BY received LIMIT ?')
    .bind(limit)
    .all();
  return results.map((row) => ({ id: row.id, received: row.received, feedback: JSON.parse(row.payload) }));
}

/** Deletes the messages received before [before] (ms), filed or not; returns how many. */
export async function deleteFeedbackBefore(db, before) {
  const deleted = await db.prepare('DELETE FROM feedback WHERE received < ?').bind(before).run();
  return deleted.meta.changes;
}

