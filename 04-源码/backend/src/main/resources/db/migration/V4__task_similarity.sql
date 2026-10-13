CREATE TABLE task_similarity_pair (
    id BIGSERIAL PRIMARY KEY,
    task_id BIGINT NOT NULL,
    left_submission_id BIGINT NOT NULL,
    right_submission_id BIGINT NOT NULL,
    left_student_id BIGINT NOT NULL,
    right_student_id BIGINT NOT NULL,
    left_content_version INT,
    right_content_version INT,
    pair_score NUMERIC(5,4) NOT NULL,
    severity VARCHAR(8) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    shared_chars INT NOT NULL DEFAULT 0,
    shared_ratio_left NUMERIC(6,4) NOT NULL DEFAULT 0,
    shared_ratio_right NUMERIC(6,4) NOT NULL DEFAULT 0,
    fingerprint_score NUMERIC(5,4) NOT NULL DEFAULT 0,
    coverage_score NUMERIC(5,4) NOT NULL DEFAULT 0,
    lexical_score NUMERIC(5,4) NOT NULL DEFAULT 0,
    evidence_json TEXT,
    teacher_note VARCHAR(500),
    created_at TIMESTAMP DEFAULT NOW(),
    updated_at TIMESTAMP DEFAULT NOW(),
    CONSTRAINT uq_task_similarity_pair UNIQUE (left_submission_id, right_submission_id)
);

CREATE INDEX idx_task_similarity_pair_task ON task_similarity_pair(task_id);
CREATE INDEX idx_task_similarity_pair_left ON task_similarity_pair(left_submission_id);
CREATE INDEX idx_task_similarity_pair_right ON task_similarity_pair(right_submission_id);
CREATE INDEX idx_task_similarity_pair_score ON task_similarity_pair(pair_score);
CREATE INDEX idx_task_similarity_pair_status ON task_similarity_pair(status);

CREATE TABLE task_similarity_span (
    id BIGSERIAL PRIMARY KEY,
    pair_id BIGINT NOT NULL,
    rank_no INT NOT NULL,
    left_start INT NOT NULL,
    left_end INT NOT NULL,
    right_start INT NOT NULL,
    right_end INT NOT NULL,
    left_excerpt TEXT,
    right_excerpt TEXT,
    span_score NUMERIC(5,4) NOT NULL DEFAULT 0,
    source_bias VARCHAR(32),
    created_at TIMESTAMP DEFAULT NOW()
);

CREATE INDEX idx_task_similarity_span_pair ON task_similarity_span(pair_id, rank_no);
