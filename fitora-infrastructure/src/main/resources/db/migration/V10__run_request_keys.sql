CREATE TABLE agent.run_requests (
    user_id UUID NOT NULL REFERENCES agent.users(id) ON DELETE CASCADE,
    request_id UUID NOT NULL,
    request_hash CHAR(64) NOT NULL,
    run_id UUID NOT NULL UNIQUE REFERENCES agent.runs(id) ON DELETE CASCADE,
    PRIMARY KEY (user_id, request_id)
);
