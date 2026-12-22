// Feedback messages are deleted one year after they arrived (#694), as the privacy policy says. The
// private repository's issues are the only copy left after the relay drops its own at 90 days, and GitHub
// keeps issues until someone deletes them, so a cron trigger of its own (EXPIRY_CRON) does it here: it reads the issues that carry
// the `feedback` label, oldest first, and deletes those a year old that the relay itself made (the hidden
// feedback-id marker stands as a line of its own in the body). It reads GitHub, not D1, so it also holds
// for messages stored before this existed. It touches nothing else: not debug logs, crash dumps or dev
// builds (R2, their own terms), not an issue without the marker.
//
// FEEDBACK_EXPIRY in wrangler.toml: "delete" deletes; anything else (the default) is a dry run that only
// logs counts. Neither ever logs a message's text, title or id.

/** An issue is deleted when it is this old (365 days) or older. */
export const FEEDBACK_KEEP_DAYS = 365;
/** Pages of issues read per run, and issues per page: the oldest 200. */
export const EXPIRY_PAGES = 2;
export const EXPIRY_PER_PAGE = 100;
/** Deletions per run: one GitHub call each, within the 50 of an invocation (EXPIRY_FETCH_BUDGET). */
export const EXPIRY_DELETES_PER_RUN = 40;
/** The alert: one look-up for an open one, one issue. */
const ALERT_CALLS = 2;
/**
 * The GitHub calls one run may make, at most: its pages, its deletes and the alert (44 of the 50
 * subrequests an invocation may make on the Workers Free plan). The expiry has triggers of its own, so
 * no other job shares these calls.
 */
export const EXPIRY_FETCH_BUDGET = EXPIRY_PAGES + EXPIRY_DELETES_PER_RUN + ALERT_CALLS;
/**
 * The expiry's own cron trigger (wrangler.toml, the same string): three runs a day, one trigger of the
 * account's 5 on the Workers Free plan (Cloudflare's limits page, "Number of Cron Triggers per account").
 * 3 x EXPIRY_DELETES_PER_RUN = 120 a day covers the 100 messages a day the relay accepts
 * (MAX_FEEDBACK_PER_DAY); a test keeps the three in step.
 */
export const EXPIRY_CRON = '47 4,10,16 * * *';
/** The label of the issue that tells the developer the job failed. */
export const ALERT_LABEL = 'relay-alert';
/** The label every feedback issue carries (feedbackLabels in feedback.js). */
const FEEDBACK_LABEL = 'feedback';
const DAY_MS = 24 * 3600 * 1000;
/**
 * The relay's hidden line (feedbackMarker): the message id and nothing else, as a whole line. Where it
 * stands does not matter, so a note the developer adds below it does not hide the issue. No text of a
 * message can make such a line: the title and text have every `<` escaped (and the text starts each line
 * with "> "), and the other fields sit inside inline code after a label (tests/feedback-relay.test.js
 * puts the marker into every field).
 */
const MARKER_LINE = /^<!-- feedback-id: [0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12} -->[ \t\r]*$/i;

/** True when [body] has the relay's marker as a line of its own. Lines are split at "\n" only. */
export function hasMarkerLine(body) {
  return body.split('\n').some((line) => MARKER_LINE.test(line));
}

/**
 * Finds the feedback issues of [repo] at least FEEDBACK_KEEP_DAYS old at [now] (ms) and, with [apply],
 * deletes up to EXPIRY_DELETES_PER_RUN of them. Stops at the first refusal: a token without the right to
 * delete would fail every call.
 * @returns {Promise<{found: number, deleted: number, notDeletable: number, windowFull: boolean, error?: Error}>}
 *   found: due in the oldest pages read; notDeletable: labelled and old enough but not the relay's own (or
 *   with no usable time); windowFull: the pages were full and ended before the first issue that is too
 *   new, so older ones may be unread. `error` is set when nothing in a full window can be deleted (the
 *   job is stuck), or when a delete failed.
 */
export async function expireFeedbackIssues(github, repo, { now, apply }) {
  if (!Number.isFinite(now)) throw new TypeError('now must be a finite number of milliseconds');
  const cutoff = now - FEEDBACK_KEEP_DAYS * DAY_MS;
  const due = [];
  let notDeletable = 0;
  let windowFull = false;
  read: for (let page = 1; page <= EXPIRY_PAGES; page++) {
    const issues = await github.listLabelled(repo, { label: FEEDBACK_LABEL, page, perPage: EXPIRY_PER_PAGE });
    for (const issue of issues) {
      const created = Date.parse(issue.createdAt);
      if (Number.isFinite(created) && created > cutoff) break read; // oldest first: the rest is newer
      if (Number.isFinite(created) && !issue.isPull && hasMarkerLine(issue.body)) due.push(issue);
      else notDeletable++;
    }
    if (issues.length < EXPIRY_PER_PAGE) break;
    windowFull = page === EXPIRY_PAGES;
  }
  const result = await remove(github, due, apply);
  const stuck = windowFull && due.length === 0;
  return {
    ...result, notDeletable, windowFull,
    ...(result.error === undefined && stuck
      ? { error: new Error(`the oldest ${EXPIRY_PAGES * EXPIRY_PER_PAGE} labelled issues hold none that can be deleted (${notDeletable} not deletable); later ones are not reached`) }
      : {}),
  };
}

async function remove(github, due, apply) {
  const result = { found: due.length, deleted: 0 };
  if (!apply) return result;
  for (const issue of due.slice(0, EXPIRY_DELETES_PER_RUN)) {
    try {
      await github.deleteIssue(issue.nodeId);
      result.deleted++;
    } catch (e) {
      return { ...result, error: e };
    }
  }
  return result;
}

/**
 * Tells the developer that the job failed: one open issue labelled relay-alert in the private repo, made
 * only when none is open (GitHub mails the repo's owner). It names the failing call and its status, never
 * a message, a token or an address.
 */
export async function raiseAlert(github, repo, what) {
  const open = await github.listLabelled(repo, { label: ALERT_LABEL, page: 1, perPage: 1, state: 'open' });
  if (open.length > 0) return false;
  await github.createIssue(repo, {
    title: 'The daily cleanup of old feedback failed',
    body: `The relay could not delete feedback issues older than ${FEEDBACK_KEEP_DAYS} days: ${what}\n\n` +
      'Check the token (Issues read and write, and the right to delete issues in this repository) and `FEEDBACK_EXPIRY` ' +
      '(server/crash-relay/README.md). Close this issue when it is fixed; a new one is made if it fails again.',
    labels: [ALERT_LABEL],
  });
  return true;
}
