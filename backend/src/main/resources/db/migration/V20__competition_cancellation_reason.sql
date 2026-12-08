ALTER TABLE competitions ADD COLUMN cancel_reason VARCHAR(500);
CREATE INDEX idx_competition_registration_deadline
  ON competitions(registration_end, id) WHERE status='REGISTRATION';
