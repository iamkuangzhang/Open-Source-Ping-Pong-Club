CREATE TABLE market_images (
  id UUID PRIMARY KEY,
  owner_user_id UUID NOT NULL REFERENCES users(id),
  media_type VARCHAR(30) NOT NULL CHECK (media_type IN ('image/jpeg','image/png','image/webp')),
  content BYTEA NOT NULL CHECK (octet_length(content) BETWEEN 12 AND 4194304),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_market_images_owner_created ON market_images(owner_user_id,created_at DESC);
ALTER TABLE community_posts ADD COLUMN market_image_id UUID REFERENCES market_images(id);
CREATE UNIQUE INDEX uq_community_market_image ON community_posts(market_image_id) WHERE market_image_id IS NOT NULL;
