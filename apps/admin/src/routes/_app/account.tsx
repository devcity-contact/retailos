// A-90 My profile (ADMA-11): for everyone signed in, always their own account. Opened from their
// name at the bottom of the menu.
import { createFileRoute } from "@tanstack/react-router";
import { AccountPage } from "../../account/AccountPage";

export const Route = createFileRoute("/_app/account")({
  staticData: { titleKey: "admin.account.title" },
  component: AccountPage,
});
