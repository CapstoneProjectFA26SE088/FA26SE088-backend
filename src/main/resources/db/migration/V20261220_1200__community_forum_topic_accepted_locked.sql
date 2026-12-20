-- Nguồn: docs/db/C5-community-moderation-ai-notification.sql (Cluster 5, Version v0.5 · 20/12/2026)
-- Bảng: forum_threads (+4 cột: chủ đề, câu trả lời hay nhất, khoá thread) (+ sửa mô tả IMAGE_ANALYSIS_CONFIDENCE_THRESHOLD)

-- =====================================================================================
-- F5 (UC41): topic, accepted answer and lock of a forum thread.
-- =====================================================================================

ALTER TABLE forum_threads
    ADD COLUMN topic                 varchar(30) NOT NULL DEFAULT 'OTHER',
    ADD COLUMN accepted_answer_id    bigint,
    ADD COLUMN locked_at             timestamptz,
    ADD COLUMN locked_by_account_id  bigint;

-- Same 7 values as the Java enum ForumTopic.
ALTER TABLE forum_threads ADD CONSTRAINT ck_forum_threads_topic CHECK (topic IN (
    'FILM_STOCK', 'CAMERA_GEAR', 'DEVELOPING', 'SCANNING_PRINTING', 'SHOOTING_TECHNIQUE', 'LAB_SERVICE', 'OTHER'));
ALTER TABLE forum_threads ADD CONSTRAINT ck_forum_threads_lock CHECK (
    (locked_at IS NULL) = (locked_by_account_id IS NULL));
ALTER TABLE forum_threads ADD CONSTRAINT fk_forum_threads_accepted_answer
    FOREIGN KEY (accepted_answer_id) REFERENCES forum_answers (id);
ALTER TABLE forum_threads ADD CONSTRAINT fk_forum_threads_locker
    FOREIGN KEY (locked_by_account_id) REFERENCES user_accounts (id);

COMMENT ON COLUMN forum_threads.accepted_answer_id IS 'Kept when the answer is hidden by a Moderator; the API shows it only while that answer is VISIBLE.';

-- SCR-30: public list filtered by topic, newest first.
CREATE INDEX ix_forum_threads_topic ON forum_threads (topic, created_at DESC) WHERE status = 'VISIBLE';

-- UC40: below the threshold the suggestion is still returned, flagged lowConfidence.
UPDATE system_parameters
SET description = 'Below this confidence the suggested film stock is flagged lowConfidence; the user always confirms (UC40)'
WHERE param_key = 'IMAGE_ANALYSIS_CONFIDENCE_THRESHOLD';
