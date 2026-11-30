-- fitora-infrastructure/src/main/resources/db/migration/V2__core_schema.sql
CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE agent.users (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email         VARCHAR(255) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    display_name  VARCHAR(100),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE agent.conversations (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID NOT NULL REFERENCES agent.users (id) ON DELETE CASCADE,
    title      VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_conversations_user_id ON agent.conversations (user_id);

CREATE TABLE agent.messages (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    conversation_id UUID NOT NULL REFERENCES agent.conversations (id) ON DELETE CASCADE,
    role            VARCHAR(16) NOT NULL CHECK (role IN ('USER', 'ASSISTANT', 'SYSTEM')),
    content         TEXT NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_messages_conversation_created ON agent.messages (conversation_id, created_at);

CREATE TABLE fashion.user_profiles (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id          UUID NOT NULL UNIQUE REFERENCES agent.users (id) ON DELETE CASCADE,
    height_cm        NUMERIC(5, 1),
    weight_kg        NUMERIC(5, 1),
    bust_cm          NUMERIC(5, 1),
    waist_cm         NUMERIC(5, 1),
    hip_cm           NUMERIC(5, 1),
    style_preference TEXT,
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE fashion.products (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name        VARCHAR(255) NOT NULL,
    category    VARCHAR(100) NOT NULL,
    description TEXT,
    style_tags  TEXT[] NOT NULL DEFAULT '{}',
    price       NUMERIC(12, 2) NOT NULL CHECK (price >= 0),
    size_chart  JSONB,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_products_category ON fashion.products (category);

CREATE TABLE fashion.product_embeddings (
    product_id UUID PRIMARY KEY REFERENCES fashion.products (id) ON DELETE CASCADE,
    embedding  public.vector(768) NOT NULL
);
CREATE INDEX idx_product_embeddings_hnsw
    ON fashion.product_embeddings USING hnsw (embedding public.vector_cosine_ops);