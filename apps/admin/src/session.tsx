// Who is signed in and which branches they may see (WEB-06), for the shell: from sign-in or GET
// /api/v1/me (ADMA-01, auth/AuthProvider). Roles and permissions join with ADMA-04. Nothing here is
// a permission check: the server checks every request (../Doc/security.html).
import { createContext, useContext } from "react";
import type { Profile } from "./auth/session";

export interface Branch {
  /** Stable short code, e.g. CMB01; also part of receipt numbers (INV-06). */
  code: string;
  name: string;
}

export interface Session {
  user: { name: string; email: string };
  branches: Branch[];
  /** Signs out on the server and here, then shows sign-in. */
  signOut: () => void;
}

/** The shell's view of the signed-in person. */
export function sessionFrom(profile: Profile, signOut: () => void): Session {
  return {
    user: { name: profile.fullName, email: profile.email },
    branches: profile.branches.map(({ code, name }) => ({ code, name })),
    signOut,
  };
}

/** A made-up session for tests and the component gallery. */
export const sampleSession: Session = {
  user: { name: "Sachini Kumari", email: "sachini@example.lk" },
  branches: [
    { code: "CMB01", name: "Colombo 03" },
    { code: "KDY01", name: "Kandy" },
    { code: "GAL01", name: "Galle" },
  ],
  signOut: () => undefined,
};

export const SessionContext = createContext<Session | null>(null);

export function useSession(): Session {
  const session = useContext(SessionContext);
  if (!session) {
    throw new Error("useSession() needs a <SessionContext> above it.");
  }
  return session;
}
