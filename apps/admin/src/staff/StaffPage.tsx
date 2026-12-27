// A-82 Staff: users & roles (ADMA-07, ../Doc/ui-screens.html; prototype #staff). Two tabs: the
// shop's people, with adding, roles per branch, a register PIN and deactivating; and the roles
// with their permissions, where custom roles are made and changed. For someone with user.manage;
// a branch manager sees and changes only the people and roles of their own branches.
import { useTranslation } from "@retailos/i18n";
import { cx } from "@retailos/ui";
import { useState } from "react";
import { RolesTab } from "./RolesTab";
import { UsersTab } from "./UsersTab";

type Tab = "users" | "roles";

export function StaffPage() {
  const { t } = useTranslation();
  const [tab, setTab] = useState<Tab>("users");
  return (
    <div className="flex flex-col gap-4">
      <div role="tablist" aria-label={t("admin.staff.tabs")} className="flex gap-1 self-start">
        {(["users", "roles"] as const).map((key) => (
          <button
            key={key}
            type="button"
            role="tab"
            id={`staff-tab-${key}`}
            aria-selected={tab === key}
            aria-controls={`staff-panel-${key}`}
            onClick={() => setTab(key)}
            className={cx(
              "h-10 rounded-control px-4 text-sm font-semibold",
              tab === key ? "bg-primary-tint text-primary-text" : "text-fg-muted hover:bg-hover",
            )}
          >
            {t(key === "users" ? "admin.staff.users" : "admin.staff.roles")}
          </button>
        ))}
      </div>
      <div role="tabpanel" id={`staff-panel-${tab}`} aria-labelledby={`staff-tab-${tab}`}>
        {tab === "users" ? <UsersTab /> : <RolesTab />}
      </div>
    </div>
  );
}
