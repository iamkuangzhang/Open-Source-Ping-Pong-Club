ALTER TABLE notifications
  ADD COLUMN related_type VARCHAR(32),
  ADD COLUMN related_id UUID;

ALTER TABLE community_posts
  ADD COLUMN minimum_rating INTEGER,
  ADD COLUMN maximum_rating INTEGER,
  ADD CONSTRAINT chk_play_rating_range CHECK (
    (minimum_rating IS NULL OR minimum_rating >= 400)
    AND (maximum_rating IS NULL OR maximum_rating >= 400)
    AND (minimum_rating IS NULL OR maximum_rating IS NULL OR minimum_rating <= maximum_rating)
  );
