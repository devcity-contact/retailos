// The dashboard (A-10 in ../Doc/ui-screens.html), filled in by its own task.
import { useTranslation } from "@retailos/i18n";
import { createFileRoute } from "@tanstack/react-router";

export const Route = createFileRoute("/")({
  component: Dashboard,
});

function Dashboard() {
  const { t } = useTranslation();
  return <h1>{t("admin.dashboard.title")}</h1>;
}
