INSERT INTO fashion.products (code, name, category, product_type, price, in_stock)
SELECT code, name, product_type, product_type, price_vnd, in_stock
FROM (VALUES
    ('SHIRT-001', 'Áo sơ mi mẫu 1', 'shirt', 180000, true),
    ('SHIRT-002', 'Áo sơ mi mẫu 2', 'shirt', 180000, true),
    ('SHIRT-003', 'Áo sơ mi mẫu 3', 'shirt', 190000, true),
    ('SHIRT-004', 'Áo sơ mi mẫu 4', 'shirt', 190000, true),
    ('SHIRT-005', 'Áo sơ mi mẫu 5', 'shirt', 200000, true),
    ('SHIRT-006', 'Áo sơ mi mẫu 6', 'shirt', 200000, true),
    ('SHIRT-007', 'Áo sơ mi mẫu 7', 'shirt', 210000, true),
    ('SHIRT-008', 'Áo sơ mi mẫu 8', 'shirt', 210000, true),
    ('SHIRT-009', 'Áo sơ mi mẫu 9', 'shirt', 220000, true),
    ('SHIRT-010', 'Áo sơ mi mẫu 10', 'shirt', 220000, true),
    ('SHIRT-011', 'Áo sơ mi mẫu 11', 'shirt', 230000, true),
    ('SHIRT-012', 'Áo sơ mi mẫu 12', 'shirt', 230000, true),
    ('SHIRT-013', 'Áo sơ mi mẫu 13', 'shirt', 240000, true),
    ('SHIRT-014', 'Áo sơ mi mẫu 14', 'shirt', 240000, true),
    ('SHIRT-015', 'Áo sơ mi mẫu 15', 'shirt', 250000, true),
    ('SHIRT-016', 'Áo sơ mi mẫu 16', 'shirt', 250000, true),
    ('SHIRT-017', 'Áo sơ mi mẫu 17', 'shirt', 260000, true),
    ('SHIRT-018', 'Áo sơ mi mẫu 18', 'shirt', 260000, true),
    ('SHIRT-019', 'Áo sơ mi mẫu 19', 'shirt', 270000, true),
    ('SHIRT-020', 'Áo sơ mi mẫu 20', 'shirt', 300000, true),
    ('SHIRT-021', 'Áo sơ mi xanh', 'shirt', 150000, false),
    ('SHIRT-022', 'Áo sơ mi caro', 'shirt', 300000, false),
    ('SHIRT-023', 'Áo sơ mi vải linen', 'shirt', 300001, true),
    ('SHOES-001', 'Giày vải trắng', 'shoes', 220000, false),
    ('PANTS-001', 'Quần ống suông', 'pants', 270000, true)
) AS sample(code, name, product_type, price_vnd, in_stock)
ON CONFLICT (code) DO NOTHING;
