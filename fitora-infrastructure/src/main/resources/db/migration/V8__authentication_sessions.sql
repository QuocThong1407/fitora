-- Fail rather than silently merge existing accounts if their emails differ only by case.
CREATE UNIQUE INDEX users_email_case_insensitive_unique ON agent.users (lower(email));

CREATE TABLE agent.auth_sessions (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES agent.users(id) ON DELETE CASCADE,
    refresh_token_hash CHAR(64) NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX auth_sessions_user_id ON agent.auth_sessions(user_id);
