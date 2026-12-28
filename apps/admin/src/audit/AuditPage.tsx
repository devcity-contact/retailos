// A-87 Audit log (ADMA-10, ../Doc/ui-screens.html; prototype #audit): who did what and when,
// newest first, with each value before and after. For someone with audit.view in every branch.
// The log keeps ids, never names (AUDT-04): names show where the person may read them (staff,
// registers), else a short id.
import { useTranslation, type TranslationKey } from "@retailos/i18n";
import { Button, cx, errorReference } from "@retailos/ui";
import { useQuery } from "@tanstack/react-query";
import { ChevronDown, Lock } from "lucide-react";
import { useState, type ReactNode } from "react";
import { api } from "../auth/api";
import { useAuth } from "../auth/AuthProvider";
import { holds } from "../auth/permissions";
import { useDevices } from "../devices/api";
import { useBranches } from "../onboarding/api";
import { SelectField } from "../onboarding/fields";
import { problemText } from "../problems";
import { Card, Note, Problem } from "../shell/page";
import {
  ACTIONS,
  AREAS,
  changes,
  PERIODS,
  useAudit,
  type Action,
  type Area,
  type Entry,
  type Period,
} from "./api";

const shortId = (id: string) => id.slice(-6);

/** Names for the ids in the log, from what this person may read. */
function useNames() {
  const { t } = useTranslation();
  const { state } = useAuth();
  const profile = state.status === "signedIn" ? state.profile : null;
  const held = profile?.permissions ?? [];
  const mayReadStaff = holds(held, "user.manage");
  const mayReadDevices = holds(held, "device.manage");
  const people = useQuery({
    queryKey: ["audit", "people"],
    enabled: mayReadStaff,
    queryFn: async () =>
      (await api.GET("/api/v1/users", { params: { query: { limit: 200, sort: "fullName" } } })).data
        ?.items ?? [],
  });
  const devices = useDevices({ enabled: mayReadDevices });
  const branches = useBranches({ enabled: mayReadDevices });
  const deviceList = mayReadDevices ? (devices.data ?? []) : [];
  const register = (deviceId: string) => {
    const device = deviceList.find((d) => d.id === deviceId);
    if (!device) return null;
    const branch = branches.data?.find((b) => b.id === device.branchId);
    return `${branch?.code ?? "?"}-${device.registerCode ?? ""}`;
  };
  return {
    me: profile?.id ?? "",
    people: people.data ?? [],
    /** Who did it: you, a person by name, a register, or the system. */
    actor: (entry: Entry) => {
      if (entry.actorId) {
        if (entry.actorId === profile?.id) return t("admin.audit.you");
        const person = people.data?.find((p) => p.id === entry.actorId);
        return person?.fullName ?? t("admin.audit.person", { id: shortId(entry.actorId) });
      }
      if (entry.deviceId) {
        return (
          register(entry.deviceId) ?? t("admin.audit.register", { id: shortId(entry.deviceId) })
        );
      }
      return t("admin.audit.system");
    },
    person: (id: string | undefined) =>
      !id
        ? ""
        : id === profile?.id
          ? t("admin.audit.you")
          : (people.data?.find((p) => p.id === id)?.fullName ??
            t("admin.audit.person", { id: shortId(id) })),
    register: (id: string | undefined) =>
      id ? (register(id) ?? t("admin.audit.register", { id: shortId(id) })) : "",
  };
}

const KNOWN = new Set<string>(ACTIONS);

function useActionName() {
  const { t } = useTranslation();
  return (action: string | undefined) =>
    action && KNOWN.has(action)
      ? t(`admin.audit.actions.${(action as Action).replaceAll(".", "_")}` as TranslationKey)
      : (action ?? "");
}

export function AuditPage() {
  const { t, i18n } = useTranslation();
  const names = useNames();
  const actionName = useActionName();
  const [period, setPeriod] = useState<Period>("7d");
  const [area, setArea] = useState<Area | "">("");
  const [actorId, setActorId] = useState("");
  const [open, setOpen] = useState<number | null>(null);
  const audit = useAudit({ period, area, actorId });
  const entries = audit.data?.pages.flatMap((page) => page.items ?? []) ?? [];
  const when = (iso: string | undefined) =>
    iso
      ? new Date(iso).toLocaleString(i18n.language, {
          day: "numeric",
          month: "short",
          hour: "numeric",
          minute: "2-digit",
        })
      : "";
  const reference = errorReference(audit.error);

  return (
    <div className="flex flex-col gap-4">
      <p className="flex items-start gap-2 rounded-control bg-success-tint px-4 py-3 text-sm text-success-text">
        <Lock size={16} aria-hidden className="mt-0.5 flex-none" />
        {t("admin.audit.sealed")}
      </p>
      <Card title={t("admin.audit.entries")}>
        <div className="grid gap-3 sm:grid-cols-3">
          <SelectField
            label={t("admin.audit.period")}
            value={period}
            onChange={(value) => setPeriod(value as Period)}
          >
            {PERIODS.map((value) => (
              <option key={value} value={value}>
                {t(`admin.audit.periods.${value}`)}
              </option>
            ))}
          </SelectField>
          <SelectField
            label={t("admin.audit.area")}
            value={area}
            onChange={(value) => setArea(value as Area | "")}
          >
            <option value="">{t("admin.audit.everything")}</option>
            {AREAS.map((value) => (
              <option key={value} value={value}>
                {t(`admin.audit.areas.${value}`)}
              </option>
            ))}
          </SelectField>
          <SelectField label={t("admin.audit.who")} value={actorId} onChange={setActorId}>
            <option value="">{t("admin.staff.everyone")}</option>
            {names.me && <option value={names.me}>{t("admin.audit.you")}</option>}
            {names.people
              .filter((p) => p.id !== names.me)
              .map((p) => (
                <option key={p.id} value={p.id}>
                  {p.fullName}
                </option>
              ))}
          </SelectField>
        </div>
        {audit.isError ? (
          <Problem
            error={{
              text: problemText(audit.error) ?? t("form.unexpected"),
              ...(reference ? { reference } : {}),
            }}
          />
        ) : !audit.data ? (
          <Note>{t("admin.signIn.loading")}</Note>
        ) : entries.length === 0 ? (
          <Note>{t("admin.audit.nothing")}</Note>
        ) : (
          <ul className="flex flex-col divide-y divide-divider">
            {entries.map((entry) => (
              <EntryRow
                key={entry.seq}
                entry={entry}
                open={open === entry.seq}
                onToggle={() => setOpen(open === entry.seq ? null : (entry.seq ?? null))}
                who={names.actor(entry)}
                what={actionName(entry.action)}
                when={when(entry.occurredAt)}
                details={
                  <Details
                    entry={entry}
                    approver={names.person(entry.approverId)}
                    device={names.register(entry.deviceId)}
                    recorded={when(entry.recordedAt)}
                  />
                }
              />
            ))}
          </ul>
        )}
        {audit.hasNextPage && (
          <Button
            variant="secondary"
            disabled={audit.isFetchingNextPage}
            onClick={() => void audit.fetchNextPage()}
          >
            {t("admin.staff.more")}
          </Button>
        )}
        <Note>{t("admin.audit.namesNote")}</Note>
      </Card>
    </div>
  );
}

function EntryRow({
  entry,
  open,
  onToggle,
  who,
  what,
  when,
  details,
}: {
  entry: Entry;
  open: boolean;
  onToggle: () => void;
  who: string;
  what: string;
  when: string;
  details: ReactNode;
}) {
  const { t } = useTranslation();
  const id = `audit-${entry.seq}`;
  return (
    <li className="py-2 first:pt-0 last:pb-0">
      <button
        type="button"
        aria-expanded={open}
        aria-controls={id}
        onClick={onToggle}
        className="grid w-full grid-cols-[minmax(0,1fr)_auto] items-start gap-3 rounded-control px-2 py-2 text-left text-sm hover:bg-hover sm:grid-cols-[120px_minmax(0,160px)_minmax(0,1fr)_auto]"
      >
        <span className="text-fg-muted max-sm:order-2 max-sm:col-span-2">{when}</span>
        <b className="truncate font-semibold text-fg max-sm:order-1">{who}</b>
        <span className="flex min-w-0 flex-col max-sm:order-3 max-sm:col-span-2">
          <span className="text-fg">{what}</span>
          {entry.reason && (
            <span className="truncate text-fg-muted">
              {t("admin.audit.because", { reason: entry.reason })}
            </span>
          )}
        </span>
        <ChevronDown
          size={16}
          aria-hidden
          className={cx("mt-0.5 text-fg-muted max-sm:order-1", open && "rotate-180")}
        />
      </button>
      {open && (
        <div id={id} className="px-2 pb-2 pt-1">
          {details}
        </div>
      )}
    </li>
  );
}

function Details({
  entry,
  approver,
  device,
  recorded,
}: {
  entry: Entry;
  approver: string;
  device: string;
  recorded: string;
}) {
  const { t } = useTranslation();
  const changed = changes(entry.before, entry.after);
  return (
    <div className="flex flex-col gap-3 rounded-control bg-subtle p-3 text-sm">
      {changed.length > 0 && (
        <table className="w-full text-left">
          <thead>
            <tr className="text-xs text-fg-muted">
              <th scope="col" className="pb-1 font-medium">
                {t("admin.audit.field")}
              </th>
              <th scope="col" className="pb-1 font-medium">
                {t("admin.audit.before")}
              </th>
              <th scope="col" className="pb-1 font-medium">
                {t("admin.audit.after")}
              </th>
            </tr>
          </thead>
          <tbody>
            {changed.map((change) => (
              <tr key={change.key} className="border-t border-divider align-top">
                <td className="py-1 pr-3 font-mono text-xs text-fg-muted">{change.key || "—"}</td>
                <td className="py-1 pr-3 break-all text-error-text line-through decoration-1">
                  {change.before}
                </td>
                <td className="py-1 break-all text-success-text">{change.after}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      <dl className="grid grid-cols-[auto_1fr] gap-x-6 gap-y-1">
        {entry.reason && (
          <>
            <dt className="text-fg-muted">{t("admin.audit.reason")}</dt>
            <dd className="text-fg">{entry.reason}</dd>
          </>
        )}
        {approver && (
          <>
            <dt className="text-fg-muted">{t("admin.audit.approvedBy")}</dt>
            <dd className="text-fg">{approver}</dd>
          </>
        )}
        {device && (
          <>
            <dt className="text-fg-muted">{t("admin.audit.device")}</dt>
            <dd className="text-fg">{device}</dd>
          </>
        )}
        <dt className="text-fg-muted">{t("admin.audit.what")}</dt>
        <dd className="font-mono text-xs text-fg">
          {entry.entity}
          {entry.entityId && ` · ${shortId(entry.entityId)}`}
        </dd>
        <dt className="text-fg-muted">{t("admin.audit.recorded")}</dt>
        <dd className="text-fg">{recorded}</dd>
        <dt className="text-fg-muted">{t("admin.audit.number")}</dt>
        <dd className="font-mono text-xs text-fg">{entry.seq}</dd>
      </dl>
    </div>
  );
}
