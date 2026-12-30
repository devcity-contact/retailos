-- Product images (CATL-08, ../Doc/data-dictionary.html#t-product): expand only (INV-13).
--   The image itself is in file storage (CATL-07), at tenants/{tenant_id}/products/{id}/{sha256}.png
--   or .jpg; the row says which, so a new image gets a new key and a cached link never shows the
--   old one. All three are empty for a product without an image. Register N-1 ignores them.
alter table product
    add column image_type text,
    add column image_sha256 text,
    add column image_size integer,
    add constraint product_image_type_check
        check (image_type is null or image_type in ('image/png', 'image/jpeg')),
    add constraint product_image_all_or_none_check
        check ((image_type is null) = (image_sha256 is null) and (image_type is null) = (image_size is null));
