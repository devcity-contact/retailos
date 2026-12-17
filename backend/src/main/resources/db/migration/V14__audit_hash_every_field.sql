-- The audit hash covers every field of an entry (AUDT-02, INV-09, security.html#audit). V12's
-- formula left out before, reason, approver_id, device_id and entity, so a change to only those (who
-- approved an override, the reason given) passed the nightly check (AUDT-05). Now:
--
--   hash = SHA-256(prev_hash || UTF-8 of the jsonb array
--            [tenant_id, seq, occurred_at, actor_id, approver_id, device_id,
--             action, entity, entity_id, before, after, reason])
--
-- prev_hash is the previous entry's hash, nothing for a shop's first; occurred_at is UTC to the
-- microsecond (2026-12-17T09:30:00.000000Z); an absent field is JSON null; before and after are the
-- jsonb the table stores. JSON quotes and escapes every value, so no field can run into the next
-- the way "|" in a reason could in V12's text.
--
-- V12's eight-argument audit_entry_hash stays, unused, so the previous release still runs
-- (INV-13); a later contract migration drops it.

create function audit_entry_hash(prev bytea, tenant uuid, seq bigint, occurred timestamptz,
                                 actor uuid, approver uuid, device uuid, action text, entity text,
                                 entity_id uuid, before jsonb, after jsonb, reason text)
    returns bytea
    language sql
    stable
    set search_path = pg_catalog, public
as $$
    select sha256(coalesce(prev, ''::bytea) || convert_to(jsonb_build_array(
        tenant,
        seq,
        to_char(occurred at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'),
        actor,
        approver,
        device,
        action,
        entity,
        entity_id,
        before,
        after,
        reason)::text, 'UTF8'))
$$;

create or replace function audit_log_chain() returns trigger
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
                                 new.actor_id, new.approver_id, new.device_id, new.action,
                                 new.entity, new.entity_id, new.before, new.after, new.reason);
    return new;
end
$$;

-- Entries already stored (development databases; no shop has live data yet) are chained again with
-- the new formula, shop by shop in chain order, so they still verify. The migration's owner login
-- reads every shop (V11 relies on the same).
do $$
declare
    entry   record;
    shop    uuid;
    prev    bytea;
begin
    for entry in select * from audit_log order by tenant_id, seq
    loop
        if shop is distinct from entry.tenant_id then
            shop := entry.tenant_id;
            prev := null;
        end if;
        update audit_log
           set prev_hash = prev,
               hash = audit_entry_hash(prev, entry.tenant_id, entry.seq, entry.occurred_at,
                                       entry.actor_id, entry.approver_id, entry.device_id,
                                       entry.action, entry.entity, entry.entity_id,
                                       entry.before, entry.after, entry.reason)
         where tenant_id = entry.tenant_id and seq = entry.seq and created_at = entry.created_at
        returning hash into prev;
    end loop;
end
$$;
