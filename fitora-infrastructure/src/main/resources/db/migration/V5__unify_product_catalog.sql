-- Existing products can lack catalog metadata. NULL keeps unknown stock distinct
-- from in-stock and out-of-stock until the data is explicitly supplied.
ALTER TABLE fashion.products
    ADD COLUMN code varchar(64),
    ADD COLUMN product_type varchar(40),
    ADD COLUMN in_stock boolean;

UPDATE fashion.products
SET code = 'P-' || upper(replace(id::text, '-', '')),
    product_type = CASE category
        WHEN 'Áo sơ mi' THEN 'shirt'
        WHEN 'Áo thun' THEN 't-shirt'
        WHEN 'Áo khoác' THEN 'jacket'
        WHEN 'Chân váy' THEN 'skirt'
        WHEN 'Đầm' THEN 'dress'
        WHEN 'Quần jeans' THEN 'jeans'
        WHEN 'Quần tây/kaki' THEN 'trousers'
        WHEN 'Quần short' THEN 'shorts'
        ELSE CASE WHEN category ~ '^[a-z0-9]+(-[a-z0-9]+)*$'
                        AND char_length(category) <= 40 THEN category END
    END;

ALTER TABLE fashion.products
    ADD CONSTRAINT products_code_unique UNIQUE (code),
    ADD CONSTRAINT products_code_format CHECK (code ~ '^[A-Z0-9]+(-[A-Z0-9]+)*$'),
    ADD CONSTRAINT products_type_format CHECK (product_type ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    ADD CONSTRAINT products_catalog_valid CHECK (
        in_stock IS NULL OR (
            code IS NOT NULL AND product_type IS NOT NULL
            AND char_length(name) <= 200 AND name ~ '[^[:space:]]'
            AND price = trunc(price) AND price <= 2147483647
        )
    ) NOT VALID;

-- Keep each legacy row and its public code. Unique-code collisions abort the
-- transaction rather than silently overwriting or merging products.
INSERT INTO fashion.products (code, name, category, product_type, price, in_stock)
SELECT code, name, product_type, product_type, price_vnd, in_stock
FROM fashion.product;

CREATE INDEX products_catalog_order_idx
    ON fashion.products (in_stock DESC, price ASC, code ASC)
    WHERE in_stock IS NOT NULL;

DROP TABLE fashion.product;
