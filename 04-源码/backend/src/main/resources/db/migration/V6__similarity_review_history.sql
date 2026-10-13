ALTER TABLE task_similarity_pair ADD COLUMN left_submitted_at TIMESTAMP;
ALTER TABLE task_similarity_pair ADD COLUMN right_submitted_at TIMESTAMP;
UPDATE task_similarity_pair p SET left_submitted_at = s.submitted_at
FROM submission s WHERE s.id = p.left_submission_id AND s.current_version = p.left_content_version;
UPDATE task_similarity_pair p SET right_submitted_at = s.submitted_at
FROM submission s WHERE s.id = p.right_submission_id AND s.current_version = p.right_content_version;

CREATE TABLE task_similarity_review_log (
    id BIGSERIAL PRIMARY KEY,
    task_id BIGINT NOT NULL,
    left_submission_id BIGINT NOT NULL,
    right_submission_id BIGINT NOT NULL,
    left_content_version INT,
    right_content_version INT,
    left_submitted_at TIMESTAMP,
    right_submitted_at TIMESTAMP,
    teacher_id BIGINT,
    decision VARCHAR(16) NOT NULL,
    teacher_note VARCHAR(500),
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_similarity_review_history ON task_similarity_review_log(left_submission_id, right_submission_id, created_at);

-- Earlier builds did not record who made the decision. Preserve the known facts without inventing a teacher.
INSERT INTO task_similarity_review_log(task_id, left_submission_id, right_submission_id,
    left_content_version, right_content_version, left_submitted_at, right_submitted_at,
    decision, teacher_note, created_at)
SELECT task_id, left_submission_id, right_submission_id, left_content_version, right_content_version,
    left_submitted_at, right_submitted_at, status, teacher_note, COALESCE(updated_at, created_at, NOW())
FROM task_similarity_pair WHERE status IN ('CONFIRMED', 'DISMISSED') OR teacher_note IS NOT NULL;
