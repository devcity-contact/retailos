// A-82's people (ADMA-07): the list a page at a time, with search and a state filter; one person's
// name and roles per branch; their register PIN; deactivating them; and adding someone.
import { LANGUAGES, useTranslation } from "@retailos/i18n";
import {
  Button,
  cx,
  Dialog,
  DialogClose,
  DialogContent,
  DialogFooter,
  DialogTrigger,
  Form,
  FormError,
  FormSubmit,
  FormTextField,
  TextField,
  useToast,
  useZodForm,
} from "@retailos/ui";
import { useQueryClient } from "@tanstack/react-query";
import { Lock, Plus, Trash2, UserPlus } from "lucide-react";
import { useEffect, useState } from "react";
import { z } from "zod";
import { useAuth } from "../auth/AuthProvider";
import type { HeldPermission } from "../auth/permissions";
import { SelectField } from "../onboarding/fields";
import { Card, Note, Problem, useProblem } from "../shell/page";
import {
  addUser,
  deactivate,
  PIN,
  saveUser,
  setPin,
  STATUSES,
  useRoles,
  useUsers,
  usersKey,
  type Grant,
  type Role,
  type User,
  type UserStatus,
} from "./api";
import { ALL, grantFor, managesScope, mayGive, scopeOf, scopesFor, type Scope } from "./grants";

interface Me {
  id: string;
  held: readonly HeldPermission[];
  branches: readonly { id: string; code: string; name: string }[];
}

function useMe(): Me {
  const { state } = useAuth();
  const profile = state.status === "signedIn" ? state.profile : null;
  return {
    id: profile?.id ?? "",
    held: profile?.permissions ?? [],
    branches: profile?.branches ?? [],
  };
}

/** Where a role applies, as people read it: a branch code, or every branch. */
function useScopeName(me: Me) {
  const { t } = useTranslation();
  return (scope: Scope) =>
    scope === ALL
      ? t("admin.staff.allBranches")
      : (me.branches.find((branch) => branch.id === scope)?.code ?? t("admin.staff.otherBranch"));
}

/** Waits until typing pauses before searching. */
function useSettled(value: string, ms = 250) {
  const [settled, setSettled] = useState(value);
  useEffect(() => {
    const timer = setTimeout(() => setSettled(value), ms);
    return () => clearTimeout(timer);
  }, [value, ms]);
  return settled;
}

export function UsersTab() {
  const { t } = useTranslation();
  const me = useMe();
  const [search, setSearch] = useState("");
  const [status, setStatus] = useState<UserStatus | "">("");
  const q = useSettled(search.trim());
  const users = useUsers({ q, status });
  const roles = useRoles();
  const [chosen, setChosen] = useState<string | null>(null);
  const [pinFor, setPinFor] = useState<User | null>(null);
  const list = users.data?.pages.flatMap((page) => page.items ?? []) ?? [];
  const person = list.find((user) => user.id === chosen) ?? null;

  return (
    <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,420px)] lg:items-start">
      <Card
        title={t("admin.staff.users")}
        action={
          roles.data && (
            <AddStaffButton
              me={me}
              roles={roles.data}
              onAdded={(user) => {
                setChosen(user.id ?? null);
                // Someone without an e-mail uses registers only: they need a PIN next.
                if (!user.email) setPinFor(user);
              }}
            />
          )
        }
      >
        <div className="grid gap-3 sm:grid-cols-[minmax(0,1fr)_200px]">
          <TextField
            label={t("admin.staff.search")}
            placeholder={t("admin.staff.searchPlaceholder")}
            type="search"
            value={search}
            onChange={(event) => setSearch(event.target.value)}
          />
          <SelectField
            label={t("admin.staff.status")}
            value={status}
            onChange={(value) => setStatus(value as UserStatus | "")}
          >
            <option value="">{t("admin.staff.everyone")}</option>
            {STATUSES.map((value) => (
              <option key={value} value={value}>
                {t(`admin.staff.state.${value}`)}
              </option>
            ))}
          </SelectField>
        </div>
        {!users.data ? (
          <Note>{t(users.isError ? "form.unexpected" : "admin.signIn.loading")}</Note>
        ) : list.length === 0 ? (
          <Note>{t("admin.staff.nobody")}</Note>
        ) : (
          <ul className="flex flex-col gap-2">
            {list.map((user) => (
              <li key={user.id}>
                <UserRow
                  user={user}
                  me={me}
                  chosen={user.id === chosen}
                  onChoose={() => setChosen(user.id ?? null)}
                />
              </li>
            ))}
          </ul>
        )}
        {users.hasNextPage && (
          <Button
            variant="secondary"
            disabled={users.isFetchingNextPage}
            onClick={() => void users.fetchNextPage()}
          >
            {t("admin.staff.more")}
          </Button>
        )}
        {!me.held.some((p) => p.permission === "user.manage" && p.allBranches) && (
          <Note>{t("admin.staff.yourBranches")}</Note>
        )}
      </Card>
      {person && roles.data ? (
        <UserPanel
          key={`${person.id}-${person.version}`}
          user={person}
          me={me}
          roles={roles.data}
          onSetPin={() => setPinFor(person)}
        />
      ) : (
        <Card title={t("admin.staff.person")}>
          <Note>{t("admin.staff.choose")}</Note>
        </Card>
      )}
      {pinFor && <PinDialog user={pinFor} onClose={() => setPinFor(null)} />}
    </div>
  );
}

function StatusBadge({ status }: { status: User["status"] }) {
  const { t } = useTranslation();
  if (!status) return null;
  return (
    <span
      className={cx(
        "flex-none rounded-full px-2.5 py-1 text-xs font-semibold",
        status === "ACTIVE" && "bg-success-tint text-success-text",
        status === "INVITED" && "bg-primary-tint text-primary-text",
        status === "DEACTIVATED" && "bg-subtle text-fg-muted",
      )}
    >
      {t(`admin.staff.state.${status}`)}
    </span>
  );
}

function UserRow({
  user,
  me,
  chosen,
  onChoose,
}: {
  user: User;
  me: Me;
  chosen: boolean;
  onChoose: () => void;
}) {
  const scopeName = useScopeName(me);
  const roles = (user.roles ?? [])
    .map((role) => `${role.roleName ?? ""} · ${scopeName(role.branchId ?? ALL)}`)
    .join(", ");
  return (
    <button
      type="button"
      aria-pressed={chosen}
      onClick={onChoose}
      className={cx(
        "flex w-full items-center gap-3 rounded-control border px-4 py-3 text-left text-sm",
        chosen ? "border-primary bg-primary-tint" : "border-border hover:bg-hover",
      )}
    >
      <span className="flex min-w-0 flex-1 flex-col gap-0.5">
        <b className="truncate font-semibold text-fg">{user.fullName}</b>
        <span className="truncate text-fg-muted">
          {[user.email, roles].filter(Boolean).join(" — ")}
        </span>
      </span>
      <StatusBadge status={user.status} />
    </button>
  );
}

// ---- One person ----------------------------------------------------------------------------------

function UserPanel({
  user,
  me,
  roles,
  onSetPin,
}: {
  user: User;
  me: Me;
  roles: Role[];
  onSetPin: () => void;
}) {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const itsMe = user.id === me.id;
  const active = user.status !== "DEACTIVATED";
  const held: Grant[] = (user.roles ?? []).map((role) => ({
    roleId: role.roleId ?? "",
    ...(role.branchId ? { branchId: role.branchId } : {}),
  }));
  const [grants, setGrants] = useState<Grant[]>(held);
  const grantsChanged = JSON.stringify(grants) !== JSON.stringify(held);
  const form = useZodForm(z.object({ fullName: z.string().trim().min(1).max(100) }), {
    defaultValues: { fullName: user.fullName ?? "" },
  });

  async function submit({ fullName }: { fullName: string }) {
    if (grants.length === 0) {
      form.setError("root.server", { type: "client", message: t("admin.staff.needsRole") });
      return;
    }
    const unique = [...new Map(grants.map((g) => [`${g.roleId}@${scopeOf(g)}`, g])).values()];
    await saveUser(user, { fullName, roles: unique });
    toast({ title: t("admin.staff.saved", { name: fullName }) });
    await queryClient.invalidateQueries({ queryKey: usersKey });
  }

  return (
    <Card title={user.fullName ?? ""} action={<StatusBadge status={user.status} />}>
      {user.email && <Note>{user.email}</Note>}
      {active ? (
        <Form form={form} onSubmit={submit}>
          <FormTextField name="fullName" label={t("admin.onboarding.staff.name")} />
          <GrantsEditor me={me} roles={roles} grants={grants} onChange={setGrants} locked={itsMe} />
          {itsMe && <Note>{t("admin.staff.notYourOwn")}</Note>}
          <FormError />
          <div className="flex justify-end gap-2">
            <Button
              variant="secondary"
              disabled={!form.formState.isDirty && !grantsChanged}
              onClick={() => {
                form.reset();
                setGrants(held);
              }}
            >
              {t("admin.business.discard")}
            </Button>
            <FormSubmit disabled={!form.formState.isDirty && !grantsChanged}>
              {t("admin.branches.save")}
            </FormSubmit>
          </div>
        </Form>
      ) : (
        <Note>{t("admin.staff.deactivatedNote")}</Note>
      )}
      {active && (
        <div className="flex flex-wrap gap-2 border-t border-divider pt-4">
          <Button variant="secondary" onClick={onSetPin}>
            <Lock size={16} aria-hidden />
            {t("admin.staff.setPin")}
          </Button>
          {!itsMe && <DeactivateButton user={user} />}
        </div>
      )}
    </Card>
  );
}

/** The person's roles, each for one branch or every branch; those the signed-in person can't change are locked. */
function GrantsEditor({
  me,
  roles,
  grants,
  onChange,
  locked,
}: {
  me: Me;
  roles: Role[];
  grants: Grant[];
  onChange: (grants: Grant[]) => void;
  locked: boolean;
}) {
  const { t } = useTranslation();
  const scopeName = useScopeName(me);
  const scopes = scopesFor(me.held, me.branches);
  const roleName = (id: string) => roles.find((role) => role.id === id)?.name ?? "";
  const firstGivable = scopes
    .flatMap((scope) => roles.filter((r) => mayGive(me.held, r, scope)).map((r) => ({ r, scope })))
    .at(0);
  const replace = (index: number, grant: Grant) =>
    onChange(grants.map((g, i) => (i === index ? grant : g)));

  return (
    <fieldset className="flex flex-col gap-2">
      <legend className="mb-1.5 text-[13px] font-medium text-fg-muted">
        {t("admin.staff.rolesHeld")}
      </legend>
      {grants.map((grant, index) => {
        const scope = scopeOf(grant);
        const label = `${roleName(grant.roleId)} · ${scopeName(scope)}`;
        if (locked || !managesScope(me.held, scope)) {
          return (
            <div
              key={`${grant.roleId}-${scope}-${index}`}
              className="flex items-center gap-2 rounded-control bg-subtle px-3 py-2.5 text-sm text-fg"
            >
              <Lock size={14} aria-hidden className="flex-none text-fg-muted" />
              {label}
            </div>
          );
        }
        const choices = roles.filter((r) => r.id === grant.roleId || mayGive(me.held, r, scope));
        return (
          <div
            key={`${grant.roleId}-${scope}-${index}`}
            className="grid grid-cols-[minmax(0,1fr)_minmax(0,1fr)_auto] items-end gap-2"
          >
            <SelectField
              label={t("admin.onboarding.staff.role")}
              hideLabel={index > 0}
              value={grant.roleId}
              onChange={(roleId) => replace(index, grantFor(roleId, scope))}
            >
              {choices.map((role) => (
                <option key={role.id} value={role.id}>
                  {role.name}
                </option>
              ))}
            </SelectField>
            <SelectField
              label={t("admin.staff.where")}
              hideLabel={index > 0}
              value={scope}
              onChange={(next) => replace(index, grantFor(grant.roleId, next))}
            >
              {scopes.map((s) => (
                <option key={s} value={s}>
                  {scopeName(s)}
                </option>
              ))}
            </SelectField>
            <Button
              variant="ghost"
              size="sm"
              aria-label={t("admin.staff.removeRole", { role: label })}
              onClick={() => onChange(grants.filter((_, i) => i !== index))}
            >
              <Trash2 size={16} aria-hidden />
            </Button>
          </div>
        );
      })}
      {!locked && firstGivable && (
        <Button
          variant="ghost"
          size="sm"
          className="self-start"
          onClick={() =>
            onChange([...grants, grantFor(firstGivable.r.id ?? "", firstGivable.scope)])
          }
        >
          <Plus size={16} aria-hidden />
          {t("admin.staff.addRole")}
        </Button>
      )}
    </fieldset>
  );
}

/** Deactivating is confirmed (U1 in ../Doc/ui-design.html): it signs the person out everywhere. */
function DeactivateButton({ user }: { user: User }) {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, showError, clearError] = useProblem();

  async function confirm() {
    clearError();
    setBusy(true);
    try {
      await deactivate(user);
      setOpen(false);
      toast({ title: t("admin.staff.deactivated", { name: user.fullName }) });
      await queryClient.invalidateQueries({ queryKey: usersKey });
    } catch (failure) {
      showError(failure);
    } finally {
      setBusy(false);
    }
  }

  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild>
        <Button variant="danger-outline" onClick={() => setOpen(true)}>
          {t("admin.staff.deactivate")}
        </Button>
      </DialogTrigger>
      <DialogContent
        title={t("admin.staff.deactivateAsk", { name: user.fullName })}
        description={t("admin.staff.deactivateLead")}
      >
        <Problem error={error} />
        <DialogFooter>
          <DialogClose asChild>
            <Button variant="secondary">{t("admin.branches.cancel")}</Button>
          </DialogClose>
          <Button variant="danger" disabled={busy} onClick={() => void confirm()}>
            {t("admin.staff.deactivate")}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

/** A new register PIN, typed by the manager and told to the person; never shown again. */
function PinDialog({ user, onClose }: { user: User; onClose: () => void }) {
  const { t } = useTranslation();
  const toast = useToast();
  const form = useZodForm(z.object({ pin: z.string().regex(PIN, t("admin.staff.pinDigits")) }), {
    defaultValues: { pin: "" },
  });

  async function submit({ pin }: { pin: string }) {
    await setPin(user, pin);
    form.reset();
    onClose();
    toast({ title: t("admin.staff.pinSet", { name: user.fullName }) });
  }

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent
        title={t("admin.staff.setPinFor", { name: user.fullName })}
        description={t("admin.staff.pinLead")}
      >
        <Form form={form} onSubmit={submit}>
          <FormTextField
            name="pin"
            label={t("admin.staff.newPin")}
            hint={t("admin.staff.pinRule")}
            type="password"
            inputMode="numeric"
            autoComplete="off"
            maxLength={6}
            autoFocus
          />
          <FormError />
          <DialogFooter>
            <DialogClose asChild>
              <Button variant="secondary">{t("admin.branches.cancel")}</Button>
            </DialogClose>
            <FormSubmit>{t("admin.staff.setPin")}</FormSubmit>
          </DialogFooter>
        </Form>
      </DialogContent>
    </Dialog>
  );
}

function AddStaffButton({
  me,
  roles,
  onAdded,
}: {
  me: Me;
  roles: Role[];
  onAdded: (user: User) => void;
}) {
  const { t, i18n } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const scopeName = useScopeName(me);
  const scopes = scopesFor(me.held, me.branches);
  const [open, setOpen] = useState(false);
  // A branch manager adds people to their branch; the owner, by default, to every branch.
  const [scope, setScope] = useState<Scope>(scopes.find((s) => s !== ALL) ?? scopes[0] ?? ALL);
  const givable = roles.filter((role) => mayGive(me.held, role, scope));
  const [roleId, setRoleId] = useState("");
  const chosenRole = givable.find((role) => role.id === roleId) ?? givable[0];
  const [language, setLanguage] = useState(i18n.language);
  const form = useZodForm(
    z.object({
      fullName: z.string().trim().min(1).max(100),
      email: z.union([z.literal(""), z.string().trim().pipe(z.email())]),
    }),
    { defaultValues: { fullName: "", email: "" } },
  );

  async function submit(values: { fullName: string; email: string }) {
    if (!chosenRole?.id) {
      form.setError("root.server", { type: "client", message: t("admin.staff.needsRole") });
      return;
    }
    const added = await addUser({
      ...values,
      language,
      roles: [grantFor(chosenRole.id, scope)],
    });
    await queryClient.invalidateQueries({ queryKey: usersKey });
    setOpen(false);
    form.reset();
    if (added) {
      toast({
        title: t(added.email ? "admin.staff.invited" : "admin.staff.added", {
          name: added.fullName,
        }),
      });
      onAdded(added);
    }
  }

  if (scopes.length === 0) return null;
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild>
        <Button variant="primary" size="sm" onClick={() => setOpen(true)}>
          <UserPlus size={16} aria-hidden />
          {t("admin.staff.add")}
        </Button>
      </DialogTrigger>
      <DialogContent title={t("admin.staff.add")}>
        <Form form={form} onSubmit={submit}>
          <FormTextField name="fullName" label={t("admin.onboarding.staff.name")} autoFocus />
          <FormTextField
            name="email"
            label={t("admin.staff.email")}
            hint={t("admin.staff.emailHint")}
            type="email"
            inputMode="email"
          />
          <div className="grid gap-4 sm:grid-cols-2">
            <SelectField
              label={t("admin.onboarding.staff.role")}
              value={chosenRole?.id ?? ""}
              onChange={setRoleId}
            >
              {givable.map((role) => (
                <option key={role.id} value={role.id}>
                  {role.name}
                </option>
              ))}
            </SelectField>
            <SelectField label={t("admin.staff.where")} value={scope} onChange={setScope}>
              {scopes.map((s) => (
                <option key={s} value={s}>
                  {scopeName(s)}
                </option>
              ))}
            </SelectField>
          </div>
          <SelectField
            label={t("admin.onboarding.staff.language")}
            value={language}
            onChange={setLanguage}
          >
            {LANGUAGES.map(({ code, name }) => (
              <option key={code} value={code} lang={code}>
                {name}
              </option>
            ))}
          </SelectField>
          <FormError />
          <DialogFooter>
            <DialogClose asChild>
              <Button variant="secondary">{t("admin.branches.cancel")}</Button>
            </DialogClose>
            <FormSubmit>{t("admin.staff.add")}</FormSubmit>
          </DialogFooter>
        </Form>
      </DialogContent>
    </Dialog>
  );
}
