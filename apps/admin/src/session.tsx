// Who is signed in and which branches they may see (WEB-06). Sign-in (the AUTN tasks) will load this
// from the API; until then the app shows the sample session below, so the shell can be built and
// tried. Nothing here is a permission check: the server checks every request (../Doc/security.html).
import { createContext, useContext } from "react";

export interface Branch {
  /** Stable short code, e.g. CMB01; also part of receipt numbers (INV-06). */
  code: string;
  name: string;
}

export interface Session {
  user: { name: string; role: string };
  branches: Branch[];
}

export const sampleSession: Session = {
  user: { name: "Sachini Kumari", role: "Owner" },
  branches: [
    { code: "CMB01", name: "Colombo 03" },
    { code: "KDY01", name: "Kandy" },
    { code: "GAL01", name: "Galle" },
  ],
};

export const SessionContext = createContext<Session | null>(null);

export function useSession(): Session {
  const session = useContext(SessionContext);
  if (!session) {
    throw new Error("useSession() needs a <SessionContext> above it.");
  }
  return session;
}
