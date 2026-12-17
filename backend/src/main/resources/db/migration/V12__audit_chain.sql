-- The audit log's hash chain (AUDT-02, INV-09, security.html#audit): each shop's entries form one
-- chain, every entry's hash covering the one before, so a changed or removed entry shows.
--
--   hash = SHA-256(prev_hash || UTF-8 of tenant_id|seq|occurred_at|actor_id|action|entity_id|after)
--
-- prev_hash is the previous entry's hash, nothing for a shop's first; occurred_at is UTC to the
-- microsecond (2026-12-17T09:30:00.000000Z); an absent actor, entity or after is empty; after is
-- the jsonb text PostgreSQL stores, so the hash is made, and checked later (AUDT-05), on exactly
-- what the table holds. The fields before after can't hold a "|": after, last, may.

create function audit_entry_hash(prev bytea, tenant uuid, seq bigint, occurred timestamptz,
                                 actor uuid, action text, entity_id uuid, after jsonb)
    returns bytea
    language sql
    stable
    set search_path = pg_catalog, public
as $$
    select sha256(coalesce(prev, ''::bytea) || convert_to(concat_ws('|',
        tenant::text,
        seq::text,
        to_char(occurred at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'),
        coalesce(actor::text, ''),
        action,
        coalesce(entity_id::text, ''),
        coalesce(after::text, '')), 'UTF8'))
$$;

-- Fills prev_hash and hash as an entry is added. The writer (AuditWriter) takes the same lock
-- before its insert, so seq is drawn inside it and a shop's seq order is its chain order; taking
-- it here too keeps any other insert in line with the writer's.
create function audit_log_chain() returns trigger
    language plpgsql
    set search_path = pg_catalog, public
as $$
begin
    perform pg_advisory_xact_lock(hashtextextended('audit_log:' || new.tenant_id::text, 0));
    select l.hash into new.prev_hash
      from audit_log l
     where l.tenant_id = new.tenant_id
     order by l.seq desc
     limit 1;
    new.hash := audit_entry_hash(new.prev_hash, new.tenant_id, new.seq, new.occurred_at,
                                 new.actor_id, new.action, new.entity_id, new.after);
    return new;
end
$$;

create trigger audit_log_chain
    before insert on audit_log
    for each row execute function audit_log_chain();

-- A shop's latest entry, found at once however long its chain.
create index audit_log_chain on audit_log (tenant_id, seq);
