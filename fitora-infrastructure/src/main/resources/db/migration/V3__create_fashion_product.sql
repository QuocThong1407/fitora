CREATE TABLE fashion.product (
    code         varchar(64) PRIMARY KEY,
    name         varchar(200) NOT NULL,
    product_type varchar(40) NOT NULL,
    price_vnd    integer NOT NULL,
    in_stock     boolean NOT NULL,
    CONSTRAINT product_code_format CHECK (code ~ '^[A-Z0-9]+(-[A-Z0-9]+)*$'),
    CONSTRAINT product_name_nonblank CHECK (name ~ '[^[:space:]]'),
    CONSTRAINT product_type_format CHECK (product_type ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    CONSTRAINT product_price_nonnegative CHECK (price_vnd >= 0)
);

CREATE INDEX product_catalog_order_idx
    ON fashion.product (in_stock DESC, price_vnd ASC, code ASC);
