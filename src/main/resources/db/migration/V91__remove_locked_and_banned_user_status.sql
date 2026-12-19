UPDATE security.users
SET user_status = 'DISABLED'
WHERE user_status IN ('LOCKED', 'BANNED');

ALTER TABLE security.users
    DROP CONSTRAINT IF EXISTS ck_user_status;

ALTER TABLE security.users
    ADD CONSTRAINT ck_user_status CHECK (user_status IN ('PENDING', 'ACTIVE', 'DISABLED'));
