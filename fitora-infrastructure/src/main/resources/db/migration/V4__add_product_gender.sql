-- fitora-infrastructure/src/main/resources/db/migration/V4__add_product_gender.sql
ALTER TABLE fashion.products
    ADD COLUMN gender VARCHAR(16) NOT NULL DEFAULT 'UNISEX'
    CHECK (gender IN ('FEMALE', 'MALE', 'UNISEX'));

CREATE INDEX idx_products_gender ON fashion.products (gender);