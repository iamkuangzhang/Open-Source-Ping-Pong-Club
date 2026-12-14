CREATE TABLE user_avatars (
    user_id UUID PRIMARY KEY REFERENCES user_profiles(user_id) ON DELETE CASCADE,
    id UUID NOT NULL UNIQUE,
    media_type VARCHAR(16) NOT NULL CHECK (media_type IN ('image/jpeg', 'image/png', 'image/webp')),
    content BYTEA NOT NULL CHECK (octet_length(content) BETWEEN 12 AND 3145728)
);
