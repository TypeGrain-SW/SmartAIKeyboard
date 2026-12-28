# Crash relay

A small Cloudflare Worker that lets Typegrain report a crash without a GitHub account (#248). The
app sends the crash to the Worker; the Worker stores it, groups it with earlier reports of the same
bug, and opens or updates a GitHub issue. It runs on Cloudflare's free plan: Workers and a D1
database, and since #336 an R2 bucket for debug logs and, since #257, crash dumps (R2's free tier,
10 GB, but turning R2 on asks for a payment method on the account). Since #338 a second bucket holds the dev builds Debug mode
installs (30 builds of about 64 MB: about 2 GB).

## What it does

- **`POST /v1/crash`** takes one crash report as JSON (schema 1, below), checks it and stores it in D1.
- **Signature:** reports of the same bug share a signature: a SHA-256 of the kind, the exception
  class and the top 5 app frames (`com.github.dm17ryk.smartaikeyboard`), without line numbers and
  with lambda and `$1` numbers removed. For native crashes: the signal and the top 5 frames,
  without addresses, offsets and build ids, and with the library's file name only (the install
  folder has random parts).
- **GitHub:**
  - The first report of a signature opens an issue in `TypeGrain-SW/SmartAIKeyboard`, labelled
    `type: bug` and `area: release`. It holds the device line, the app version and the stack.
  - A known signature in a new app version adds one comment to its issue. If GitHub refuses the
    comment, the version waits in D1 and the next report of that signature posts it.
  - The dump, if the phone sent one, goes to **no** GitHub repository: the relay keeps it in R2 until
    it is processed (see [Crash dumps](#crash-dumps-257)).
- **Order:** the report is stored first, then the Worker answers, then it calls GitHub in the
  background. If GitHub fails, nothing is lost: the report stays in D1, and a missing issue is
  created on the next report of that signature.
- **Caps against flooding** (the endpoint is open to anyone):
  - at most 20 new issues in any 24 hours, counted by when each issue is opened (issues being
    created hold a slot); a signature over the cap gets its issue from a later report;
  - at most 20 app versions listed (and commented on) per signature;
  - only the first 10 reports of a signature keep their dump.
- **Cleanup:** once a dump is in R2, it is dropped from D1. A daily cron trigger deletes reports
  older than 90 days. Signatures (counts, versions, issue numbers) stay.

## Crash dumps (#257)

- **Where:** the R2 bucket of the debug logs (binding `LOGS`, bucket `typegrain-logs`), under a prefix
  of its own: `dumps/<day>/<signature>/<report id>.txt` (the UTC day it arrived, the crash's signature,
  the report's random id). Never in a git repository, so no dump ever enters git history.
- **Written once:** the write is conditional (`If-None-Match: *`) and the dump's SHA-256 is kept with
  it (metadata `signature`, `reportId`, `appVersion`, `received`, `sha256`). The same dump written
  again changes nothing; another dump under the name is refused and the stored one kept.
- **Order:** the report (with its dump) is stored in D1 first, the relay answers `202`, then the dump
  goes to R2 and is dropped from D1. If R2 fails, the dump waits in D1 and the daily cron stores it
  (20 a run, oldest first). It needs no GitHub token.
- **Processed, then deleted.** The developer's hourly check lists new dumps, adds a text-free summary
  to the crash issue, and deletes each dump once it is processed.
- **At most 30 days, processed or not:** the daily cron deletes every dump that arrived more than 30
  days ago (by its `received` time, also when it reached R2 late), and drops from D1 any dump older
  than that which never reached R2. The bucket's lifecycle rule on `dumps/` (setup below) is the
  backstop. The keys start with the day, so the cleanup reads the oldest first and needs no cursor.
- **The read path, for the developer only**, with the same secret and header as the logs
  (`Authorization: Bearer <LOGS_READ_TOKEN>`):
  - `GET /v1/dumps?prefix=<day>/<signature>/&cursor=<c>&limit=<n>` lists the dumps, oldest day first:
    `{"objects": [{"key", "day", "signature", "id", "size", "uploaded", "received", "appVersion"}], "cursor": "..." | null}`.
    The prefix is optional and may stop after the day (`2026-12-12/`); `cursor` comes from the page before.
  - `GET /v1/dumps/<day>/<signature>/<id>.txt` reads one dump (`text/plain`).
  - `DELETE /v1/dumps/<day>/<signature>/<id>.txt` deletes it once processed: `204`, or `404` when it
    is gone already.
  - Without the secret set the read path answers `404`; with a wrong token `401`; a key that is not a
    dump's `400`; another method `405`. At most 60 requests a minute per address (`LOGS_LIMITER`, keyed
    by a SHA-256 of the address, which is not stored): `429 rate_limited` with `Retry-After: 60`.
- **Dumps from before #257** went to the private debug repo as `crashes/relay/<signature>/<id>.txt`.
  The relay no longer writes there; see [Old dumps in the debug repo](#old-dumps-in-the-debug-repo-optional-destructive).

## Feedback (#278)

- **`POST /v1/feedback`** takes one message from the app's feedback form (schema 1, below): a bug,
  a feature request, an idea or a question, from someone without a GitHub account.
- **Private only.** Each message becomes an issue in the **private** repo (`FEEDBACK_REPO`,
  `TypeGrain-SW/SmartAIKeyboard-debug`), labelled `feedback` and `feedback: <kind>`. Nothing goes to
  the public repo by itself; the Worker refuses to file feedback when `FEEDBACK_REPO` names the
  public `ISSUE_REPO`. Good items are moved to the public repo by hand, without the contact.
- **Order:** checks, then the limits and the store in one D1 statement, then the answer `202`,
  then the issue in the background. If GitHub fails (or no token is set), the message waits in D1
  and the daily cron trigger files it (the oldest 20 a run). Once the issue exists, the message is
  dropped from D1; its row (kind, time, the form's id) stays for the limits.
- **One issue per message, even when GitHub's answer is lost.** Each issue ends with a hidden line
  `<!-- feedback-id: <message id> -->`. A message sent to GitHub before (`issue_tried`, its first send;
  `issue_sent`, its latest) whose issue number is not stored is looked up by that line among the private
  repo's issues updated since it arrived before it is filed again. They are read oldest first, up to
  the first one made after the latest send could have made one (its claim's 10 minutes and a minute
  of clock skew), so issues made later cost nothing; a message whose latest send is not known (sent
  before `issue_sent` was added) is looked up among them all. If GitHub cannot be asked, it waits. If that
  look-up needs more than 10 pages of 100, it waits too, and the cron goes on with the next message
  (#734). An issue made whose number could not be stored is tried 3 times, then found by its line once
  the claim (10 minutes) lapses.
- **Limits** (in D1, counted over the last 24 hours, valid messages only):
  - 5 messages per install (the form's own random id, not Debug mode's install id);
  - 100 messages from everyone together.
- **Cleanup:** the daily cron trigger deletes feedback rows older than 90 days, filed or not. The
  private issues are deleted one year after they arrived (#694, see "Deleting old feedback" below),
  which is what the privacy policy promises.
- **Body text:** the issue shows the text as written: every Markdown character is escaped, so no
  `@` ping, link or heading comes from a message. The contact and the phone details appear only
  when the user added them. The form's id is never posted; the message id only on the hidden line.

## Debug logs (#336)

- **`POST /v1/logs`** takes one debug log file from the app: the body is the gzipped JSON-lines file
  (`Content-Type: application/gzip`), and the query names it:
  `?level=<anon|words|full>&installId=<id>&appVersion=<version>&day=<yyyy-mm-dd>&file=<name>.jsonl.gz`.
  Every debug log goes this way, at the level the phone wrote it at: `full` is Debug mode's whole log
  (words and text included), `anon` is "Anonymous typing stats" (no words: numbers, yes/no values and
  fixed names only), `words` is `anon` plus "Also send corrected words" (the typed and resulting
  words of a correction, an undo, a learned word taken back or fixed, or a picked suggestion, and up to
  three words considered for a correction, usually including the one chosen; common dictionary words
  only, and every word of an event as its length when any word in it but the candidates has a capital). The app scrubs a file before it
  sends it; the relay never reads what a file says. No GitHub token.
- **Stored in R2** (binding `LOGS`, bucket `typegrain-logs`) as `logs/<level>/<installId>/<day>/<file>`,
  so each level has its own prefix, with the app version, the arrival time and the file's SHA-256 as
  metadata. A file is written once and never replaced, for as long as it is kept: a retry of a file
  already stored, with the same content, is a 202 with nothing written or counted again; the same
  name with other content (of any size) is refused (409 `conflict`) and the stored file kept, so a
  small file cannot be replaced by a large one past the byte caps. The write is conditional
  (`If-None-Match: *`), so two uploads at once cannot both write. The app drops a file the relay
  refuses so.
- **No key in the app.** Abuse is bounded by caps, checked only for valid uploads:
  - the body at most 1 MB gzipped and 8 MB unpacked (a gzip bomb is refused);
  - per install id and UTC day: 60 files and 8 MB;
  - per address and UTC day: 200 files (several phones may share one);
  - everyone together: 256 MB a day (30 days of that is 7.5 GB, inside R2's free 10 GB);
  - per minute: 60 uploads per install id and per address (`LOGS_LIMITER`).
- **Kept 30 days:** the bucket's lifecycle rule deletes them, and the daily cron trigger deletes logs
  older than 30 days too, in case the rule is missing. Each run looks at up to 20,000 keys and goes on
  from where the last one stopped (its cursor is kept in D1, table `log_cleanup`), so every old log is
  reached however many live ones come before it.
- **The read path, for the developer only:** with the secret `LOGS_READ_TOKEN` set, and the header
  `Authorization: Bearer <LOGS_READ_TOKEN>`:
  - `GET /v1/logs?prefix=<level>/<installId>/<day>/&cursor=<c>&limit=<n>` lists the logs, oldest key
    first: `{"objects": [{"key", "level", "installId", "day", "size", "uploaded", "appVersion"}], "cursor": "..." | null}`.
    The prefix is optional and may stop anywhere (`full/`, `anon/<installId>/`); `cursor` comes from
    the page before.
  - `GET /v1/logs/<level>/<installId>/<day>/<file>` downloads one file, gzipped as it was sent.
  - Without the secret set the read path answers `404`; with a wrong token `401`.

Answers of `POST /v1/logs`: `202 {"key": "logs/..."}` when stored; every error is
`{"error": "...", "code": "..."}`:

| Status | `code` | When |
|---|---|---|
| `400` | `invalid` | a query field is missing or wrong, or the body is not a whole gzip stream |
| `405`, `415` | `bad_request` | another method than POST, or not `application/gzip` |
| `413` | `too_large` | more than 1 MB gzipped or 8 MB unpacked |
| `429` | `install_limit`, `ip_limit`, `daily_cap` | a daily cap; `Retry-After` is the time to the next UTC midnight |
| `429` | `rate_limited` | too many this minute; `Retry-After: 60` |
| `503` | `unavailable` | D1 or R2 is unavailable, or the relay has no R2 binding; try later |

## Dev builds (#338)

- **Where they are:** the R2 bucket `typegrain-dev` (binding `DEV`), a bucket of its own so the logs'
  30-day lifecycle rule never reaches an APK. After every merge to master, `dev-build.yml` puts
  `dev/<versionCode>.apk`, then `dev/<versionCode>.apk.sha256` (`sha256sum` output), and last
  `dev/latest.json`, so `latest.json` never names an APK that is not there yet.
- **`GET /v1/dev/latest`** answers `latest.json` (cached a minute):

  ```json
  {"versionCode": 29951445, "versionName": "dev-29951445-8e3cc50", "commit": "<40 hex>",
   "notes": "master, commit <sha> (CI run <id>)", "sha256": "<64 hex>", "size": 63883963,
   "url": "/v1/dev/29951445.apk"}
  ```

  `url` is a path on the relay. With no build published, or no `DEV` binding, it is a `404`: a phone
  in Debug mode then falls back to the GitHub token, if it has one.
- **One newest build per application id (#456).** `GET /v1/dev/latest` (`dev/latest.json`) is the old
  id's, `com.github.dm17ryk.smartaikeyboard`: the installs made before the move read only that one, so
  it only ever names old-id builds (at the end, the dev bridge). Any other id has
  `GET /v1/dev/latest-<id>` (`dev/latest-<id>.json`), e.g. `/v1/dev/latest-com.typegrain.keyboard`.
  `latest.json` also names the build's id (`"package"`), and the app never installs another id's
  build. The build files share one numbering, so both live side by side under `dev/`.
- **`GET /v1/dev/<versionCode>.apk`** streams the APK from R2 (`application/vnd.android.package-archive`,
  cached a year: a build never changes); **`GET /v1/dev/<versionCode>.apk.sha256`** its checksum line.
  Both answer an ETag, a `304` to a matching `If-None-Match`, and `HEAD`.
- **Public, no token.** Dev APKs are debug builds of the public source, signed with the dev key; the
  app checks the SHA-256 of `latest.json` before it installs. APK downloads are limited to 10 a
  minute per address (`DEV_LIMITER`, `429 rate_limited` with `Retry-After: 60`); the limiter gets a
  SHA-256 of the address, never the address, and nothing of a download is stored.
- **Kept:** the 30 newest builds by versionCode, and always the ones the `latest` files name. The daily
  cron trigger deletes the APKs and checksums of older ones.

## Privacy

- **No IP address stored.** The Worker reads `CF-Connecting-IP` only for a log upload (#336), to count
  uploads per address and day: it keeps a SHA-256 of the address with a random salt of that UTC day,
  never the address, and the daily cleanup deletes a day's salt the day after, so from then on no
  hash can be matched to an address. A dev APK download (#338) and the dumps read path (#257) read it
  only to key their per-minute limiter with a SHA-256 of it, which is not stored. Crash reports and feedback never read any address header. No
  address is logged. Workers Logs are off in `wrangler.toml`, so the requests' details are not
  kept in the Worker's logs at Cloudflare either.
- **No dump in public, and none in git.** The issue holds the stack (class names and frames, no
  exception messages, as the app builds it) and the device line. The dump can hold debug events, so
  it is kept only in the relay's R2 storage, read only with the read secret, deleted once processed
  and at most 30 days after it arrived (#257).
- **Public text is plain.** Issue titles keep only the characters of class, method and library
  names; other values sit in code spans (no `@` pings), and text with hidden or reordering
  characters (zero-width, bidi controls) is refused.
- **Install id:** random, made on the phone, not derived from the device. It is only a rate-limit
  key and is stored with the report as given. It is never posted on GitHub.
- **Unknown fields are dropped** before anything is stored.

## The request

`POST /v1/crash` with `Content-Type: application/json`:

| Field | Type | Notes |
|---|---|---|
| `schema` | number | `1` |
| `kind` | string | `"java"` or `"native"` |
| `time` | number | when it crashed, ms since the epoch |
| `appVersion` | string | e.g. `"1.2.3 (build 10203)"` |
| `maker`, `model` | string | e.g. `"samsung"`, `"SM-S938B"` |
| `android` | string | e.g. `"16 (API 36)"` |
| `process` | string | `"app"` or `"llm"` |
| `stack` | string | class names and frames only, lines joined by `\n` (`CrashReport.traceOf`); no zero-width or bidi control characters |
| `signal` | number | optional, native crashes: the signal (read from the stack when missing) |
| `dump` | string | optional, the crash dump (#241) |
| `installId` | string | optional, 8 to 64 of `A-Z a-z 0-9 _ -` |

Caps: the body 512 KB; the stack 64K characters, 600 lines, 1000 characters a line; text fields 100
characters on one line; the dump 144K characters (the phone's dump is at most two 64K parts and the
state lines).

Answers:

| Status | When |
|---|---|
| `202` `{"signature": "...", "issue": 123}` | stored; `issue` is `null` until the issue exists (the first report of a signature) |
| `400` `{"error": "..."}` | not JSON, or a field is missing or wrong (the reason says which) |
| `404` | another path |
| `405` | another method than POST |
| `413` | the body is larger than 512 KB (by `Content-Length` or by what arrives) |
| `415` | the content type is not `application/json` |
| `429` | too many reports: 5 a minute per install id, 10 a minute in all (counted only for valid reports); `Retry-After: 60` |
| `500` | an unexpected error; try again later |
| `503` | D1 is unavailable; try again later |

## The feedback request

`POST /v1/feedback` with `Content-Type: application/json`. Unlike a crash report, a message with
any other field is refused (`400 invalid`):

| Field | Type | Notes |
|---|---|---|
| `schema` | number | `1` |
| `messageId` | string | a UUID the app makes once per message, at Send, and sends again on every retry. Required: a body without one is refused (`400 invalid`); the form is not released yet, so no client sends one without it |
| `kind` | string | `"bug"`, `"feature"`, `"idea"` or `"question"` |
| `title` | string | one line, at most 120 characters |
| `text` | string | lines joined by `\n`, at most 5000 characters |
| `contact` | string | optional: a GitHub name or an email, one line, at most 100 characters |
| `device` | object | optional: exactly `build`, `model` and `android`, one line each, at most 100 characters |
| `installId` | string | the form's random id, 8 to 64 of `A-Z a-z 0-9 _ -`: the per-install limit's key only |

No control characters (the text keeps `\n` and `\t`), no bidi embeddings, overrides or isolates,
no BOM. Zero-width joiners and direction marks are fine (Persian, Hebrew, emoji need them). The body
is at most 32 KB.

Answers: `202 {"id": "<messageId>"}` when stored. A retry of a message the relay already has (the
phone never got the first answer) gets the same `202` and changes nothing: no second row, no second
issue, no place in the limits. The message id is the row's id, and the row is kept 90 days from its
arrival. The app deletes a message it could not send within 30 days of the first try, so every
retry arrives while the row is still there. Every error is
`{"error": "...", "code": "..."}`; the
app shows its own message for the code:

| Status | `code` | When |
|---|---|---|
| `400` | `invalid` | a field is missing, wrong, too long, or unknown (the reason says which) |
| `400`, `405`, `415` | `bad_request` | not JSON, not UTF-8, another method than POST, or not `application/json` |
| `413` | `too_large` | the body is larger than 32 KB |
| `429` | `install_limit` | 5 messages from this install in the last 24 hours; `Retry-After` says when a place frees |
| `429` | `daily_cap` | 100 messages from everyone in the last 24 hours; `Retry-After` as above |
| `500` | `internal` | an unexpected error; try again later |
| `503` | `unavailable` | D1 is unavailable; try again later |

## Setup (Dmitry, once)

You need Node.js (any recent version). `npx wrangler` downloads Wrangler, Cloudflare's tool, on
first use; nothing is installed in the repo. Run the commands in this folder
(`server/crash-relay`).

1. **Cloudflare account.** Sign up for free at <https://dash.cloudflare.com/sign-up> with an email
   and a password. The free plan needs no card.
2. **Log in Wrangler.** It opens the browser to allow access:

   ```
   npx wrangler login
   ```

3. **Create the database:**

   ```
   npx wrangler d1 create crash-relay
   ```

   It prints a `database_id`. Paste it into `wrangler.toml` in place of `PASTE-THE-DATABASE-ID-HERE`
   and commit that change (the id is not a secret).
4. **Create the tables:**

   ```
   npx wrangler d1 execute crash-relay --remote --file schema.sql
   ```

5. **GitHub token.** In GitHub: Settings, Developer settings, Personal access tokens, Fine-grained
   tokens, Generate new token. Repository access "Only select repositories": `SmartAIKeyboard`;
   permissions: **Issues: Read and write**. (Before #257 a second "dump token" with Contents access to
   `SmartAIKeyboard-debug` wrote the dumps; dumps now go to R2 and need no token.)
6. **Store the token as a Worker secret.** The command asks for the value; it is never in a file:

   ```
   npx wrangler secret put GITHUB_TOKEN
   ```

7. **Deploy:**

   ```
   npx wrangler deploy
   ```

   It prints the Worker's address, e.g. `https://crash-relay.<your-subdomain>.workers.dev`.
8. **Test it** with the sample crash in `examples/test-crash.json` (Windows has `curl.exe`):

   ```
   curl.exe -i -X POST https://crash-relay.<your-subdomain>.workers.dev/v1/crash -H "content-type: application/json" --data-binary "@examples/test-crash.json"
   ```

   The answer is `202` with a signature and `"issue": null`. Within a few seconds a new issue
   "Crash: IllegalStateException in RelayTest.check" appears in SmartAIKeyboard, and the dump is in
   R2 (`GET /v1/dumps`, once debug logs are set up below). Send it again: the answer now has the issue
   number. Close the test issue afterwards. If no issue appears, `npx wrangler tail` shows the
   Worker's log lines while you send it again (no addresses in them).

To change the Worker later, edit the code and run `npx wrangler deploy` again. A change to
`schema.sql` must keep `CREATE TABLE IF NOT EXISTS` and is applied with step 4.

### Adding the feedback form (#278), once

1. **The feedback table:**

   ```
   npx wrangler d1 execute crash-relay --remote --file migrations/0001_feedback.sql
   ```

2. **A token for the private issues:** a fine-grained token with only **Issues: Read and write** on
   only `SmartAIKeyboard-debug`, stored as:

   ```
   npx wrangler secret put FEEDBACK_TOKEN
   ```

   The Worker uses `FEEDBACK_TOKEN`, else `DUMP_TOKEN` (the older dump token, if it has that
   permission), else `GITHUB_TOKEN`.
3. **Labels (optional).** GitHub creates `feedback` and `feedback: bug` (`feature`, `idea`,
   `question`) in `SmartAIKeyboard-debug` with the first issue; create them first to pick colors.
4. **Deploy** (`npx wrangler deploy`) and send `examples/test-feedback.json`:

   ```
   curl.exe -i -X POST https://crash-relay.<your-subdomain>.workers.dev/v1/feedback -H "content-type: application/json" --data-binary "@examples/test-feedback.json"
   ```

   The answer is `202` with the file's `messageId`; a private issue "Question: Relay test" appears
   in `SmartAIKeyboard-debug`. Close it afterwards. Sending the file again answers `202` and files
   nothing: it is the same message. To test again, change its `messageId` (any other UUID).

### Deleting old feedback (#694), once

The privacy policy says a message in the private repository is deleted one year after it arrived. A
cron trigger of its own (`47 4,10,16 * * *`: three runs a day, apart from the daily 03:17 one) does it: it reads the issues labelled `feedback` in `FEEDBACK_REPO`, oldest first,
and deletes (not closes) those created 365 days ago or longer. It goes by GitHub's creation time, so
messages stored before this existed are covered, whether or not D1 still has their row. It deletes
only issues that the relay filed (the hidden `feedback-id` marker stands as a line of its own in the
body, anywhere, so a triage note added below it does not save an issue; no text of a message can make
such a line, a test proves it); pull requests and notes written by hand without the marker stay, and
nothing in R2 (debug logs, crash dumps, dev builds, which have their own terms) is touched. A run reads
the oldest 200 labelled issues (two pages of 100) and deletes at most 40, so the three runs of a day delete up to
120 and keep up with the 100 messages a day the relay accepts. The numbers come from Cloudflare's limit of 50
subrequests per invocation on the Workers Free plan (Workers limits, "Subrequests"; Workers Paid allows
10,000): each run is its own invocation and makes at most 44 GitHub calls (2 reads, 40 deletes, 2 for the alert),
and the retry of waiting messages in the daily run has its own 45. The Free plan allows 5 cron triggers per
account, all Workers together; this Worker uses 2 (a test keeps the string in `relay.js` and in
`wrangler.toml` equal, and any other trigger is treated as the daily run). A failed delete leaves the issue,
so the next run tries it again. Any GraphQL error counts as a failure, `NOT_FOUND` too (GitHub also
answers it when the token may not reach the issue, so a missing right must not look like success), and so
does an answer with no result; a failure is logged and, in delete mode, raised as the alert. The log line also
counts the old issues that are not deletable (a `feedback` label on something without the marker, or
the marker removed). When the oldest 200 hold nothing deletable at all, the job is stuck behind them;
that is reported as a failure (in delete mode by the alert below).

It starts as a **dry run** (`FEEDBACK_EXPIRY = "dry"` in `wrangler.toml`): it deletes nothing and logs
one line with counts only, for example `feedback expiry (dry run): 3 due, 0 deleted, 0 old but not
deletable`. To turn it on:

1. **The token** (`FEEDBACK_TOKEN`) needs **Issues: Read and write** on `SmartAIKeyboard-debug`, as for
   filing. GitHub's `deleteIssue` may demand more than that, for example that the token's owner is an
   admin of the repository; the GitHub documentation does not say. This is not verified. If the first
   real run is refused, the log shows `GitHub deleteIssue refused: FORBIDDEN` (or similar) and the alert
   below appears; then make the token's owner an admin of `SmartAIKeyboard-debug` (the token still
   covers only that repository).
2. **Deploy** with `FEEDBACK_EXPIRY = "dry"` (`npx wrangler deploy`) and wait for the next 04:47, 10:47 or 16:47 UTC run, or
   watch it with `npx wrangler tail`. Check the count in the `feedback expiry (dry run)` line against
   what you expect (nothing is due before the first feedback is a year old).
3. **Turn it on:** set `FEEDBACK_EXPIRY = "delete"` in `wrangler.toml`, deploy again, and after the next
   run check that the line says `(delete)` and that no issue with the label `relay-alert` appeared.
4. **If it fails:** when deleting, a failure opens one issue titled "The daily cleanup of old feedback
   failed" with the label `relay-alert` in `SmartAIKeyboard-debug` (GitHub e-mails the repository's
   watchers), with the failing call and its status, never a message or a token. No second one is made
   while it is open; close it once fixed. A dry run only logs.

The tests (`tests/feedback-relay.test.js`) cover the limit day, a message one second younger than the
limit, messages with no D1 row, edited bodies, pull requests, the dry run, a failed delete tried again,
more than a page of old issues, a full window, the alert and the shared call budget.

### Adding debug logs (#336), once

1. **Turn on R2** in the Cloudflare dashboard (R2 Object Storage). The free tier is 10 GB, but R2
   asks for a payment method before its first bucket.
2. **The bucket, and its 30-day rule:**

   ```
   npx wrangler r2 bucket create typegrain-logs
   npx wrangler r2 bucket lifecycle add typegrain-logs --name expire-logs --prefix logs/ --expire-days 30
   ```

3. **The tables of the daily limits:**

   ```
   npx wrangler d1 execute crash-relay --remote --file migrations/0002_logs.sql
   ```

4. **The read secret:** a long random string, typed when asked, never in a file. Keep a copy for
   `logwatch.py` (in an environment variable, not in the repo):

   ```
   npx wrangler secret put LOGS_READ_TOKEN
   ```

5. **Deploy** (`npx wrangler deploy`) and test: upload a small log, then list it.

   ```
   echo {"t":1,"e":"log_start"} > test.jsonl
   gzip -k test.jsonl
   curl.exe -i -X POST "https://crash-relay.<your-subdomain>.workers.dev/v1/logs?level=anon&installId=relay-test-0001&appVersion=test&day=<today, yyyy-mm-dd>&file=test.jsonl.gz" -H "content-type: application/gzip" --data-binary "@test.jsonl.gz"
   curl.exe -s "https://crash-relay.<your-subdomain>.workers.dev/v1/logs?prefix=anon/relay-test-0001/" -H "authorization: Bearer <LOGS_READ_TOKEN>"
   ```

   The upload answers `202` with its key; the list shows it. It goes by itself after 30 days.

Later migrations go in `migrations/` with the next number; each is applied once, the same way.

### The latest send of a feedback message (#734), once

The Worker from #734 on reads and writes the column `issue_sent`. Add it **before** that Worker is
deployed, or filing feedback fails (the messages wait in D1 until the column is there):

```
npx wrangler d1 execute crash-relay --remote --file migrations/0003_feedback_sent.sql
```

Messages sent to GitHub before have no `issue_sent`: they are looked up among all the issues since
they arrived, as before; once sent again, by the time of that send.

### Moving crash dumps to R2 (#257), once

No migration and no new secret: the dumps use the `typegrain-logs` bucket, `LOGS_READ_TOKEN` and the
tables already there.

1. **The 30-day rule for `dumps/`.** The logs' rule (`expire-logs`) covers only the `logs/` prefix,
   so the dumps need one of their own:

   ```
   npx wrangler r2 bucket lifecycle add typegrain-logs --name expire-dumps --prefix dumps/ --expire-days 30
   npx wrangler r2 bucket lifecycle list typegrain-logs
   ```

   The list shows both rules. (R2 counts the 30 days from the write; the cron counts from the
   arrival, so a dump written late still goes 30 days after it arrived.)
2. **Deploy** (`npx wrangler deploy`). From then on no dump goes to `SmartAIKeyboard-debug`, and the
   `DUMP_REPO` variable is gone from `wrangler.toml`.
3. **Test:** send `examples/test-crash.json` (step 8 of the setup) with a `dump` field added, then:

   ```
   curl.exe -s "https://crash-relay.<your-subdomain>.workers.dev/v1/dumps" -H "authorization: Bearer <LOGS_READ_TOKEN>"
   curl.exe -s "https://crash-relay.<your-subdomain>.workers.dev/v1/dumps/<day>/<signature>/<id>.txt" -H "authorization: Bearer <LOGS_READ_TOKEN>"
   curl.exe -i -X DELETE "https://crash-relay.<your-subdomain>.workers.dev/v1/dumps/<day>/<signature>/<id>.txt" -H "authorization: Bearer <LOGS_READ_TOKEN>"
   ```

   The list shows the dump, the second reads it, the third answers `204`; the list is then empty.
4. **The hourly check** reads `GET /v1/dumps`, processes each dump and sends `DELETE` for it.
5. **Optional:** the old dump token no longer needs **Contents** on `SmartAIKeyboard-debug`. If
   `FEEDBACK_TOKEN` is set, `DUMP_TOKEN` can be deleted (`npx wrangler secret delete DUMP_TOKEN`) and
   the token revoked in GitHub; if not, keep it with **Issues: Read and write** only, for feedback.

### Old dumps in the debug repo (optional, destructive)

Before #257 the relay committed each dump to `TypeGrain-SW/SmartAIKeyboard-debug` under
`crashes/relay/`. On 2026-12-12 that was 4 dumps of 2 signatures, in 4 commits. Deleting the files
leaves them in git history, so removing them for good means rewriting the repo's history. This is
optional and **destructive**: every commit after the first dump gets a new id, every clone of the repo
must be cloned again, and tags (the `dev-N` releases) are rewritten too. Read the dumps' summaries into
their crash issues first if they are wanted. Then, on a computer with `git` and
[git-filter-repo](https://github.com/newren/git-filter-repo) (`pip install git-filter-repo`):

1. **A backup, kept offline until you are sure** (it holds the dumps; delete it afterwards):

   ```
   git clone --mirror https://github.com/TypeGrain-SW/SmartAIKeyboard-debug.git debug-backup.git
   ```

2. **Rewrite a second mirror clone**, without the relay's dumps:

   ```
   git clone --mirror https://github.com/TypeGrain-SW/SmartAIKeyboard-debug.git debug-clean.git
   cd debug-clean.git
   git filter-repo --path crashes/relay/ --invert-paths
   git log --all --oneline -- crashes/relay/
   ```

   The last command prints nothing when no commit holds a dump any more. (Add
   `--path crashes/ --invert-paths` instead to drop the older Debug mode crash files under `crashes/`
   too.)
3. **Push it back**, over the old history (branch protection must allow a force push for this).
   `git filter-repo` removes the `origin` remote, so the address is given in full; branches and tags
   only, because GitHub refuses pushes to its `refs/pull/` refs:

   ```
   git push --force --all https://github.com/TypeGrain-SW/SmartAIKeyboard-debug.git
   git push --force --tags https://github.com/TypeGrain-SW/SmartAIKeyboard-debug.git
   ```

4. **Ask GitHub to drop the old objects.** Commits that no branch holds stay readable by their id
   for a while, and pull requests keep theirs. Contact GitHub Support for the repository and ask
   for its cached views and unreachable objects to be removed (GitHub's guide "Removing sensitive
   data from a repository" describes this).
5. Delete `debug-backup.git` once nothing is missing, and clone the repo again wherever it was used.

### Adding dev builds (#338), once

1. **The bucket** (R2 is already on since #336). No lifecycle rule: the cron keeps the newest 30.

   ```
   npx wrangler r2 bucket create typegrain-dev
   ```

2. **Deploy** (`npx wrangler deploy`): `GET /v1/dev/latest` answers `404` until the first build is in.
3. **An R2 token for CI that can write this bucket only.** In the dashboard: R2 Object Storage,
   Manage API tokens, Create Account API token. Permissions: **Object Read & Write**; Specify
   bucket(s): **Apply to specific buckets only**, `typegrain-dev`; no TTL is needed. Create it and copy
   the **Access Key ID** and the **Secret Access Key** (shown once). Such a token works only through
   R2's S3 API, which CI uses (`aws s3api`); it cannot reach the logs bucket, D1, the Worker or anything
   else of the account. (Wrangler's `r2 object put` goes through the Cloudflare REST API, which takes
   only an Admin token for the whole account, so CI does not use it.)
4. **The GitHub secrets** of `TypeGrain-SW/SmartAIKeyboard`, each typed when asked, never in a file.
   The account id is on the R2 overview page (it is not a secret, but keeping it with the keys is simplest):

   ```
   gh secret set R2_DEV_ACCESS_KEY_ID -R TypeGrain-SW/SmartAIKeyboard
   gh secret set R2_DEV_SECRET_ACCESS_KEY -R TypeGrain-SW/SmartAIKeyboard
   gh secret set CLOUDFLARE_ACCOUNT_ID -R TypeGrain-SW/SmartAIKeyboard
   ```

   Until all three are set, `dev-build.yml` skips the R2 upload with a notice and publishes to the
   private debug repo only, as before.
5. **Test:** merge anything to master (or run Dev build by hand on master), then:

   ```
   curl.exe -s https://crash-relay.<your-subdomain>.workers.dev/v1/dev/latest
   curl.exe -sI https://crash-relay.<your-subdomain>.workers.dev/v1/dev/<versionCode>.apk
   ```

   The first shows the build; the second `200` with its size. A phone in Debug mode with no token
   then finds it with Check for update on the Debug page.

## Tests

No install needed: Node's own test runner, with fakes for D1 (Node's built-in SQLite running
`schema.sql` and the migrations), the rate limiters and GitHub. From the repo root:

```
node --test server/crash-relay
```

CI runs them on every pull request.

## Files

- `src/index.js`: the Worker's entry; `src/relay.js`: the request flows and the cron trigger.
- `src/validate.js`: schema 1 and its caps; `src/signature.js`: signatures.
- `src/store.js`: the D1 queries; `schema.sql`: the tables; `migrations/`: later tables.
- `src/feedback.js`: the feedback check and its issue texts; `src/feedback-store.js`: its D1 queries.
- `src/feedback-expiry.js`: deleting feedback issues a year old, and the failure alert (#694).
- `src/github.js`: issue, comment and dump texts; `src/github-api.js`: the GitHub calls.
- `src/dumps-relay.js`: crash dumps in R2 (#257): the write, the read path and the cleanup.
- `src/logs.js`: the debug log upload's checks and caps; `src/logs-relay.js`: its upload, read path
  and cleanup; `src/logs-store.js`: its D1 queries (`migrations/0002_logs.sql`).
- `src/dev-relay.js`: dev builds from R2 (#338), and their cleanup.
- `src/http.js`: answers and the capped body read.

## License

Part of Typegrain, under the repository's [PolyForm Noncommercial License 1.0.0](../../LICENSE).
Commercial use needs a license from the author: see [COMMERCIAL.md](../../COMMERCIAL.md).
