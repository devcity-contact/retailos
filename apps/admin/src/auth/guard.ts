// A page's own check (ADMA-04): in a route's beforeLoad, `requirePermission(context.auth, …)`
// stops someone who may not use the page and shows them "Not for you" (shell/RouteError). The menu
// already hides such pages; this covers a typed or shared link. The server still checks every
// request, so this is for the person's sake, never the protection.
import type { Auth } from "./AuthProvider";
import { ForbiddenError, meets, type Requirement } from "./permissions";

export function requirePermission(auth: Auth, requirement: Requirement): void {
  const held = auth.state.status === "signedIn" ? auth.state.profile.permissions : [];
  if (!meets(held, requirement)) throw new ForbiddenError(requirement);
}
