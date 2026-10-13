-- §9.2 DDL · Postgres 口径
CREATE TABLE users (
    id BIGSERIAL PRIMARY KEY,
    account VARCHAR(64) UNIQUE NOT NULL,
    name VARCHAR(64) NOT NULL,
    password_hash VARCHAR(128) NOT NULL,
    role VARCHAR(16) NOT NULL,
    avatar VARCHAR(255),
    status SMALLINT DEFAULT 0,
    created_at TIMESTAMP DEFAULT NOW(),
    updated_at TIMESTAMP DEFAULT NOW()
);

CREATE TABLE course (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    teacher_id BIGINT NOT NULL,
    term VARCHAR(32),
    created_at TIMESTAMP DEFAULT NOW()
);

CREATE TABLE course_member (
    id BIGSERIAL PRIMARY KEY,
    course_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    role VARCHAR(16),
    UNIQUE(course_id, user_id)
);

CREATE TABLE task (
    id BIGSERIAL PRIMARY KEY,
    course_id BIGINT,
    title VARCHAR(200) NOT NULL,
    description TEXT,
    word_min INT DEFAULT 500,
    word_max INT DEFAULT 2000,
    start_at TIMESTAMP,
    deadline_at TIMESTAMP,
    allowed_ai_scenes VARCHAR(100) DEFAULT 'OUTLINE,STRUCT,POLISH,REWRITE,SUMMARY',
    ai_daily_token_limit INT DEFAULT 20000,
    clipboard_rule_json TEXT,
    risk_config_json TEXT,
    allow_no_declaration SMALLINT DEFAULT 0,
    kb_binding_json TEXT,
    reflection_template_id BIGINT,
    status VARCHAR(16) DEFAULT 'PUBLISHED',
    owner_id BIGINT NOT NULL,
    created_at TIMESTAMP DEFAULT NOW(),
    updated_at TIMESTAMP DEFAULT NOW()
);

CREATE TABLE submission (
    id BIGSERIAL PRIMARY KEY,
    task_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    state VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    current_version INT DEFAULT 0,
    word_count INT DEFAULT 0,
    submitted_at TIMESTAMP,
    revision_round INT DEFAULT 0,
    analyze_status VARCHAR(16),
    analyze_attempt INT DEFAULT 0,
    analyze_last_error VARCHAR(500),
    score NUMERIC(5,2),
    review_decision VARCHAR(16),
    created_at TIMESTAMP DEFAULT NOW(),
    updated_at TIMESTAMP DEFAULT NOW(),
    UNIQUE(task_id, student_id)
);
CREATE INDEX idx_submission_task_state ON submission(task_id, state);
CREATE INDEX idx_submission_student_state ON submission(student_id, state);

CREATE TABLE document_content (
    submission_id BIGINT PRIMARY KEY,
    content_json TEXT,
    content_text TEXT,
    word_count INT DEFAULT 0,
    version INT DEFAULT 0,
    updated_at TIMESTAMP DEFAULT NOW()
);

CREATE TABLE document_version (
    id BIGSERIAL PRIMARY KEY,
    submission_id BIGINT NOT NULL,
    version_no INT NOT NULL,
    trigger VARCHAR(16),
    content_ref VARCHAR(255),
    word_count INT,
    diff_chars INT,
    levenshtein_ratio NUMERIC(5,4),
    created_at TIMESTAMP DEFAULT NOW()
);
CREATE INDEX idx_docver_sub ON document_version(submission_id, version_no);

CREATE TABLE edit_event (
    id BIGSERIAL PRIMARY KEY,
    submission_id BIGINT NOT NULL,
    client_event_id VARCHAR(64) UNIQUE,
    type VARCHAR(32) NOT NULL,
    client_ts TIMESTAMP,
    server_ts TIMESTAMP DEFAULT NOW(),
    payload_json TEXT
);
CREATE INDEX idx_event_sub_ts ON edit_event(submission_id, server_ts);

CREATE TABLE search_log (
    id BIGSERIAL PRIMARY KEY,
    submission_id BIGINT NOT NULL,
    keyword VARCHAR(255),
    result_doc_ids_json TEXT,
    clicked_doc_id BIGINT,
    ts TIMESTAMP DEFAULT NOW()
);
CREATE INDEX idx_searchlog_sub_ts ON search_log(submission_id, ts);

CREATE TABLE ai_call_log (
    id BIGSERIAL PRIMARY KEY,
    submission_id BIGINT,
    scene VARCHAR(32),
    internal SMALLINT DEFAULT 0,
    prompt TEXT,
    selection TEXT,
    response TEXT,
    prompt_tokens INT,
    completion_tokens INT,
    total_tokens INT,
    model VARCHAR(64),
    provider VARCHAR(32),
    started_at TIMESTAMP DEFAULT NOW(),
    finished_at TIMESTAMP,
    status VARCHAR(16)
);
CREATE INDEX idx_ailog_sub_started ON ai_call_log(submission_id, started_at);

CREATE TABLE copy_paste_log (
    id BIGSERIAL PRIMARY KEY,
    submission_id BIGINT NOT NULL,
    action VARCHAR(8),
    token VARCHAR(64),
    source_type VARCHAR(16),
    source_ref_id VARCHAR(64),
    size INT,
    text_sample VARCHAR(500),
    fallback VARCHAR(16),
    ts TIMESTAMP DEFAULT NOW()
);
CREATE INDEX idx_cplog_sub_ts ON copy_paste_log(submission_id, ts);

CREATE TABLE source_link (
    id BIGSERIAL PRIMARY KEY,
    submission_id BIGINT NOT NULL,
    start_pos INT NOT NULL,
    end_pos INT NOT NULL,
    length INT,
    source_type VARCHAR(16),
    source_ref_id VARCHAR(64),
    state VARCHAR(16) DEFAULT 'ACTIVE',
    unsourced SMALLINT DEFAULT 0,
    created_at TIMESTAMP DEFAULT NOW(),
    updated_at TIMESTAMP DEFAULT NOW()
);
CREATE INDEX idx_src_sub_start ON source_link(submission_id, start_pos);

CREATE TABLE risk_segment (
    id BIGSERIAL PRIMARY KEY,
    submission_id BIGINT NOT NULL,
    start_pos INT,
    end_pos INT,
    excerpt_text TEXT,
    created_at TIMESTAMP DEFAULT NOW()
);

CREATE TABLE risk_tag (
    id BIGSERIAL PRIMARY KEY,
    segment_id BIGINT NOT NULL,
    rule_code VARCHAR(32),
    score NUMERIC(5,4),
    evidence_json TEXT,
    severity VARCHAR(8),
    status VARCHAR(16) DEFAULT 'PENDING',
    teacher_note VARCHAR(500),
    created_at TIMESTAMP DEFAULT NOW(),
    updated_at TIMESTAMP DEFAULT NOW()
);
CREATE INDEX idx_risktag_segment ON risk_tag(segment_id);
CREATE INDEX idx_risktag_status ON risk_tag(status);

CREATE TABLE validation_task (
    id BIGSERIAL PRIMARY KEY,
    submission_id BIGINT NOT NULL,
    segment_id BIGINT,
    type VARCHAR(16),
    origin VARCHAR(16) DEFAULT 'AUTO',
    prompt_text TEXT,
    expected_keywords_json TEXT,
    created_at TIMESTAMP DEFAULT NOW(),
    deadline_at TIMESTAMP,
    status VARCHAR(16) DEFAULT 'PENDING'
);
CREATE INDEX idx_validation_sub ON validation_task(submission_id);

CREATE TABLE validation_answer (
    id BIGSERIAL PRIMARY KEY,
    task_id BIGINT UNIQUE,
    content TEXT,
    similarity_score NUMERIC(5,4),
    keyword_hit NUMERIC(5,4),
    passed SMALLINT,
    flagged SMALLINT,
    reason VARCHAR(500),
    evaluated_at TIMESTAMP,
    created_at TIMESTAMP DEFAULT NOW()
);

CREATE TABLE declaration (
    id BIGSERIAL PRIMARY KEY,
    submission_id BIGINT UNIQUE NOT NULL,
    used_ai SMALLINT,
    scenes_json TEXT,
    estimate_ratio_percent INT,
    notes TEXT,
    created_at TIMESTAMP DEFAULT NOW(),
    updated_at TIMESTAMP DEFAULT NOW()
);

CREATE TABLE reflection (
    id BIGSERIAL PRIMARY KEY,
    submission_id BIGINT UNIQUE NOT NULL,
    answers_json TEXT,
    created_at TIMESTAMP DEFAULT NOW(),
    updated_at TIMESTAMP DEFAULT NOW()
);

CREATE TABLE kb_doc (
    id BIGSERIAL PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    title VARCHAR(255),
    file_path VARCHAR(500),
    mime VARCHAR(64) DEFAULT 'text/plain',
    char_count INT,
    tags_json TEXT,
    created_at TIMESTAMP DEFAULT NOW()
);

CREATE TABLE kb_chunk (
    id BIGSERIAL PRIMARY KEY,
    doc_id BIGINT NOT NULL,
    chunk_no INT,
    text TEXT
);
CREATE INDEX idx_kbchunk_doc ON kb_chunk(doc_id);
-- 生产建议：CREATE INDEX idx_kbchunk_text_gin ON kb_chunk USING gin(to_tsvector('simple', text));

CREATE TABLE prompt_template (
    id BIGSERIAL PRIMARY KEY,
    scene VARCHAR(32),
    version INT DEFAULT 1,
    system_text TEXT,
    user_text TEXT,
    max_words INT DEFAULT 800,
    enabled SMALLINT DEFAULT 1
);

CREATE TABLE review_log (
    id BIGSERIAL PRIMARY KEY,
    submission_id BIGINT NOT NULL,
    teacher_id BIGINT NOT NULL,
    decision VARCHAR(16),
    score NUMERIC(5,2),
    comments TEXT,
    created_at TIMESTAMP DEFAULT NOW()
);
CREATE INDEX idx_reviewlog_sub ON review_log(submission_id);

-- 管理员引导账号由 DataSeeder 在启动时按环境变量决定是否创建，
-- 避免硬编码 BCrypt hash 与不同 JDK 输出差异。

INSERT INTO prompt_template(scene, system_text, user_text, max_words) VALUES
 ('OUTLINE','你是学术写作教练。请仅基于用户提供的题目与要点，产出不超过 3 级的写作提纲；不要编造文献与人物。','题目：{title} 要求：{requirements} 参考关键词：{keywords}', 800),
 ('STRUCT','你是学术写作教练，请给出结构建议与段落分工。','{prompt}', 600),
 ('POLISH','对选中文本进行语言润色；不改变论点与证据；不添加新的事实性内容；保持原作者语气。','{selection}', 800),
 ('REWRITE','以不改变原意为前提重写以下段落，表达更清晰；不新增事实；保留原有引用。','{selection}', 800),
 ('SUMMARY','你是学术助理，请对用户所选或所提供内容做客观摘要。','{selection}', 400),
 ('VALIDATION_GEN','你为教师生成用于验证学生理解的追问任务。','{segment}', 300),
 ('STYLE_JUDGE','请判断两段文本风格差异（0-1 分）并给出简短理由。','A:{a}\nB:{b}', 200);
