// The dashboard (A-10 in ../Doc/ui-screens.html), filled in by its own task. Until then it shows
// the reminder to finish setting up the shop (ADMA-03).
import { useTranslation } from "@retailos/i18n";
import { createFileRoute } from "@tanstack/react-router";
import { SetupCard } from "../../onboarding/Wizard";

export const Route = createFileRoute("/_app/")({
  staticData: { titleKey: "admin.dashboard.title" },
  component: Dashboard,
});

function Dashboard() {
  const { t } = useTranslation();
  return (
    <>
      <SetupCard />
      <section className="rounded-card border border-divider bg-surface p-8 text-fg-muted shadow-card">
        {t("admin.dashboard.empty")}
      </section>
    </>
  );
}
