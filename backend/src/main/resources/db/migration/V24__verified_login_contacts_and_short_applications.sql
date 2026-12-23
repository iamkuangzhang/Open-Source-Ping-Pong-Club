ALTER TABLE users ADD COLUMN login_phone varchar(16),
                  ADD COLUMN login_email varchar(254),
                  ADD CONSTRAINT users_login_phone_unique UNIQUE (login_phone),
                  ADD CONSTRAINT users_login_email_unique UNIQUE (login_email);

-- Keep existing nicknames (even historic duplicates), but reserve every normalized
-- name so a new registration or rename cannot add another duplicate.
CREATE TABLE nickname_reservations (
    nickname_key text PRIMARY KEY,
    holders integer NOT NULL CHECK (holders > 0)
);
INSERT INTO nickname_reservations(nickname_key, holders)
SELECT lower(btrim(nickname)), count(*) FROM user_profiles GROUP BY lower(btrim(nickname));

CREATE FUNCTION maintain_nickname_reservation() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    old_key text;
    new_key text;
    previous_holders integer;
BEGIN
    IF TG_OP <> 'INSERT' THEN old_key := lower(btrim(OLD.nickname)); END IF;
    IF TG_OP <> 'DELETE' THEN new_key := lower(btrim(NEW.nickname)); END IF;
    IF old_key IS DISTINCT FROM new_key THEN
        IF new_key IS NOT NULL THEN
            INSERT INTO nickname_reservations(nickname_key, holders) VALUES (new_key, 1);
        END IF;
        IF old_key IS NOT NULL THEN
            SELECT holders INTO previous_holders FROM nickname_reservations
              WHERE nickname_key = old_key FOR UPDATE;
            IF previous_holders = 1 THEN
                DELETE FROM nickname_reservations WHERE nickname_key = old_key;
            ELSE
                UPDATE nickname_reservations SET holders = holders - 1 WHERE nickname_key = old_key;
            END IF;
        END IF;
    END IF;
    IF TG_OP = 'DELETE' THEN RETURN OLD; END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER user_profile_nickname_reservation
BEFORE INSERT OR UPDATE OF nickname OR DELETE ON user_profiles
FOR EACH ROW EXECUTE FUNCTION maintain_nickname_reservation();

ALTER TABLE membership_applications ALTER COLUMN student_number DROP NOT NULL,
                                   ALTER COLUMN college DROP NOT NULL,
                                   ALTER COLUMN major DROP NOT NULL,
                                   ALTER COLUMN grade DROP NOT NULL,
                                   ALTER COLUMN phone DROP NOT NULL;
-- Historic new-organization applications had no name, so keep them readable.
ALTER TABLE org_join_requests ADD COLUMN real_name varchar(40);
