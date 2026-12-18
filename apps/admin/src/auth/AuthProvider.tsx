// Who is signed in, for the whole app (ADMA-01). On start the app tries the refresh cookie: with a
// session it gets a token and asks GET /api/v1/me who it belongs to; without one it shows sign-in.
// Sign-in, sign-out and a session that ends by itself (the cookie refused) all land here, and the
// router sends the user to the right page.
import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from "react";
import { api, session as defaultSession } from "./api";
import { profileSchema, type AuthSession, type Profile } from "./session";

export type AuthState =
  | { status: "starting" }
  | { status: "signedOut"; ended?: boolean }
  | { status: "signedIn"; profile: Profile };

/** Someone whose role needs two-step sign-in and who hasn't set it up (AUTN-08). */
export interface PendingSetup {
  /** Works only for /api/v1/auth/mfa/setup and /confirm; in memory only. */
  token: string;
  email: string;
}

/** What sign-in says first, after another page sent the person there (ADMA-01, ADMA-02). */
export interface LoginNotice {
  kind: "twoStepOn" | "passwordChanged" | "invitationAccepted";
  /** Filled in for them, when known. */
  email?: string;
}

export interface Auth {
  state: AuthState;
  /** After sign-in: keeps the token and shows the person. */
  signedIn: (accessToken: string, expiresAt: string, profile: Profile) => void;
  /** Revokes this sign-in on the server and forgets it here. */
  signOut: () => Promise<void>;
  pendingSetup: PendingSetup | null;
  setPendingSetup: (setup: PendingSetup | null) => void;
  /** Read once by the sign-in page, then cleared. */
  notice: LoginNotice | null;
  setNotice: (notice: LoginNotice | null) => void;
}

/** Exported for tests, which give a made-up Auth (testing.ts). */
export const AuthContext = createContext<Auth | null>(null);

export interface AuthProviderProps {
  children: ReactNode;
  /** Another session and profile loader, in tests. */
  session?: AuthSession;
  loadProfile?: () => Promise<Profile | null>;
}

async function profileFromServer(): Promise<Profile | null> {
  const { data } = await api.GET("/api/v1/me");
  const parsed = profileSchema.safeParse(data);
  return parsed.success ? parsed.data : null;
}

export function AuthProvider({
  children,
  session = defaultSession,
  loadProfile = profileFromServer,
}: AuthProviderProps) {
  const [state, setState] = useState<AuthState>({ status: "starting" });
  const [pendingSetup, setPendingSetup] = useState<PendingSetup | null>(null);
  const [notice, setNotice] = useState<LoginNotice | null>(null);

  useEffect(() => {
    let cancelled = false;
    async function start() {
      let profile: Profile | null;
      try {
        profile = (await session.refresh()) ? await loadProfile() : null;
      } catch {
        profile = null;
      }
      if (cancelled) return;
      if (!profile) session.forget();
      setState(profile ? { status: "signedIn", profile } : { status: "signedOut" });
    }
    void start();
    const stop = session.onEnded(() => setState({ status: "signedOut", ended: true }));
    return () => {
      cancelled = true;
      stop();
    };
  }, [session, loadProfile]);

  const signedIn = useCallback(
    (accessToken: string, expiresAt: string, profile: Profile) => {
      session.keep(accessToken, expiresAt);
      setPendingSetup(null);
      setState({ status: "signedIn", profile });
    },
    [session],
  );

  const signOut = useCallback(async () => {
    try {
      await api.POST("/api/v1/auth/logout");
    } catch {
      // Signed out here either way; the server's refresh token runs out by itself.
    }
    session.forget();
    setState({ status: "signedOut" });
  }, [session]);

  const auth = useMemo<Auth>(
    () => ({ state, signedIn, signOut, pendingSetup, setPendingSetup, notice, setNotice }),
    [state, signedIn, signOut, pendingSetup, notice],
  );
  return <AuthContext value={auth}>{children}</AuthContext>;
}

export function useAuth(): Auth {
  const auth = useContext(AuthContext);
  if (!auth) {
    throw new Error("useAuth() needs an <AuthProvider> above it.");
  }
  return auth;
}
