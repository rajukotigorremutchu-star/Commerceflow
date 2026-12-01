-- Made-up demo data. Safe to re-run: existing products and stock are left alone.
INSERT INTO products (sku, name, description, price_cents) VALUES
    ('KB-001', 'Mechanical Keyboard', 'Hot-swappable 75% keyboard', 8900),
    ('MS-001', 'Wireless Mouse', 'Ergonomic mouse with USB-C charging', 4900),
    ('HD-001', 'Headphones', 'Over-ear, noise cancelling', 19900),
    ('LE-001', 'Limited Edition Print', 'Low stock on purpose, for concurrency demos', 2500)
ON CONFLICT (sku) DO NOTHING;

INSERT INTO inventory (product_id, available)
SELECT id, CASE sku WHEN 'LE-001' THEN 5 ELSE 100 END
FROM products WHERE sku IN ('KB-001', 'MS-001', 'HD-001', 'LE-001')
ON CONFLICT (product_id) DO NOTHING;
