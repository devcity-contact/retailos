// Who is signed in, for tests that render pages without a server (ADMA-01).
import type { Auth, AuthState } from "./AuthProvider";
import type { Profile } from "./session";

export const sampleProfile: Profile = {
  id: "0193f6c2-0000-7000-8000-000000000001",
  fullName: "Sachini Kumari",
  email: "sachini@example.lk",
  tenantId: "0193f6c2-0000-7000-8000-0000000000aa",
  branches: [
    { id: "0193f6c2-0000-7000-8000-0000000000b1", code: "CMB01", name: "Colombo 03" },
    { id: "0193f6c2-0000-7000-8000-0000000000b2", code: "KDY01", name: "Kandy" },
    { id: "0193f6c2-0000-7000-8000-0000000000b3", code: "GAL01", name: "Galle" },
  ],
};

/** An Auth in the given state whose actions do nothing. */
export function fakeAuth(
  state: AuthState = { status: "signedIn", profile: sampleProfile },
  overrides: Partial<Auth> = {},
): Auth {
  return {
    state,
    signedIn: () => Promise.resolve(),
    signOut: () => Promise.resolve(),
    pendingSetup: null,
    setPendingSetup: () => undefined,
    notice: null,
    setNotice: () => undefined,
    ...overrides,
  };
}
