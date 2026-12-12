// The texts of the crash relay (#248): issue title and body and the new-version comment, posted on
// GitHub, and the dump file, kept in R2 only (#257). Pure logic. Public texts never hold the dump or
// the install id.

import { exceptionClass, topAppFrame, topNativeFrame, signalOf } from './signature.js';
import { deviceLine } from './validate.js';

/** Labels of a new crash issue. */
export const ISSUE_LABELS = Object.freeze(['type: bug', 'area: release']);
/** GitHub's title limit is 256; shorter reads better in lists. */
const MAX_TITLE = 200;
/** GitHub's body limit is 65536 characters; the stack gets what the rest leaves. */
const MAX_BODY_STACK = 60_000;
const SIGNALS = { 4: 'SIGILL', 5: 'SIGTRAP', 6: 'SIGABRT', 7: 'SIGBUS', 8: 'SIGFPE', 11: 'SIGSEGV' };

/**
 * "Crash: IllegalStateException in SettingsActivity.onCreate" for Java, "Engine crash: signal 11
 * (SIGSEGV)" for native crashes (with the top frame's library when there is one).
 * @param {import('./validate.js').CrashReport} report
 */
export function issueTitle(report) {
  const title = report.kind === 'native' ? nativeTitle(report) : javaTitle(report);
  return title.length <= MAX_TITLE ? title : `${title.slice(0, MAX_TITLE - 3)}...`;
}

/**
 * The new issue's body: what crashed, where and in which version, then the stack. Never the dump.
 * @param {import('./validate.js').CrashReport} report
 * @param {string} signature
 * @param {number} received ms since the epoch.
 * @param {string[]} [versions] All app versions the signature was seen in so far.
 */
export function issueBody(report, signature, received, versions = [report.appVersion]) {
  const stack = cutStack(report.stack);
  const fence = fenceFor(stack);
  const others = versions.filter((v) => v !== report.appVersion);
  return [
    'Reported by the app through the crash relay, from a phone without a GitHub account.',
    '',
    `- **Kind:** ${report.kind}, ${code(report.process)} process`,
    `- **App version:** ${code(report.appVersion)}`,
    ...(others.length > 0 ? [`- **Seen in versions:** ${versions.map(code).join(', ')}`] : []),
    `- **Phone:** ${code(deviceLine(report))}`,
    `- **Crashed:** ${utc(report.time)}`,
    `- **Received:** ${utc(received)}`,
    `- **Signature:** ${code(signature)}`,
    '',
    'Later reports with this signature are counted by the relay; one in a new app version adds a comment here. ' +
      'A dump, if the phone sent one, is kept privately by the relay, in no repository, and deleted once it is ' +
      'processed, at most 30 days after it arrived.',
    '',
    fence,
    stack,
    fence,
    '',
  ].join('\n');
}

/**
 * The comment on an existing issue when its crash shows up in new app [versions] (usually one;
 * more when an earlier comment failed), with the [report] that posts it.
 */
export function versionComment(versions, report) {
  const seen = versions.length === 1 ? `a new app version: ${code(versions[0])}` : `new app versions: ${versions.map(code).join(', ')}`;
  return `Seen in ${seen}. Latest report: ${code(report.appVersion)} on ${code(deviceLine(report))}, ${utc(report.time)}.`;
}

/** The dump file: the report's head, the stack and the dump. Kept privately in R2 only (#257). */
export function dumpFile(report, signature, reportId, received) {
  return [
    `Crash relay report ${reportId}`,
    `Signature: ${signature}`,
    `Kind: ${report.kind} (${report.process} process)`,
    `App version: ${report.appVersion}`,
    `Phone: ${deviceLine(report)}`,
    `Crashed: ${utc(report.time)}`,
    `Received: ${utc(received)}`,
    '',
    report.stack,
    '',
    report.dump ?? '',
    '',
  ].join('\n');
}

function javaTitle(report) {
  const exception = nameOnly(lastPart(exceptionClass(report.stack)));
  const top = topAppFrame(report.stack);
  return top ? `Crash: ${exception} in ${nameOnly(top.split('.').slice(-2).join('.'))}` : `Crash: ${exception}`;
}

function nativeTitle(report) {
  const signal = signalOf(report);
  const name = signal === null ? 'unknown signal' : `signal ${signal}${SIGNALS[signal] ? ` (${SIGNALS[signal]})` : ''}`;
  const top = topNativeFrame(report.stack);
  return top ? `Engine crash: ${name} in ${nameOnly(top)}` : `Engine crash: ${name}`;
}

function lastPart(name) {
  return name.slice(name.lastIndexOf('.') + 1);
}

/**
 * Report text for a title, with only the characters of class, method and library names: no
 * "#12" link, @name or Markdown from a crafted report.
 */
function nameOnly(text) {
  return text.replace(/[^\w$.\-/ ()]/g, '_');
}

/** Inline code: GitHub does not ping @names inside it. Backticks would end it, so they become quotes. */
function code(value) {
  return `\`${String(value).replaceAll('`', "'")}\``;
}

/** A backtick fence longer than any backtick run in [text], so the text cannot close it. */
function fenceFor(text) {
  const longest = Math.max(0, ...(text.match(/`+/g) ?? []).map((run) => run.length));
  return '`'.repeat(Math.max(3, longest + 1));
}

function cutStack(stack) {
  if (stack.length <= MAX_BODY_STACK) return stack;
  const head = stack.slice(0, MAX_BODY_STACK);
  return `${head.slice(0, head.lastIndexOf('\n'))}\n... (cut to fit the issue; the whole stack is in the relay's database)`;
}

/** "2026-12-10 11:59 UTC". */
function utc(ms) {
  return `${new Date(ms).toISOString().slice(0, 16).replace('T', ' ')} UTC`;
}
