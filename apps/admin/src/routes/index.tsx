// The dashboard (A-10 in ../Doc/ui-screens.html), filled in by its own task.
import { createFileRoute } from "@tanstack/react-router";

export const Route = createFileRoute("/")({
  component: Dashboard,
});

function Dashboard() {
  return <h1>RetailOS Admin</h1>;
}
