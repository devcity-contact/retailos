-- ShedLock's lock table (CORE-13): one row per scheduled job, held by the instance running it.
-- Created on start until Flyway does it (DB-01 moves it to a migration). Times come from the
-- database's clock (usingDbTime), so instances with drifting clocks still agree.
create table if not exists shedlock (
    name varchar(64) primary key,
    lock_until timestamptz not null,
    locked_at timestamptz not null,
    locked_by varchar(255) not null
);
