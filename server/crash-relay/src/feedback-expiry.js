// Feedback messages are deleted one year after they arrived (#694), as the privacy policy says. The
// private repository's issues are the only copy left after the relay drops its own at 90 days, and GitHub
// keeps issues until someone deletes them, so the daily cron does it here: it reads the issues that carry
// the `feedback` label, oldest first, and deletes those a year old that the relay itself made (their last
// line is the hidden feedback-id marker). It reads GitHub, not D1, so it also holds for messages stored
// before this existed. It touches nothing else: not debug logs, crash dumps or dev builds (R2, their own
// terms), not an issue without the marker.
//
// FEEDBACK_EXPIRY in wrangler.toml: "delete" deletes; anything else (the default) is a dry run that only
// logs counts. Neither ever logs a message's text, title or id.

/** An issue is deleted when it is this old (365 days) or older. */
export const FEEDBACK_KEEP_DAYS = 365;
/** Pages of issues read per run, and issues per page: the oldest 500, which is enough for a day. */
export const EXPIRY_PAGES = 5;
export const EXPIRY_PER_PAGE = 100;
/** Deletions per run; with the pages above this stays under a Worker's 50 subrequests. */
export const EXPIRY_DELETES_PER_RUN = 30;
/** The label of the issue that tells the developer the job failed. */
export const ALERT_LABEL = 'relay-alert';
/** The label every feedback issue carries (feedbackLabels in feedback.js). */
const FEEDBACK_LABEL = 'feedback';
const DAY_MS = 24 * 3600 * 1000;
/** The relay's own last line of a feedback issue (feedbackMarker): the message id and nothing else. */
const MARKER = /<!-- feedback-id: [0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12} -->\s*$/i;

/**
 * Finds the feedback issues of [repo] at least FEEDBACK_KEEP_DAYS old at [now] (ms) and, with [apply],
 * deletes up to EXPIRY_DELETES_PER_RUN of them. Stops at the first refusal: a token without the right to
 * delete would fail every call.
 * @returns {Promise<{found: number, deleted: number, error?: Error}>} found: due in the oldest pages read
 */
export async function expireFeedbackIssues(github, repo, { now, apply }) {
  const cutoff = now - FEEDBACK_KEEP_DAYS * DAY_MS;
  const due = [];
  for (let page = 1; page <= EXPIRY_PAGES; page++) {
    const issues = await github.listLabelled(repo, { label: FEEDBACK_LABEL, page, perPage: EXPIRY_PER_PAGE });
    for (const issue of issues) {
      const created = Date.parse(issue.createdAt);
      if (!Number.isFinite(created)) continue; // no usable time: never guessed to be old
      if (created > cutoff) return remove(github, due, apply); // oldest first: the rest is newer
      if (!issue.isPull && MARKER.test(issue.body)) due.push(issue);
    }
    if (issues.length < EXPIRY_PER_PAGE) break;
  }
  return remove(github, due, apply);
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
