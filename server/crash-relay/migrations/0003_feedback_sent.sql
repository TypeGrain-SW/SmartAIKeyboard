-- The latest send of a feedback message to GitHub (#734). Apply once, after 0001_feedback.sql and BEFORE
-- deploying the Worker that uses it (it reads and writes the column), with:
--   npx wrangler d1 execute crash-relay --remote --file migrations/0003_feedback_sent.sql
-- Run a second time it fails with "duplicate column name" and changes nothing.
-- Times are ms since the epoch (UTC).

-- issue_tried stays the first send. A row sent before this column came has issue_sent NULL: when its issue
-- was made is not known, so it is looked up among all the issues since the message arrived, as before.
ALTER TABLE feedback ADD COLUMN issue_sent INTEGER;
