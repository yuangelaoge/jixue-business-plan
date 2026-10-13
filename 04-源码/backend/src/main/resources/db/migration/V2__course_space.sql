ALTER TABLE kb_doc ADD COLUMN IF NOT EXISTS course_id BIGINT;
CREATE INDEX IF NOT EXISTS idx_kb_doc_course_id ON kb_doc(course_id);
