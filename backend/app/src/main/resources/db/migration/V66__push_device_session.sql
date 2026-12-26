-- ADR 0050 P5: a device of the iPhone app ends with its login. push_subscription gets a nullable session_id (null = a browser device, or a
-- row from before this migration, or a server without logins). The foreign key is composite so a row can never point at another person's
-- session; deleting the session (sign out, "overal uitloggen", an admin's reset, a new password) deletes the device. A session that only expires is deleted at somebody's next login (not by a
-- daily clean-up); until then the device is left out of every read by its expiry time.
-- Only adds: nothing is changed or removed.
ALTER TABLE auth_session ADD CONSTRAINT auth_session_user_id_id_key UNIQUE (user_id, id);

ALTER TABLE push_subscription ADD COLUMN session_id bigint NULL;

ALTER TABLE push_subscription ADD CONSTRAINT push_subscription_session_fk
    FOREIGN KEY (user_id, session_id) REFERENCES auth_session (user_id, id) ON DELETE CASCADE;

CREATE INDEX push_subscription_session_idx ON push_subscription (user_id, session_id);
