-- A submission is the durable analysis queue entry. Claims survive executor/process failure.
ALTER TABLE submission ADD COLUMN row_version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE submission ADD COLUMN analyze_run_id VARCHAR(36);
ALTER TABLE submission ADD COLUMN analyze_started_at TIMESTAMP;
ALTER TABLE submission ADD COLUMN analyze_heartbeat_at TIMESTAMP;
ALTER TABLE submission ADD COLUMN analyze_stage VARCHAR(32);
CREATE INDEX idx_submission_analysis_recovery ON submission(analyze_status, analyze_heartbeat_at);
