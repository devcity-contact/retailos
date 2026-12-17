-- What a register reports in its heartbeat (DEVC-07), for the device list (DEVC-08) and the support
-- console: outbox items it stopped retrying, free disk space, its last successful pull and push,
-- and how far its clock is from the server's. A printer status left empty means it has no printer.
-- Heartbeats are kept 7 days (DeviceHeartbeatCleanupJob); at is the server's time of receipt.
alter table device_heartbeat add column blocked_items int check (blocked_items >= 0);
alter table device_heartbeat add column free_disk_mb bigint check (free_disk_mb >= 0);
alter table device_heartbeat add column last_pull_at timestamptz;
alter table device_heartbeat add column last_push_at timestamptz;
alter table device_heartbeat add column clock_skew_ms bigint;
