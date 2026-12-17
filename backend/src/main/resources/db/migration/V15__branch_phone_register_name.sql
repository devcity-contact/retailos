-- Branches and registers as the admin app manages them (DEVC-01, screen A-81): a branch's phone,
-- printed on receipts with its address, and a register's name ("Front till"), shown beside its code.
-- A register is active until it is archived (archived_at); its code, like a branch's, never changes
-- because it is part of every receipt number (INV-06).
alter table branch add column phone text;
alter table register add column name text;
