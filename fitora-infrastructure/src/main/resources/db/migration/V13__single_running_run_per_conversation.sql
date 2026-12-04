-- Multi-instance safety: one RUNNING run per conversation, enforced by the database.
-- Runs left RUNNING at migration time are stale (the application restarts after migrating).
UPDATE agent.runs
SET status = 'INTERRUPTED', error_code = 'APPLICATION_INTERRUPTED', finished_at = now()
WHERE status = 'RUNNING';

ALTER TABLE agent.runs ADD COLUMN instance_id VARCHAR(100);

CREATE UNIQUE INDEX uq_runs_one_running ON agent.runs (conversation_id) WHERE status = 'RUNNING';
