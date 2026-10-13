-- REOPEN_UNDER_REVIEW is 18 characters; production V1 used VARCHAR(16).
-- Keep historical action codes intact while allowing all supported review actions.
ALTER TABLE review_log ALTER COLUMN decision TYPE VARCHAR(32);
