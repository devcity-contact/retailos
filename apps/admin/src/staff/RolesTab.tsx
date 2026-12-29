// A-82's roles (ADMA-07): every role against every permission, grouped by area. Built-in roles are
// fixed (AUTZ-02); someone with user.manage in every branch makes and changes custom roles, giving
// only permissions they hold in every branch themselves. Custom roles start at Business (PLAN-001).
import { useTranslation } from "@retailos/i18n";
import {
  Button,
  Dialog,
  DialogClose,
  DialogContent,
  DialogFooter,
  DialogTrigger,
  Form,
  FormError,
  FormSubmit,
  FormTextField,
  useToast,
  useZodForm,
} from "@retailos/ui";
import { useQueryClient } from "@tanstack/react-query";
import { Check, Plus } from "lucide-react";
import { useState } from "react";
import { z } from "zod";
import { useAuth } from "../auth/AuthProvider";
import { holds, type HeldPermission } from "../auth/permissions";
import { keys } from "../onboarding/api";
import { SelectField } from "../onboarding/fields";
import { Card, Note } from "../shell/page";
import {
  AREAS,
  saveRole,
  usePermissions,
  useRoles,
  type PermissionInfo,
  type Role,
  type RolePermission,
} from "./api";

export function RolesTab() {
  const { t, i18n } = useTranslation();
  const { state } = useAuth();
  const held = state.status === "signedIn" ? state.profile.permissions : [];
  const mayEdit = holds(held, "user.manage", "all");
  const roles = useRoles();
  const permissions = usePermissions(i18n.language);
  if (!roles.data || !permissions.data) {
    return (
      <Card title={t("admin.staff.roles")}>
        <Note>
          {t(roles.isError || permissions.isError ? "form.unexpected" : "admin.signIn.loading")}
        </Note>
      </Card>
    );
  }
  const all = permissions.data;
  const list = [...roles.data].sort((a, b) => Number(b.builtIn) - Number(a.builtIn));
  return (
    <Card
      title={t("admin.staff.roles")}
      action={mayEdit && <RoleButton roles={list} permissions={all} held={held} role={null} />}
    >
      <Note>{t("admin.staff.rolesLead")}</Note>
      <div className="overflow-x-auto">
        <table className="w-full min-w-[640px] border-collapse text-sm">
          <thead>
            <tr className="border-b border-divider text-left">
              <th scope="col" className="py-2 pr-4 font-semibold text-fg">
                {t("admin.staff.permission")}
              </th>
              {list.map((role) => (
                <th key={role.id} scope="col" className="px-2 py-2 text-center font-semibold">
                  <span className="flex flex-col items-center gap-1">
                    <span className="text-fg">{role.name}</span>
                    {role.builtIn ? (
                      <span className="text-xs font-normal text-fg-muted">
                        {t("admin.staff.builtIn")}
                      </span>
                    ) : (
                      mayEdit && (
                        <RoleButton roles={list} permissions={all} held={held} role={role} />
                      )
                    )}
                  </span>
                </th>
              ))}
            </tr>
          </thead>
          {AREAS.map((area) => {
            const rows = all.filter((p) => p.area === area);
            if (rows.length === 0) return null;
            return (
              <tbody key={area}>
                <tr>
                  <th
                    scope="colgroup"
                    colSpan={list.length + 1}
                    className="pb-1 pt-4 text-left text-xs font-semibold uppercase tracking-[.06em] text-fg-muted"
                  >
                    {t(`admin.staff.area.${area}`)}
                  </th>
                </tr>
                {rows.map((permission) => (
                  <tr key={permission.key} className="border-b border-divider">
                    <th scope="row" className="py-2 pr-4 text-left font-normal">
                      <span className="block text-fg">{permission.description}</span>
                      <code className="font-mono text-xs text-fg-muted">{permission.key}</code>
                    </th>
                    {list.map((role) => {
                      const has = permission.key && role.permissions?.includes(permission.key);
                      return (
                        <td key={role.id} className="px-2 py-2 text-center">
                          {has ? (
                            <Check
                              size={16}
                              className="inline text-success-text"
                              aria-label={t("admin.staff.yes")}
                            />
                          ) : (
                            <span className="text-fg-muted" aria-label={t("admin.staff.no")}>
                              —
                            </span>
                          )}
                        </td>
                      );
                    })}
                  </tr>
                ))}
              </tbody>
            );
          })}
        </table>
      </div>
      <Note>{t("admin.staff.checkedOnServer")}</Note>
    </Card>
  );
}

/** New role (role null), or Edit on a custom role's column: its name and permission checklist. */
function RoleButton({
  roles,
  permissions,
  held,
  role,
}: {
  roles: Role[];
  permissions: PermissionInfo[];
  held: readonly HeldPermission[];
  role: Role | null;
}) {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const [open, setOpen] = useState(false);
  const [chosen, setChosen] = useState<Set<RolePermission>>(new Set(role?.permissions ?? []));
  const [from, setFrom] = useState("");
  const form = useZodForm(z.object({ name: z.string().trim().min(1).max(60) }), {
    defaultValues: { name: role?.name ?? "" },
  });

  function start() {
    form.reset({ name: role?.name ?? "" });
    setChosen(new Set(role?.permissions ?? []));
    setFrom("");
    setOpen(true);
  }

  function copyFrom(id: string) {
    setFrom(id);
    setChosen(new Set(roles.find((r) => r.id === id)?.permissions ?? []));
  }

  function toggle(permission: RolePermission, on: boolean) {
    const next = new Set(chosen);
    if (on) next.add(permission);
    else next.delete(permission);
    setChosen(next);
  }

  async function submit({ name }: { name: string }) {
    const permissionsInOrder = permissions
      .map((p) => p.key)
      .filter((key): key is RolePermission => key !== undefined && chosen.has(key));
    await saveRole(role, { name, permissions: permissionsInOrder });
    await queryClient.invalidateQueries({ queryKey: keys.roles });
    setOpen(false);
    toast({ title: t(role ? "admin.staff.roleSaved" : "admin.staff.roleAdded", { name }) });
  }

  const title = role ? t("admin.staff.editRole", { name: role.name }) : t("admin.staff.newRole");
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild>
        {role ? (
          <Button variant="ghost" size="sm" onClick={start} aria-label={title}>
            {t("admin.staff.edit")}
          </Button>
        ) : (
          <Button variant="secondary" size="sm" onClick={start}>
            <Plus size={16} aria-hidden />
            {t("admin.staff.newRole")}
          </Button>
        )}
      </DialogTrigger>
      <DialogContent title={title} wide>
        <Form form={form} onSubmit={submit}>
          <div className="grid gap-4 sm:grid-cols-2">
            <FormTextField name="name" label={t("admin.staff.roleName")} maxLength={60} autoFocus />
            {!role && (
              <SelectField label={t("admin.staff.startFrom")} value={from} onChange={copyFrom}>
                <option value="">{t("admin.staff.nothing")}</option>
                {roles.map((r) => (
                  <option key={r.id} value={r.id}>
                    {r.name}
                  </option>
                ))}
              </SelectField>
            )}
          </div>
          <div className="grid gap-x-6 gap-y-4 sm:grid-cols-2">
            {AREAS.map((area) => {
              const rows = permissions.filter((p) => p.area === area);
              if (rows.length === 0) return null;
              return (
                <fieldset key={area} className="flex flex-col gap-1.5">
                  <legend className="mb-1 text-xs font-semibold uppercase tracking-[.06em] text-fg-muted">
                    {t(`admin.staff.area.${area}`)}
                  </legend>
                  {rows.map((permission) => {
                    const key = permission.key;
                    if (!key) return null;
                    // Only what they hold in every branch can be given (403 AUTH-003 otherwise).
                    const theirs = holds(held, key, "all");
                    return (
                      <label key={key} className="flex items-start gap-2 text-sm">
                        <input
                          type="checkbox"
                          checked={chosen.has(key)}
                          disabled={!theirs}
                          onChange={(event) => toggle(key, event.target.checked)}
                          className="mt-0.5 size-4 accent-primary"
                        />
                        <span className={theirs ? "text-fg" : "text-fg-muted"}>
                          {permission.description}
                        </span>
                      </label>
                    );
                  })}
                </fieldset>
              );
            })}
          </div>
          <FormError />
          <DialogFooter>
            <DialogClose asChild>
              <Button variant="secondary">{t("admin.branches.cancel")}</Button>
            </DialogClose>
            <FormSubmit>{role ? t("admin.branches.save") : t("admin.staff.newRole")}</FormSubmit>
          </DialogFooter>
        </Form>
      </DialogContent>
    </Dialog>
  );
}
