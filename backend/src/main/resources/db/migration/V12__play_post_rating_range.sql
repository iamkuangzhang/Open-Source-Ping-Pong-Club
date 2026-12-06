ALTER TABLE community_posts
  ADD COLUMN min_rating INTEGER,
  ADD COLUMN max_rating INTEGER;

ALTER TABLE community_posts
  ADD CONSTRAINT chk_community_posts_min_rating CHECK (min_rating IS NULL OR min_rating >= 0),
  ADD CONSTRAINT chk_community_posts_max_rating CHECK (max_rating IS NULL OR max_rating >= 0),
  ADD CONSTRAINT chk_community_posts_rating_range CHECK (min_rating IS NULL OR max_rating IS NULL OR min_rating <= max_rating);
