-- ADR 0018: users and opaque sessions. Login only; Garmin data stays single-tenant (no user_id elsewhere, ADR 0019 later).
-- Tokens are never stored: only their SHA-256 (lowercase hex).
CREATE TABLE app_user (
  id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  username      text NOT NULL UNIQUE CHECK (username = lower(username) AND username ~ '^[a-z0-9._-]{3,40}$'),
  password_hash text NOT NULL,
  role          text NOT NULL CHECK (role IN ('ADMIN', 'USER')),
  created_at    timestamptz NOT NULL,
  disabled_at   timestamptz);

CREATE TABLE auth_session (
  id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id       bigint NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
  token_sha256  text NOT NULL UNIQUE CHECK (token_sha256 ~ '^[0-9a-f]{64}$'),
  client        text NOT NULL CHECK (client IN ('WEB', 'APP')),
  label         text CHECK (char_length(label) <= 60),
  created_at    timestamptz NOT NULL,
  last_used_at  timestamptz NOT NULL,
  expires_at    timestamptz NOT NULL);

CREATE INDEX auth_session_user_id ON auth_session (user_id);
CREATE INDEX auth_session_expires_at ON auth_session (expires_at);
