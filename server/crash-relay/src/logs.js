// Debug logs from the app (#336): the checks of one upload, its R2 key, and the read path's keys.
// Pure logic, except unpackedSize, which reads a stream. The app sends one gzipped JSON-lines file
// per request; nothing here reads what the file says.

/** Days a log stays in R2 (the daily cleanup, and the R2 lifecycle rule in the README). */
export const LOG_DAYS = 30;

/**
 * Caps. A file on the phone is cut at 256 KB (DebugLog.MAX_FILE_BYTES) and the phone keeps at most
 * 10 MB (PendingLogs.MAX_BYTES), about 40 files, so a day of one phone fits well inside the per-install
 * caps. Everyone together stays under R2's free 10 GB: 256 MB a day for 30 days is 7.5 GB.
 */
export const LOG_LIMITS = Object.freeze({
  /** The gzipped body. */
  maxBodyBytes: 1024 * 1024,
  /** The file once unpacked: a small body that unpacks to more (a gzip bomb) is refused. */
  maxUnpackedBytes: 8 * 1024 * 1024,
  maxFilesPerInstallPerDay: 60,
  maxBytesPerInstallPerDay: 8 * 1024 * 1024,
  /** Several phones may share an address (a home network): a cap per address, above one phone's. */
  maxFilesPerIpPerDay: 200,
  maxBytesPerDay: 256 * 1024 * 1024,
});

/**
 * What a log holds, chosen on the phone; each level has its own prefix, so the reader can tell them
 * apart. anon: "Anonymous typing stats", no words at all (the app's DumpScrubber). words: anon plus
 * the words of a correction (with up to 3 candidates), an undo, a learned word taken back or fixed, or a
 * picked suggestion, common dictionary words only. full: Debug
 * mode's whole log, words and text included.
 */
export const LOG_LEVELS = Object.freeze(['anon', 'words', 'full']);

const DAY_MS = 24 * 3600 * 1000;
const INSTALL_ID = /^[A-Za-z0-9_-]{8,64}$/;
/** "1.2.3 (build 10203)": printable ASCII on one line. */
const APP_VERSION = /^[\x20-\x7e]{1,100}$/;
const DAY = /^(\d{4})-(\d{2})-(\d{2})$/;
/** The phone's file name ("20261210-110000-000.jsonl") with .gz added. */
const FILE = /^[A-Za-z0-9][A-Za-z0-9_-]{0,63}\.jsonl\.gz$/;
/** A key the read path serves: logs/<level>/<installId>/<day>/<file>. */
const KEY = /^logs\/(anon|words|full)\/[A-Za-z0-9_-]{8,64}\/\d{4}-\d{2}-\d{2}\/[A-Za-z0-9][A-Za-z0-9_-]{0,63}\.jsonl\.gz$/;
/** A list prefix after "logs/": a level (or a start of one), then optionally an install id, its day and more. */
const PREFIX = /^([a-z]{1,5}(\/([A-Za-z0-9_-]{1,64}(\/[0-9-]{0,10}(\/[A-Za-z0-9_.-]{0,80})?)?)?)?)?$/;

/**
 * One checked upload.
 * @typedef {object} LogUpload
 * @property {string} level      anon, words or full (LOG_LEVELS).
 * @property {string} installId  The app's random install id.
 * @property {string} appVersion e.g. "1.2.3 (build 10203)".
 * @property {string} day        yyyy-mm-dd, the phone's day of the upload.
 * @property {string} file       e.g. "20261210-110000-000.jsonl.gz".
 */

/**
 * Checks the query [params] of an upload at time [now]. The day may be a day off UTC either way (the
 * phone's own day) and at most LOG_DAYS old.
 * @param {URLSearchParams} params
 * @returns {{ok: true, upload: LogUpload} | {ok: false, reason: string}}
 */
export function validateLogUpload(params, now) {
  const level = params.get('level') ?? '';
  if (!LOG_LEVELS.includes(level)) return { ok: false, reason: `level must be one of ${LOG_LEVELS.join(', ')}` };
  const installId = params.get('installId') ?? '';
  if (!INSTALL_ID.test(installId)) return { ok: false, reason: 'installId must be 8 to 64 of A-Z a-z 0-9 _ -' };
  const appVersion = params.get('appVersion') ?? '';
  if (!APP_VERSION.test(appVersion) || appVersion.trim() === '') return { ok: false, reason: 'appVersion must be one line of printable ASCII, at most 100 characters' };
  const day = params.get('day') ?? '';
  if (!validDay(day, now)) return { ok: false, reason: `day must be yyyy-mm-dd, from ${LOG_DAYS} days ago to tomorrow` };
  const file = params.get('file') ?? '';
  if (!FILE.test(file)) return { ok: false, reason: 'file must be a name of A-Z a-z 0-9 _ - ending in .jsonl.gz' };
  return { ok: true, upload: { level, installId, appVersion: appVersion.trim(), day, file } };
}

function validDay(day, now) {
  const match = DAY.exec(day);
  if (!match) return false;
  const [y, m, d] = match.slice(1).map(Number);
  const ms = Date.UTC(y, m - 1, d);
  const date = new Date(ms);
  if (date.getUTCFullYear() !== y || date.getUTCMonth() !== m - 1 || date.getUTCDate() !== d) return false;
  const today = Date.UTC(new Date(now).getUTCFullYear(), new Date(now).getUTCMonth(), new Date(now).getUTCDate());
  return ms >= today - LOG_DAYS * DAY_MS && ms <= today + DAY_MS;
}

/** Where [upload] goes in R2. */
export function logKey(upload) {
  return `logs/${upload.level}/${upload.installId}/${upload.day}/${upload.file}`;
}

/** Whether [key] is one the read path may serve. */
export function isLogKey(key) {
  return KEY.test(key);
}

/** Whether [prefix] (after "logs/") may be listed. */
export function isListPrefix(prefix) {
  return PREFIX.test(prefix) && !prefix.includes('..');
}

/** The level, install id and day in [key] (logs/<level>/<installId>/<day>/<file>). */
export function partsOf(key) {
  const [, level, installId, day] = key.split('/');
  return { level, installId, day };
}

/** The UTC day of [ms], yyyy-mm-dd. */
export function utcDay(ms) {
  return new Date(ms).toISOString().slice(0, 10);
}

/** Seconds from [ms] to the next UTC midnight, when the daily limits start again. */
export function secondsToNextDay(ms) {
  const next = Math.floor(ms / DAY_MS) * DAY_MS + DAY_MS;
  return Math.max(1, Math.ceil((next - ms) / 1000));
}

/** Whether [bytes] start like gzip (1f 8b, deflate). */
export function looksGzipped(bytes) {
  return bytes.byteLength >= 18 && bytes[0] === 0x1f && bytes[1] === 0x8b && bytes[2] === 0x08;
}

/**
 * Unpacks [bytes] (gzip) without keeping the result, up to [max] bytes: {size}, {tooLarge: true} past
 * [max], or {invalid: true} when it is not a whole gzip stream.
 * @returns {Promise<{size: number} | {tooLarge: true} | {invalid: true}>}
 */
export async function unpackedSize(bytes, max) {
  let reader;
  try {
    reader = new Blob([bytes]).stream().pipeThrough(new DecompressionStream('gzip')).getReader();
    let size = 0;
    for (;;) {
      const { done, value } = await reader.read();
      if (done) return { size };
      size += value.byteLength;
      if (size > max) {
        await reader.cancel().catch(() => {});
        return { tooLarge: true };
      }
    }
  } catch {
    return { invalid: true };
  }
}
