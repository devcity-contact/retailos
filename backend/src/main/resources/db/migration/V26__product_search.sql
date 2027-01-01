-- CATL-10: finding products quickly in a shop with 50,000 of them (A-20, GET /api/v1/products).
-- Expand-only (INV-13): new indexes, nothing else changes.
--
-- Every product query runs under row-level security (INV-01), whose tenant_id = <the shop> check is
-- leakproof and so can lead an index. Searching by part of a name (ilike '%text%') can't use a
-- pg_trgm index here: ilike isn't leakproof, and PostgreSQL never evaluates a non-leakproof
-- condition before the row-level security check, so it can't be an index condition. A search
-- therefore reads the shop's own rows, through an index that starts with tenant_id, and never the
-- other shops'. At 50,000 products that is well under 100 ms (ProductSearchAtScaleIT).

-- The list in name order, one page at a time (keyset paging on name, id), and the shop's rows for a
-- search. A barcode is found by the unique (tenant_id, code) index from V2, an SKU code by
-- unique (tenant_id, sku_code).
create index product_by_name on product (tenant_id, name, id);
-- The brand filter.
create index product_by_brand on product (tenant_id, brand_id);
