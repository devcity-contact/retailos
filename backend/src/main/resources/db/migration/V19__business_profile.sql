-- The business profile (BIZ-02, ../Doc/endpoints.html): the business's registered address and phone
-- number, on its tax documents; each branch keeps its own for receipts (V15). Expand-only (INV-13).
alter table tenant add column address text;
alter table tenant add column phone text;
