// The admin shell (WEB-06): sidebar, top bar and the page, as in the prototype's dashboard
// (../Doc/prototype/index.html#dashboard). Wide screens get the full sidebar (it can collapse to icons),
// tablets the icon rail, phones a menu button that opens the sidebar as a drawer
// (../Doc/ui-design.html, admin web on mobile).
import {
  LANGUAGES,
  setLanguage,
  useTranslation,
  type Language,
  type TranslationKey,
} from "@retailos/i18n";
import { applyTheme, cx, effectiveTheme, Sheet, SheetContent, SheetTrigger } from "@retailos/ui";
import { Link, Outlet, useMatches, useNavigate, useSearch } from "@tanstack/react-router";
import { LogOut, Menu, Moon, PanelLeft, Store, Sun } from "lucide-react";
import { useContext, useEffect, useState } from "react";
import { api } from "../auth/api";
import { AuthContext } from "../auth/AuthProvider";
import { i18n } from "../i18n";
import { useSession } from "../session";
import { NAV, type NavItem } from "./nav";

declare module "@tanstack/react-router" {
  interface StaticDataRouteOption {
    /** The page title in the top bar and the browser tab. */
    titleKey?: TranslationKey;
  }
}

const SIDEBAR_KEY = "retailos.admin.sidebar";

/** How the sidebar shows: the full panel that can collapse to a rail, or inside the phone drawer. */
type Variant = "panel" | "drawer";

export function AppShell() {
  const [collapsed, setCollapsed] = useState(
    () => globalThis.localStorage?.getItem(SIDEBAR_KEY) === "collapsed",
  );

  function toggleSidebar() {
    const next = !collapsed;
    setCollapsed(next);
    if (next) localStorage.setItem(SIDEBAR_KEY, "collapsed");
    else localStorage.removeItem(SIDEBAR_KEY);
  }

  return (
    <div className="grid h-dvh grid-cols-1 md:grid-cols-[auto_minmax(0,1fr)]">
      <aside
        className={cx(
          "hidden min-h-0 flex-col gap-0.5 overflow-y-auto border-r border-border bg-surface p-4 [scrollbar-width:thin] md:flex",
          collapsed ? "w-[72px] px-3" : "w-[72px] px-3 lg:w-[248px] lg:px-4",
        )}
      >
        <Sidebar variant="panel" collapsed={collapsed} onToggle={toggleSidebar} />
      </aside>
      <div className="flex min-h-0 min-w-0 flex-col">
        <TopBar />
        <main className="flex min-h-0 flex-1 flex-col gap-4 overflow-y-auto p-4 md:p-6">
          <Outlet />
        </main>
      </div>
    </div>
  );
}

interface SidebarProps {
  variant: Variant;
  collapsed?: boolean;
  onToggle?: () => void;
  /** Called after a link is followed, so the drawer can close. */
  onNavigate?: () => void;
}

function Sidebar({ variant, collapsed = false, onToggle, onNavigate }: SidebarProps) {
  const { t } = useTranslation();
  const session = useSession();
  // In the panel, labels hide on tablets (the rail) and when collapsed; the drawer always shows them.
  const label = variant === "drawer" ? "" : collapsed ? "sr-only" : "max-lg:sr-only";
  const onlyWide = variant === "drawer" ? "" : collapsed ? "hidden" : "max-lg:hidden";
  const centred =
    variant === "drawer"
      ? ""
      : collapsed
        ? "justify-center px-0"
        : "max-lg:justify-center max-lg:px-0";

  return (
    <>
      {variant === "panel" && (
        <div
          className={cx(
            "flex items-center gap-2.5 px-1.5 pb-3",
            collapsed ? "flex-col" : "max-lg:flex-col",
          )}
        >
          <span className="grid size-8 flex-none place-items-center rounded-[9px] bg-primary font-bold text-on-primary">
            R
          </span>
          <span className={cx("flex-1 text-base font-semibold", onlyWide)}>RetailOS</span>
          <button
            type="button"
            onClick={onToggle}
            aria-label={t(collapsed ? "admin.shell.expand" : "admin.shell.collapse")}
            title={t(collapsed ? "admin.shell.expand" : "admin.shell.collapse")}
            aria-pressed={collapsed}
            className="grid size-10 flex-none place-items-center rounded-full text-fg-muted hover:bg-hover hover:text-fg max-lg:hidden"
          >
            <PanelLeft aria-hidden size={20} />
          </button>
        </div>
      )}
      <nav aria-label={t("admin.shell.navigation")} className="flex flex-col gap-0.5">
        {NAV.map(({ group, items }) => ({
          group,
          items: items.filter((item) => session.can(item.needs)),
        }))
          .filter(({ items }) => items.length > 0)
          .map(({ group, items }) => (
            <div key={group} className="flex flex-col gap-0.5">
              <div
                className={cx(
                  "px-3 pb-1 pt-2.5 text-xs font-semibold uppercase tracking-[.06em] text-fg-muted",
                  onlyWide,
                )}
              >
                {t(`admin.nav.${group}`)}
              </div>
              {items.map((item) => (
                <NavEntry
                  key={item.key}
                  item={item}
                  labelClass={label}
                  centred={centred}
                  onNavigate={onNavigate}
                />
              ))}
            </div>
          ))}
      </nav>
      <div className="min-h-3 flex-1" />
      <UserCard
        name={session.user.name}
        detail={session.user.roles.join(", ") || session.user.email}
        onSignOut={session.signOut}
        onNavigate={onNavigate}
        compact={variant === "panel" && collapsed}
        rail={variant === "panel" && !collapsed}
      />
    </>
  );
}

function NavEntry({
  item,
  labelClass,
  centred,
  onNavigate,
}: {
  item: NavItem;
  labelClass: string;
  centred: string;
  onNavigate?: (() => void) | undefined;
}) {
  const { t } = useTranslation();
  const label = t(`admin.nav.${item.key}`);
  const Icon = item.icon;
  const base = cx(
    "relative flex h-9 w-full flex-none items-center gap-3 rounded-control px-3 font-medium",
    centred,
  );

  if (!item.to) {
    return (
      <span
        aria-disabled="true"
        title={`${label} · ${t("admin.shell.comingSoon")}`}
        className={cx(base, "cursor-default text-fg-faint")}
      >
        <Icon aria-hidden size={20} className="flex-none" />
        <span className={cx("flex-1 truncate", labelClass)}>{label}</span>
        <span className="sr-only">({t("admin.shell.comingSoon")})</span>
      </span>
    );
  }

  return (
    <Link
      to={item.to}
      title={label}
      activeOptions={{ exact: item.to === "/", includeSearch: false }}
      onClick={onNavigate}
      className={cx(
        base,
        "text-fg hover:bg-hover data-[status=active]:bg-primary-tint data-[status=active]:font-semibold data-[status=active]:text-primary-text",
      )}
    >
      {({ isActive }) => (
        <>
          {isActive && (
            <span aria-hidden className="absolute inset-y-2 left-0 w-[3px] rounded-sm bg-primary" />
          )}
          <Icon
            aria-hidden
            size={20}
            className={cx("flex-none", isActive ? "text-primary-text" : "text-fg-muted")}
          />
          <span className={cx("flex-1 truncate", labelClass)}>{label}</span>
        </>
      )}
    </Link>
  );
}

function initials(name: string): string {
  return name
    .split(/\s+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((part) => part[0]?.toUpperCase() ?? "")
    .join("");
}

function UserCard({
  name,
  detail,
  onSignOut,
  onNavigate,
  compact,
  rail,
}: {
  name: string;
  /** Under the name: their roles (ADMA-04), or the e-mail while there are none. */
  detail: string;
  onSignOut: () => void;
  /** Closes the phone's menu drawer when the profile opens. */
  onNavigate?: (() => void) | undefined;
  compact: boolean;
  rail: boolean;
}) {
  const { t } = useTranslation();
  const { branch } = useSearch({ from: "/_app" });
  return (
    <div
      className={cx(
        "mt-1.5 flex w-full items-center gap-2.5 rounded-button bg-subtle p-2.5",
        compact && "flex-col justify-center p-1.5",
        rail && "max-lg:flex-col max-lg:justify-center max-lg:p-1.5",
      )}
      title={`${name} · ${detail}`}
    >
      <Link
        to="/account"
        onClick={onNavigate}
        aria-label={t("admin.account.open", { name })}
        className={cx(
          "flex min-w-0 flex-1 items-center gap-2.5 rounded-button hover:text-primary-text focus-visible:outline-2 focus-visible:outline-primary",
          compact && "flex-col",
          rail && "max-lg:flex-col",
        )}
      >
        <span className="grid size-10 flex-none place-items-center rounded-full bg-primary-tint text-[13px] font-semibold text-primary-text">
          {initials(name)}
        </span>
        <span
          className={cx(
            "min-w-0 flex-1 text-[13px]/[18px]",
            compact && "hidden",
            rail && "max-lg:hidden",
          )}
        >
          <b className="block truncate font-semibold">{name}</b>
          <span className="block truncate text-fg-muted">
            {detail}
            {branch ? ` · ${branch}` : ""}
          </span>
        </span>
      </Link>
      <button
        type="button"
        onClick={onSignOut}
        aria-label={t("admin.shell.signOut")}
        title={t("admin.shell.signOut")}
        className="grid size-9 flex-none place-items-center rounded-button text-fg-muted hover:bg-surface hover:text-fg focus-visible:outline-2 focus-visible:outline-primary"
      >
        <LogOut size={18} aria-hidden />
      </button>
    </div>
  );
}

function TopBar() {
  const { t } = useTranslation();
  const [menuOpen, setMenuOpen] = useState(false);
  const titleKey = useMatches({
    select: (matches) =>
      matches.findLast((match) => match.staticData.titleKey)?.staticData.titleKey,
  });
  const title = titleKey ? t(titleKey) : "";

  useEffect(() => {
    document.title = title ? `${title} · RetailOS Admin` : "RetailOS Admin";
  }, [title]);

  return (
    <header className="flex h-16 flex-none items-center gap-3 border-b border-border bg-surface px-4 md:px-6">
      <Sheet open={menuOpen} onOpenChange={setMenuOpen}>
        <SheetTrigger
          aria-label={t("admin.shell.menu")}
          className="-ml-1 grid size-10 flex-none place-items-center rounded-full text-fg-muted hover:bg-hover hover:text-fg md:hidden"
        >
          <Menu aria-hidden size={20} />
        </SheetTrigger>
        <SheetContent title={t("admin.shell.navigation")}>
          {/* On a phone the top bar has no room for these, so they lead the menu. */}
          <div className="flex flex-col gap-3 sm:hidden">
            <BranchSwitcher />
            <LanguageSwitch className="self-start" />
          </div>
          <Sidebar variant="drawer" onNavigate={() => setMenuOpen(false)} />
        </SheetContent>
      </Sheet>
      <h1 className="m-0 min-w-0 flex-1 truncate text-xl/7 font-semibold tracking-[-.02em]">
        {title}
      </h1>
      <BranchSwitcher className="max-sm:hidden" />
      <LanguageSwitch className="max-sm:hidden" />
      <ThemeToggle />
    </header>
  );
}

/** All branches, or one: kept in the URL (?branch=CMB01), so it follows every link and can be shared. */
function BranchSwitcher({ className }: { className?: string }) {
  const { t } = useTranslation();
  const { branches } = useSession();
  const { branch } = useSearch({ from: "/_app" });
  const navigate = useNavigate();
  const current = branches.some(({ code }) => code === branch) ? branch : "";

  if (branches.length < 2) {
    return null;
  }
  return (
    <label className={cx("relative flex min-w-0 items-center", className)}>
      <span className="sr-only">{t("admin.shell.branch")}</span>
      <Store aria-hidden size={16} className="pointer-events-none absolute left-3 text-fg-muted" />
      <select
        value={current}
        onChange={(event) => {
          const value = event.target.value || undefined;
          void navigate({ to: ".", search: (prev) => ({ ...prev, branch: value }) });
        }}
        className="h-10 w-full min-w-0 truncate rounded-control border border-border bg-surface pl-9 pr-3 text-sm font-semibold text-fg outline-none focus:border-2 focus:border-primary focus:pl-[35px]"
      >
        <option value="">{t("admin.shell.allBranches")}</option>
        {branches.map(({ code, name }) => (
          <option key={code} value={code}>
            {code} · {name}
          </option>
        ))}
      </select>
    </label>
  );
}

/** EN | සිං | தமி, as in the prototype; the choice is kept on this device, and with the account. */
export function LanguageSwitch({ className }: { className?: string }) {
  const { t, i18n: current } = useTranslation();
  // Signed in, the choice is kept with their account too, for any browser (ADMA-11).
  const signedIn = useContext(AuthContext)?.state.status === "signedIn";
  function choose(code: Language) {
    void setLanguage(i18n, code);
    if (signedIn) {
      api.PUT("/api/v1/me/language", { body: { language: code } }).catch(() => undefined);
    }
  }
  return (
    <div
      role="group"
      aria-label={t("admin.shell.language")}
      className={cx("flex flex-none gap-0.5 rounded-control bg-subtle p-[3px]", className)}
    >
      {LANGUAGES.map(({ code, name, short }) => {
        const pressed = current.language === code;
        return (
          <button
            key={code}
            type="button"
            lang={code}
            title={name}
            aria-label={name}
            aria-pressed={pressed}
            onClick={() => choose(code)}
            className={cx(
              "min-h-7 rounded-lg px-2.5 text-[13px] font-semibold",
              pressed ? "bg-surface text-fg shadow-card" : "text-fg-muted hover:text-fg",
            )}
          >
            {short}
          </button>
        );
      })}
    </div>
  );
}

function ThemeToggle() {
  const { t } = useTranslation();
  const [theme, setTheme] = useState(() => effectiveTheme());
  const next = theme === "dark" ? "light" : "dark";
  const label = t(next === "dark" ? "admin.shell.darkTheme" : "admin.shell.lightTheme");
  return (
    <button
      type="button"
      onClick={() => {
        applyTheme(next);
        setTheme(next);
      }}
      aria-label={label}
      title={label}
      className="grid size-10 flex-none place-items-center rounded-full text-fg-muted hover:bg-hover hover:text-fg"
    >
      {theme === "dark" ? <Sun aria-hidden size={20} /> : <Moon aria-hidden size={20} />}
    </button>
  );
}
