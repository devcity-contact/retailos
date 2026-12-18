// Signing in with e-mail and password (ADMA-01, A-01; POST /api/v1/auth/login, AUTN-07). The server
// answers in one of three ways the page handles here; any other refusal (wrong password, locked
// out, shop suspended) is thrown for the form to show.
import { ApiError, type createApiClient } from "@retailos/api-client";
import type { Auth } from "./AuthProvider";
import { profileSchema } from "./session";

type Api = ReturnType<typeof createApiClient>;

/** The account has two-step sign-in: send the code from the app, or a recovery code (AUTN-08). */
export const TWO_STEP_NEEDED = "AUTH-004";

export interface Credentials {
  email: string;
  password: string;
  totpCode?: string;
  recoveryCode?: string;
}

export type SignInOutcome =
  /** Signed in; the router takes them on. */
  | "signedIn"
  /** A code is needed, or the one sent was wrong or used before. */
  | "codeNeeded"
  /** Their role needs two-step sign-in and it isn't set up: the setup page is next. */
  | "setupNeeded";

export async function signIn(
  api: Api,
  auth: Auth,
  credentials: Credentials,
): Promise<SignInOutcome> {
  let data;
  try {
    ({ data } = await api.POST("/api/v1/auth/login", { body: credentials }));
  } catch (error) {
    if (error instanceof ApiError && error.problem.code === TWO_STEP_NEEDED) return "codeNeeded";
    throw error;
  }
  if (!data?.accessToken || !data.expiresAt) {
    // Not the server's answer, e.g. a proxy's error page.
    throw new Error("Sign-in answered without a token");
  }
  if (data.twoStepSetupRequired) {
    auth.setPendingSetup({ token: data.accessToken, email: credentials.email });
    return "setupNeeded";
  }
  const profile = profileSchema.parse({
    id: data.user?.id,
    fullName: data.user?.fullName,
    email: data.user?.email,
    tenantId: data.tenantId,
    branches: data.branches,
  });
  await auth.signedIn(data.accessToken, data.expiresAt, profile);
  return "signedIn";
}
