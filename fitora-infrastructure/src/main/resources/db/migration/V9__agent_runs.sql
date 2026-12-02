CREATE TABLE agent.runs (
    id UUID PRIMARY KEY,
    conversation_id UUID NOT NULL REFERENCES agent.conversations(id) ON DELETE CASCADE,
    status VARCHAR(20) NOT NULL CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED', 'INTERRUPTED')),
    agent_name VARCHAR(100),
    error_code VARCHAR(50),
    started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    finished_at TIMESTAMPTZ,
    CHECK ((status = 'RUNNING' AND finished_at IS NULL) OR (status <> 'RUNNING' AND finished_at IS NOT NULL))
);
CREATE INDEX idx_runs_conversation ON agent.runs(conversation_id, started_at DESC);
