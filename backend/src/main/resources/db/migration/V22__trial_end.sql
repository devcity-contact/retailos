-- BIZ-07: a shop's trial ends 30 days after it signed up, by its own date. Sign-up sets paid_until
-- from now on; this gives the shops already on trial theirs. Data only: the schema is unchanged.
update tenant
   set paid_until = (created_at at time zone timezone)::date + 30
 where status = 'TRIAL'
   and paid_until is null;
