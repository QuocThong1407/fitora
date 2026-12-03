-- fitora-infrastructure/src/main/resources/db/migration/V12__add_multimodal_product_embeddings.sql
-- Embedding của gemini-embedding-2 (768 chiều) cho Visual Search: ảnh và text cùng một không gian.
-- Bảng product_embeddings cũ (model text) giữ nguyên cho Stylist và Fit Advisor.
CREATE TABLE fashion.product_embeddings_mm (
    product_id uuid PRIMARY KEY REFERENCES fashion.products (id) ON DELETE CASCADE,
    embedding  public.vector(768) NOT NULL
);

CREATE INDEX idx_product_embeddings_mm_hnsw
    ON fashion.product_embeddings_mm USING hnsw (embedding public.vector_cosine_ops);