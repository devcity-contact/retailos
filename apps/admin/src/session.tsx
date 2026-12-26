// Who is signed in and which branches they may see (WEB-06), for the shell: from sign-in or GET
// /api/v1/me (ADMA-01, auth/AuthProvider). Roles and permissions join with ADMA-04. Nothing here is
// a permission check: the server checks every request (../Doc/security.html).
import { createContext, useContext } from "react";
import { meets, type HeldPermission, type Requirement } from "./auth/permissions";
import type { Profile } from "./auth/session";

export interface Branch {
  /** Stable short code, e.g. CMB01; also part of receipt numbers (INV-06). */
  code: string;
  name: string;
}

export interface Session {
  /** roles: their names, e.g. ["Owner"]; empty until GET /api/v1/me has answered. */
  user: { name: string; email: string; roles: string[] };
  branches: Branch[];
  permissions: HeldPermission[];
  /** Whether they may use what needs this (ADMA-04); the server still checks every request. */
  can: (requirement: Requirement | undefined) => boolean;
  /** Signs out on the server and here, then shows sign-in. */
  signOut: () => void;
}

/** The shell's view of the signed-in person. */
export function sessionFrom(profile: Profile, signOut: () => void): Session {
  return {
    user: {
      name: profile.fullName,
      email: profile.email,
      roles: [...new Set(profile.roles.map((role) => role.name))],
    },
    branches: profile.branches.map(({ code, name }) => ({ code, name })),
    permissions: profile.permissions,
    can: (requirement) => meets(profile.permissions, requirement),
    signOut,
  };
}

/** A made-up session for tests and the component gallery. */
/** A made-up owner: every permission in every branch. */
export const sampleSession: Session = {
  user: { name: "Sachini Kumari", email: "sachini@example.lk", roles: ["Owner"] },
  branches: [
    { code: "CMB01", name: "Colombo 03" },
    { code: "KDY01", name: "Kandy" },
    { code: "GAL01", name: "Galle" },
  ],
  permissions: [],
  can: () => true,
  signOut: () => undefined,
};

/** A session like the sample one, holding only these permissions, in every branch. */
export function sessionWith(...permissions: string[]): Session {
  const held = permissions.map((permission) => ({ permission, allBranches: true, branchIds: [] }));
  return {
    ...sampleSession,
    permissions: held,
    can: (requirement) => meets(held, requirement),
  };
}

export const SessionContext = createContext<Session | null>(null);

export function useSession(): Session {
  const session = useContext(SessionContext);
  if (!session) {
    throw new Error("useSession() needs a <SessionContext> above it.");
  }
  return session;
}
