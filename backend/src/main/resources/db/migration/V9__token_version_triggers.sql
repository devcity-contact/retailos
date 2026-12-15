-- Token versions (AUTN-12, security.html#tokens): every access token carries the person's
-- app_user.token_version as "ver", and a token with an older one is refused. The database raises it
-- itself whenever what a token says about the person changes, so no code path can forget:
--   * their roles: a user_role row added, changed or removed;
--   * a role's permissions: a role_permission row added, changed or removed, for everyone with it;
--   * a role archived or brought back, for everyone with it;
--   * the person turned off or archived.
-- A password change doesn't raise it here: sign-in re-hashes old passwords in the transaction that
-- reads the version (AUTN-07). Password reset (AUTN-14) raises it itself.
-- The triggers run as whoever changes the row, under row-level security like any other write.

create function bump_token_version(tenant uuid, person uuid) returns void
    language sql
    set search_path = pg_catalog, public
as $$
    update app_user set token_version = token_version + 1 where tenant_id = tenant and id = person;
$$;

create function bump_token_version_for_role(tenant uuid, role uuid) returns void
    language sql
    set search_path = pg_catalog, public
as $$
    update app_user u set token_version = u.token_version + 1
     where u.tenant_id = tenant
       and u.id in (select ur.user_id from user_role ur where ur.tenant_id = tenant and ur.role_id = role);
$$;

create function user_role_changed() returns trigger
    language plpgsql
    set search_path = pg_catalog, public
as $$
begin
    if tg_op in ('UPDATE', 'DELETE') then
        perform bump_token_version(old.tenant_id, old.user_id);
    end if;
    if tg_op in ('INSERT', 'UPDATE') and (tg_op = 'INSERT' or new.user_id <> old.user_id) then
        perform bump_token_version(new.tenant_id, new.user_id);
    end if;
    return null;
end
$$;

create trigger user_role_changed
    after insert or update or delete on user_role
    for each row execute function user_role_changed();

create function role_permission_changed() returns trigger
    language plpgsql
    set search_path = pg_catalog, public
as $$
begin
    if tg_op in ('UPDATE', 'DELETE') then
        perform bump_token_version_for_role(old.tenant_id, old.role_id);
    end if;
    if tg_op = 'INSERT' or (tg_op = 'UPDATE' and new.role_id <> old.role_id) then
        perform bump_token_version_for_role(new.tenant_id, new.role_id);
    end if;
    return null;
end
$$;

create trigger role_permission_changed
    after insert or update or delete on role_permission
    for each row execute function role_permission_changed();

create function role_archived_changed() returns trigger
    language plpgsql
    set search_path = pg_catalog, public
as $$
begin
    perform bump_token_version_for_role(new.tenant_id, new.id);
    return null;
end
$$;

create trigger role_archived_changed
    after update of archived_at on role
    for each row when (old.archived_at is distinct from new.archived_at)
    execute function role_archived_changed();

create function app_user_access_changed() returns trigger
    language plpgsql
    set search_path = pg_catalog, public
as $$
begin
    if (old.active and not new.active)
       or (old.archived_at is null and new.archived_at is not null) then
        new.token_version := old.token_version + 1;
    end if;
    return new;
end
$$;

create trigger app_user_access_changed
    before update of active, archived_at on app_user
    for each row execute function app_user_access_changed();

revoke execute on function bump_token_version(uuid, uuid) from public;
revoke execute on function bump_token_version_for_role(uuid, uuid) from public;
grant execute on function bump_token_version(uuid, uuid) to retailos_app;
grant execute on function bump_token_version_for_role(uuid, uuid) to retailos_app;
