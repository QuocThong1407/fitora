ALTER TABLE agent.runs DROP CONSTRAINT runs_status_check;
ALTER TABLE agent.runs ADD CONSTRAINT runs_status_check
    CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED', 'INTERRUPTED', 'TIMED_OUT'));
