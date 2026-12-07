ALTER TABLE forum_reports
  ADD COLUMN appeal_status VARCHAR(20) NOT NULL DEFAULT 'NONE',
  ADD COLUMN appeal_reason VARCHAR(500),
  ADD COLUMN appealed_at TIMESTAMPTZ,
  ADD COLUMN appeal_review_note VARCHAR(500),
  ADD COLUMN appeal_reviewed_at TIMESTAMPTZ;
