-- SKUs (CATL-04, ../Doc/data-dictionary.html#t-sku): expand only (INV-13).
--   sku.sold_by_weight: the register weighs it, or reads its weight from a scale barcode (F-704);
--   its base unit is counted in decimals, such as Kilogram. Register N-1 ignores it.
alter table sku
    add column sold_by_weight boolean not null default false;
