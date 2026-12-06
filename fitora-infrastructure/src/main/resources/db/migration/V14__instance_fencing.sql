CREATE TABLE agent.instance_ownership (
    instance_id VARCHAR(100) PRIMARY KEY,
    generation BIGINT NOT NULL CHECK (generation > 0)
);
