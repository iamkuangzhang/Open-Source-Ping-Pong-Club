ALTER TABLE users ADD COLUMN login_phone_verified boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT login_phone_verification_requires_phone CHECK (NOT login_phone_verified OR login_phone IS NOT NULL);

-- V24 only saved login phones after verifying a registration or binding code.
UPDATE users SET login_phone_verified = true WHERE login_phone IS NOT NULL;
