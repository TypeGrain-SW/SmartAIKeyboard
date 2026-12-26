// The crash relay's request flow (#248), with feedback (#278), debug logs (#336, logs-relay.js), dev
// builds (#338, dev-relay.js) and crash dumps in R2 (#257, dumps-relay.js): check, rate-limit, store,
// answer 202, then GitHub and the dump's R2 write in waitUntil. The report is stored before any of
// them, so a failure loses nothing; a missing issue is created again on the signature's next report,
// and a dump that did not reach R2 is stored by the daily cron.
// Feedback from the app's form (#278) takes the same path to a private issue: check, limits and
// store in one D1 statement, answer 202, then the issue in waitUntil; the cron trigger retries
// messages GitHub did not take.

import { allowed, codedError, error, json, readJsonBody } from './http.js';
import { LIMITS, validateReport } from './validate.js';
import { signatureOf } from './signature.js';
import {
  MAX_NEW_ISSUES_PER_DAY, claimIssue, deleteReportsBefore, dropStoredDump, releaseIssueClaim, restorePendingVersions, saveReport,
  setIssue, takePendingVersions,
} from './store.js';
import { ISSUE_LABELS, issueBody, issueTitle, versionComment } from './github.js';
import { githubClient, limitedFetch } from './github-api.js';
import { EXPIRY_CRON, EXPIRY_FETCH_BUDGET, expireFeedbackIssues, raiseAlert } from './feedback-expiry.js';
import { FEEDBACK_LIMITS, feedbackBody, feedbackLabels, feedbackMarker, feedbackTitle, validateFeedback } from './feedback.js';
import {
  FEEDBACK_CLAIM_TIMEOUT_MS, MAX_FEEDBACK_PER_DAY, MAX_FEEDBACK_PER_INSTALL_PER_DAY, claimFeedback, deleteFeedbackBefore, feedbackSent,
  markFeedbackTried, releaseFeedbackClaim, saveFeedback, setFeedbackIssue, unfiledFeedback,
} from './feedback-store.js';
import { LOG_ROW_DAYS, LOGS_PATH, handleLogs, isLogsPath, logsCron } from './logs-relay.js';
import { LOG_DAYS, LOG_LIMITS } from './logs.js';
import { DEV_KEEP, DEV_PATH, devCron, handleDev, isDevPath } from './dev-relay.js';
import { DUMP_DAYS, DUMP_RETRIES_PER_RUN, DUMPS_PATH, dumpsCron, handleDumps, isDumpsPath, storeDump } from './dumps-relay.js';

export { DEV_KEEP, DEV_PATH, DUMP_DAYS, DUMP_RETRIES_PER_RUN, DUMPS_PATH, LOG_DAYS, LOG_LIMITS, LOG_ROW_DAYS, LOGS_PATH };
export const CRASH_PATH = '/v1/crash';
export const FEEDBACK_PATH = '/v1/feedback';
/** Reports are kept this many days; signatures stay. */
export const REPORT_DAYS = 90;
/**
 * Feedback rows are kept as long as reports, counted from arrival; the message itself goes as soon as
 * it is filed. The row's id is the app's messageId, so the row is also what makes a retry known: no
 * separate table of seen ids is needed, because the app deletes a message it could not send 30 days
 * after the first Send (FeedbackOutbox.EXPIRY_DAYS), well before the row goes.
 */
export const FEEDBACK_DAYS = REPORT_DAYS;
/** Messages still waiting for their issue that one cron run files, oldest first. */
export const FEEDBACK_RETRIES_PER_RUN = 20;
/** Tries at storing a filed issue's number before the claim is left to lapse. */
export const FEEDBACK_RECORD_ATTEMPTS = 3;
/** Looking for an issue filed before: pages of issues read, and issues per page (GitHub's maximum). */
export const FEEDBACK_LOOKUP_PAGES = 10;
export const FEEDBACK_LOOKUP_PER_PAGE = 100;
/** How far the clocks of the Worker and GitHub may differ, for the times of a look-up. */
const FEEDBACK_CLOCK_SKEW_MS = 60_000;
/** GitHub calls the daily cron's retry of waiting messages may make in one run: most of the 50 of an invocation (see feedbackCron). */
export const FEEDBACK_RETRY_FETCHES = 45;
export { MAX_NEW_ISSUES_PER_DAY, MAX_FEEDBACK_PER_DAY, MAX_FEEDBACK_PER_INSTALL_PER_DAY };
const DAY_MS = 24 * 3600 * 1000;
/** Rate-limit key for reports without an install id. */
const ANON_KEY = 'anon';
const GLOBAL_KEY = 'global';
/** Seconds a refused phone should wait before it tries again. */
const RETRY_AFTER = { 'retry-after': '60' };
const DEFAULT_ISSUE_REPO = 'TypeGrain-SW/SmartAIKeyboard';
/** The private repo of feedback issues (#278). Crash dumps no longer go to any repo (#257). */
const DEFAULT_FEEDBACK_REPO = 'TypeGrain-SW/SmartAIKeyboard-debug';

/**
 * The Worker's handlers. The parts that reach outside (GitHub's fetch, the clock, report ids, the
 * log) are passed in, so tests run them on fakes.
 * @param {{fetch: typeof fetch, now?: () => number, newId?: () => string, log?: Pick<Console, 'warn' | 'info'>}} deps
 */
export function createRelay({ fetch, now = Date.now, newId = () => crypto.randomUUID(), log = console }) {
  const deps = { fetch, now, newId, log };
  return {
    fetch: (request, env, ctx) => handle(request, env, ctx, deps),
    /**
     * The cron trigger: deletes reports older than REPORT_DAYS and feedback older than FEEDBACK_DAYS,
     * files the messages GitHub did not take yet, keeps the newest DEV_KEEP dev builds (#338), and
     * stores waiting dumps and deletes those older than DUMP_DAYS (#257).
     */
    async scheduled(controller, env, ctx) {
      // The expiry of old feedback issues has triggers of its own (#694): each is an invocation with its own
      // 50 GitHub calls, so it can keep up with the 100 messages a day the relay accepts.
      if (controller?.cron === EXPIRY_CRON) {
        ctx.waitUntil(expireFeedback(env, { ...deps, fetch: limitedFetch(deps.fetch, EXPIRY_FETCH_BUDGET) }));
        return;
      }
      ctx.waitUntil(
        deleteReportsBefore(env.DB, now() - REPORT_DAYS * DAY_MS).then((count) => log.info(`crash-relay: deleted ${count} old reports`)),
      );
      ctx.waitUntil(feedbackCron(env, deps));
      ctx.waitUntil(logsCron(env, deps));
      ctx.waitUntil(devCron(env, deps));
      ctx.waitUntil(dumpsCron(env, deps));
    },
  };
}

/** Any unexpected failure answers 500; its message goes to the log only. */
async function handle(request, env, ctx, deps) {
  const path = new URL(request.url).pathname;
  try {
    if (path === CRASH_PATH) return await handleCrash(request, env, ctx, deps);
    if (path === FEEDBACK_PATH) return await handleFeedback(request, env, ctx, deps);
    if (isLogsPath(path)) return await handleLogs(request, env, deps);
    if (isDevPath(path)) return await handleDev(request, env);
    if (isDumpsPath(path)) return await handleDumps(request, env);
    return error(404, 'not found');
  } catch (e) {
    deps.log.warn(`crash-relay: request failed: ${e?.message ?? e}`);
    return path === FEEDBACK_PATH || isLogsPath(path) || isDevPath(path) || isDumpsPath(path)
      ? codedError(500, 'internal', 'internal error, try later', RETRY_AFTER)
      : error(500, 'internal error, try later', RETRY_AFTER);
  }
}

/**
 * Checks before limits: only well-formed reports use up the rate limits, so junk requests cannot
 * block real reports.
 */
async function handleCrash(request, env, ctx, deps) {
  const read = await readJsonBody(request, LIMITS.maxBodyBytes);
  if (read.fail) return error(read.fail.status, read.fail.reason, read.fail.headers);
  const checked = validateReport(read.input, deps.now());
  if (!checked.ok) return error(400, checked.reason);
  const report = checked.report;
  if (!(await allowed(env.INSTALL_LIMITER, report.installId ?? ANON_KEY))) return error(429, 'too many reports from this install, try later', RETRY_AFTER);
  if (!(await allowed(env.GLOBAL_LIMITER, GLOBAL_KEY))) return error(429, 'too many reports, try later', RETRY_AFTER);

  const signature = await signatureOf(report);
  const job = { report, signature, id: deps.newId(), received: deps.now() };
  try {
    job.saved = await saveReport(env.DB, job);
  } catch (e) {
    deps.log.warn(`crash-relay: storing a report failed: ${e.message}`);
    return error(503, 'storage unavailable, try later', RETRY_AFTER);
  }
  ctx.waitUntil(followUp(env, deps, job));
  return json(202, { signature, issue: job.saved.issueNumber });
}

/**
 * The work after the answer, each part on its own: the issue (or its comment) on GitHub, with the
 * secret GITHUB_TOKEN (without it the report stays in D1 only), and the dump in R2 (#257), which needs
 * no token.
 */
async function followUp(env, deps, job) {
  const results = await Promise.allSettled([issueWork(env, deps, job), dumpWork(env, deps, job)]);
  for (const result of results) {
    if (result.status === 'rejected') deps.log.warn(`crash-relay: ${job.signature.slice(0, 12)}: ${result.reason?.message ?? result.reason}`);
  }
}

/**
 * Creates the signature's issue when it has none (one request only, at most MAX_NEW_ISSUES_PER_DAY
 * in 24 hours), or comments on new versions.
 */
async function issueWork(env, deps, job) {
  if (!env.GITHUB_TOKEN) throw new Error('GITHUB_TOKEN is not set; the report is kept in D1 only');
  const github = githubClient({ fetch: deps.fetch, token: env.GITHUB_TOKEN });
  const { report, signature, saved } = job;
  const repo = env.ISSUE_REPO || DEFAULT_ISSUE_REPO;
  if (saved.issueNumber !== null) {
    await commentNewVersions(env, github, repo, job);
    return;
  }
  if (!(await claimIssue(env.DB, signature, deps.now()))) {
    deps.log.info(`crash-relay: ${signature.slice(0, 12)}: no issue now (another request is creating it, or the day's ${MAX_NEW_ISSUES_PER_DAY} are used); a later report retries`);
    return;
  }
  let number;
  try {
    const body = issueBody(report, signature, job.received, saved.versions);
    number = await github.createIssue(repo, { title: issueTitle(report), body, labels: [...ISSUE_LABELS] });
  } catch (e) {
    await releaseIssueClaim(env.DB, signature).catch(() => {});
    throw e;
  }
  // The issue exists now: if this fails, the claim lapses after CLAIM_TIMEOUT_MS instead of at once.
  await setIssue(env.DB, signature, number, deps.now(), saved.versions);
}

/**
 * Posts one comment naming the versions still waiting for one, if this request gets them. When
 * GitHub refuses it, they wait again, so a later report of the signature retries.
 */
async function commentNewVersions(env, github, repo, job) {
  const versions = await takePendingVersions(env.DB, job.signature);
  if (versions.length === 0) return;
  try {
    await github.addComment(repo, job.saved.issueNumber, versionComment(versions, job.report));
  } catch (e) {
    await restorePendingVersions(env.DB, job.signature, versions).catch(() => {});
    throw e;
  }
}

/**
 * Puts the dump in R2 (#257, dumps-relay.js), if the phone sent one and it was kept (the first dumps
 * of a signature), then drops it from D1. Never in a git repository. A failed write leaves it in D1,
 * where the daily cron stores it later, or drops it DUMP_DAYS after it arrived.
 */
async function dumpWork(env, deps, job) {
  if (!job.saved.dumpKept) return;
  if (!env.LOGS) throw new Error('no LOGS bucket; the dump waits in D1 for the daily cron');
  await storeDump(env.LOGS, job);
  await dropStoredDump(env.DB, job.id);
}

// --- Feedback (#278) ---

/**
 * POST /v1/feedback: one message from the app's form. Every error carries a stable code for the
 * app (http.js codedError). Only a valid message counts against the limits; the limits and the
 * store are one D1 statement. The answer comes once the message is stored; its issue follows.
 */
async function handleFeedback(request, env, ctx, deps) {
  const read = await readJsonBody(request, FEEDBACK_LIMITS.maxBodyBytes);
  if (read.fail) return codedError(read.fail.status, read.fail.code, read.fail.reason, read.fail.headers);
  const checked = validateFeedback(read.input);
  if (!checked.ok) return codedError(400, 'invalid', checked.reason);
  // The app's messageId is the row's id: a retry of a message the relay already has is the same row.
  const { installId, messageId, ...feedback } = checked.feedback;
  const job = { id: messageId, received: deps.now(), feedback };
  let saved;
  try {
    saved = await saveFeedback(env.DB, { id: job.id, installId, received: job.received, kind: feedback.kind, payload: feedback });
  } catch (e) {
    deps.log.warn(`crash-relay: storing feedback failed: ${e.message}`);
    return codedError(503, 'unavailable', 'storage unavailable, try later', RETRY_AFTER);
  }
  if (!saved.saved) {
    const retryAfter = { 'retry-after': String(Math.ceil(saved.retryAfterMs / 1000)) };
    return saved.limit === 'install'
      ? codedError(429, 'install_limit', `at most ${MAX_FEEDBACK_PER_INSTALL_PER_DAY} messages a day from one install`, retryAfter)
      : codedError(429, 'daily_cap', `the inbox takes at most ${MAX_FEEDBACK_PER_DAY} messages a day`, retryAfter);
  }
  // A retry (the phone never got the first 202): the same answer, nothing stored, filed or counted
  // again. If its issue is not filed yet, the first request or the cron trigger files it.
  if (saved.duplicate) return json(202, { id: job.id });
  ctx.waitUntil(fileFeedback(env, deps, job).catch((e) => deps.log.warn(`crash-relay: feedback ${job.id}: ${e?.message ?? e}`)));
  return json(202, { id: job.id });
}

/**
 * The private repo of feedback: FEEDBACK_REPO, else DUMP_REPO (its older name, from when dumps went to
 * that repo too), else the debug repo. Never the public ISSUE_REPO: a configuration that names it is
 * refused, so a message is never made public by itself.
 */
function feedbackRepo(env) {
  const repo = env.FEEDBACK_REPO || env.DUMP_REPO || DEFAULT_FEEDBACK_REPO;
  const publicRepo = env.ISSUE_REPO || DEFAULT_ISSUE_REPO;
  if (repo.toLowerCase() === publicRepo.toLowerCase()) throw new Error('the feedback repo is the public issue repo; feedback is not filed');
  return repo;
}

/**
 * Files message [job] as an issue in the private repo, once (a claim stops a second request), and
 * then drops it from D1. Uses FEEDBACK_TOKEN, else DUMP_TOKEN (kept as a fallback for relays set up
 * before #257, when the dump token also filed feedback), else GITHUB_TOKEN: the token needs
 * Issues read and write on the private repo. Without one, or when GitHub fails, the message waits in
 * D1 for the cron trigger.
 */
async function fileFeedback(env, deps, job) {
  const token = env.FEEDBACK_TOKEN || env.DUMP_TOKEN || env.GITHUB_TOKEN;
  if (!token) throw new Error('no FEEDBACK_TOKEN, DUMP_TOKEN or GITHUB_TOKEN; the message waits in D1');
  const repo = feedbackRepo(env);
  if (!(await claimFeedback(env.DB, job.id, deps.now()))) return;
  let number;
  try {
    const github = githubClient({ fetch: deps.fetch, token });
    // Sent to GitHub before (its answer lost, or the number not stored): the issue may exist; find it.
    const sent = await feedbackSent(env.DB, job.id);
    if (sent !== null) number = await filedFeedbackIssue(github, repo, job, sent.latest);
    if (number === null || number === undefined) {
      await markFeedbackTried(env.DB, job.id, deps.now());
      number = await github.createIssue(repo, {
        title: feedbackTitle(job.feedback), body: feedbackBody(job.feedback, job.received, job.id), labels: feedbackLabels(job.feedback),
      });
    }
  } catch (e) {
    await releaseFeedbackClaim(env.DB, job.id).catch(() => {});
    throw e;
  }
  // The issue exists now. Storing its number is tried again on its own; if that still fails, the
  // claim lapses and the cron trigger finds this issue by its marker instead of filing another.
  await recordFeedbackIssue(env.DB, job.id, number);
}

/** Stores issue [number] of message [id], tried up to FEEDBACK_RECORD_ATTEMPTS times. */
async function recordFeedbackIssue(db, id, number) {
  for (let attempt = 1; ; attempt++) {
    try {
      await setFeedbackIssue(db, id, number);
      return;
    } catch (e) {
      if (attempt >= FEEDBACK_RECORD_ATTEMPTS) throw new Error(`issue #${number} filed but not stored: ${e?.message ?? e}`);
    }
  }
}

/**
 * A look-up that read FEEDBACK_LOOKUP_PAGES pages without reaching the end of the time its issue may have
 * been made in (#734). It belongs to its message only: the retry goes on with the next one.
 */
class FeedbackLookupTooLong extends Error {}

/**
 * The issue already filed for message [job], last sent to GitHub at [latest] (ms), found by its hidden
 * marker (feedbackMarker) among the private repo's issues updated since the message arrived; null when
 * there is none. Throws when GitHub cannot be asked, or when there are too many issues to look through:
 * filing blind could make a second issue, so the message rather waits.
 *
 * The issues are read oldest first by creation, and the look-up ends at the first one made after the
 * send could still have made one (#734): the send goes out at once after [latest], and one still under
 * way when the claim lapses (FEEDBACK_CLAIM_TIMEOUT_MS) is the race the claim already allows. So issues
 * made later, however many, cost no page; only older issues updated since the message arrived do.
 * [latest] is null for a message sent only by a Worker that kept its first send alone: its issue may be
 * of any later send, so all the issues since it arrived are read, as that Worker did.
 */
async function filedFeedbackIssue(github, repo, job, latest) {
  const marker = feedbackMarker(job.id);
  // A minute either way: the clocks of the Worker and GitHub may differ a little.
  const since = new Date(job.received - FEEDBACK_CLOCK_SKEW_MS).toISOString();
  const madeBy = latest === null ? Infinity : latest + FEEDBACK_CLAIM_TIMEOUT_MS + FEEDBACK_CLOCK_SKEW_MS;
  for (let page = 1; page <= FEEDBACK_LOOKUP_PAGES; page++) {
    const issues = await github.listIssues(repo, { since, page, perPage: FEEDBACK_LOOKUP_PER_PAGE });
    for (const issue of issues) {
      // Only the body's real last line counts: a contact or phone field may quote another message's marker.
      if (issue.body.trimEnd().endsWith(marker)) return issue.number;
      // A time that cannot be read is never taken for a later one: the look-up goes on.
      if (Date.parse(issue.createdAt) > madeBy) return null;
    }
    if (issues.length < FEEDBACK_LOOKUP_PER_PAGE) return null;
  }
  throw new FeedbackLookupTooLong(
    `more than ${FEEDBACK_LOOKUP_PAGES * FEEDBACK_LOOKUP_PER_PAGE} issues to look through; not filed again blind`,
  );
}

/** The daily cron trigger's feedback work: the retry first, then the cleanup of D1's rows, each on its own. */
async function feedbackCron(env, deps) {
  // A cron invocation may make 50 GitHub calls on the Workers Free plan (Cloudflare's limits page,
  // "Subrequests"; calls to D1 and R2 are counted apart). The retry is the only user of them here (the
  // expiry runs on its own triggers, see scheduled): 45 files the 20 messages of a run when each needs
  // one look-up page and one issue; a run with more look-up pages files fewer and the rest wait.
  const retryDeps = { ...deps, fetch: limitedFetch(deps.fetch, FEEDBACK_RETRY_FETCHES) };
  await retryFeedback(env, retryDeps).catch((e) => deps.log.warn(`crash-relay: feedback retry failed: ${e?.message ?? e}`));
  try {
    const count = await deleteFeedbackBefore(env.DB, deps.now() - FEEDBACK_DAYS * DAY_MS);
    deps.log.info(`crash-relay: deleted ${count} old feedback rows`);
  } catch (e) {
    deps.log.warn(`crash-relay: feedback cleanup failed: ${e?.message ?? e}`);
  }
}

/**
 * Deletes the feedback issues a year old from the private repo (#694). FEEDBACK_EXPIRY = "delete" does it;
 * anything else is a dry run that only logs counts. A failure is logged and, when deleting, raised as one
 * `relay-alert` issue; the issues stay, so the next run tries them again. Logs counts and error types only.
 */
async function expireFeedback(env, deps) {
  const apply = env.FEEDBACK_EXPIRY === 'delete';
  const token = env.FEEDBACK_TOKEN || env.DUMP_TOKEN || env.GITHUB_TOKEN;
  if (!token) {
    deps.log.warn('crash-relay: feedback expiry skipped: no FEEDBACK_TOKEN, DUMP_TOKEN or GITHUB_TOKEN');
    return;
  }
  let github;
  let repo;
  let failure = null;
  try {
    repo = feedbackRepo(env);
    github = githubClient({ fetch: deps.fetch, token });
    const result = await expireFeedbackIssues(github, repo, { now: deps.now(), apply });
    deps.log.info(
      `crash-relay: feedback expiry (${apply ? 'delete' : 'dry run'}): ${result.found} due, ${result.deleted} deleted, ` +
        `${result.notDeletable} old but not deletable${result.windowFull ? ', window full' : ''}`,
    );
    failure = result.error ?? null;
  } catch (e) {
    failure = e;
  }
  if (failure === null) return;
  deps.log.warn(`crash-relay: feedback expiry failed: ${failure?.message ?? failure}`);
  if (!apply || !github) return;
  try {
    await raiseAlert(github, repo, failure?.message ?? 'unknown error');
  } catch (e) {
    deps.log.warn(`crash-relay: feedback expiry alert failed: ${e?.message ?? e}`);
  }
}

/**
 * The cron trigger's retry: files up to FEEDBACK_RETRIES_PER_RUN waiting messages, oldest first. Stops at
 * the first failure (GitHub down, the run's calls used up), except a look-up too long for one message,
 * which leaves that message waiting and goes on with the next (#734).
 */
async function retryFeedback(env, deps) {
  const waiting = await unfiledFeedback(env.DB, FEEDBACK_RETRIES_PER_RUN);
  for (const job of waiting) {
    try {
      await fileFeedback(env, deps, job);
    } catch (e) {
      deps.log.warn(`crash-relay: feedback ${job.id} still waits: ${e?.message ?? e}`);
      if (!(e instanceof FeedbackLookupTooLong)) return;
    }
  }
}
