-- ADR 0025 A10.6(d): which opening a coach message is ('CHECKIN' = the check-in opening), so that a second check-in opening is
-- not made while the last message is today's one and the person has not answered. NULL for every other message.
ALTER TABLE coach_message ADD COLUMN opening text NULL;
