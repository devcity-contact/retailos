// Staff PIN sign-in on this register, online (REGA-04, R-02): who can sign in here
// (GET /api/v1/auth/pin/staff) and their PIN checked by the server (POST /api/v1/auth/pin), both as
// the register itself. The person's token stays in the main process, in memory only: a restart
// signs them out. The page learns who is signed in, never a token. Right after, it reads their
// permissions with their token (GET /api/v1/me) and keeps those held at this register's branch
// (REGA-06). Offline sign-in, with the synced PIN hashes, comes with PULL-06.
import { z } from "zod";
import { ServerError, type DeviceServer, type ServerProblem } from "./server.js";

export interface StaffMember {
  userId: string;
  fullName: string;
  roles: string[];
}

export interface SignedInPerson {
  userId: string;
  fullName: string;
  /** The permission keys they hold at this register's branch, e.g. device.manage. */
  permissions: string[];
}

export type SignInProblem =
  | ServerProblem
  /** Not 4 to 6 digits, or no such person picked. */
  | "PIN_FORMAT"
  /** The PIN is wrong (AUTH-010). */
  | "WRONG_PIN"
  /** Five wrong PINs: this register waits a few minutes (429). */
  | "LOCKED_OUT"
  /** They have no role at this register's branch (AUTH-014). */
  | "NOT_AT_THIS_BRANCH";

export type StaffResult =
  { ok: true; people: StaffMember[] } | { ok: false; problem: ServerProblem };

export type SignInResult =
  | { ok: true; person: SignedInPerson }
  | { ok: false; problem: SignInProblem; retryAfterSeconds?: number };

const staffList = z.array(
  z.object({
    userId: z.uuid(),
    fullName: z.string().min(1).max(200),
    roles: z.array(z.string().max(100)).max(50),
  }),
);

const signedIn = z.object({
  accessToken: z.string().min(1),
  expiresAt: z.string(),
  userId: z.uuid(),
  fullName: z.string().min(1).max(200),
});

const me = z.object({
  permissions: z
    .array(
      z.object({
        permission: z.string().max(100),
        allBranches: z.boolean(),
        branchIds: z.array(z.uuid()).max(1000),
      }),
    )
    .max(200),
});

const PIN = /^\d{4,6}$/;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export class PinSignIn {
  private session: (SignedInPerson & { token: string; expiresAt: number }) | undefined;

  /**
   * @param branchId this register's branch, from enrollment
   */
  constructor(
    private readonly server: () => DeviceServer | undefined,
    private readonly branchId: () => string | undefined,
    /** Whether this register is locked (REGA-07): then nobody signs in, and the server isn't asked. */
    private readonly locked: () => boolean = () => false,
  ) {}

  async staff(): Promise<StaffResult> {
    if (this.locked()) return { ok: false, problem: "DEVICE_LOCKED" };
    const server = this.server();
    if (!server) return { ok: false, problem: "NOT_ENROLLED" };
    try {
      const reply = await server.request<unknown>("GET", "/api/v1/auth/pin/staff");
      if (!reply.ok) return { ok: false, problem: "FAILED" };
      const people = staffList.safeParse(reply.body);
      return people.success ? { ok: true, people: people.data } : { ok: false, problem: "FAILED" };
    } catch (error) {
      return { ok: false, problem: error instanceof ServerError ? error.problem : "FAILED" };
    }
  }

  async signIn(userId: unknown, pin: unknown): Promise<SignInResult> {
    if (
      typeof userId !== "string" ||
      !UUID.test(userId) ||
      typeof pin !== "string" ||
      !PIN.test(pin)
    ) {
      return { ok: false, problem: "PIN_FORMAT" };
    }
    if (this.locked()) return { ok: false, problem: "DEVICE_LOCKED" };
    const server = this.server();
    if (!server) return { ok: false, problem: "NOT_ENROLLED" };
    try {
      const reply = await server.request<unknown>("POST", "/api/v1/auth/pin", { userId, pin });
      if (!reply.ok) {
        if (reply.status === 429) {
          return {
            ok: false,
            problem: "LOCKED_OUT",
            ...(reply.retryAfter ? { retryAfterSeconds: reply.retryAfter } : {}),
          };
        }
        if (reply.code === "AUTH-010") return { ok: false, problem: "WRONG_PIN" };
        if (reply.code === "AUTH-014") return { ok: false, problem: "NOT_AT_THIS_BRANCH" };
        return { ok: false, problem: "FAILED" };
      }
      const answer = signedIn.safeParse(reply.body);
      if (!answer.success) return { ok: false, problem: "FAILED" };
      const { accessToken, expiresAt, userId: id, fullName } = answer.data;
      const permissions = await this.permissionsHere(server, accessToken);
      if (!permissions) return { ok: false, problem: "FAILED" };
      this.session = {
        userId: id,
        fullName,
        permissions,
        token: accessToken,
        expiresAt: Date.parse(expiresAt),
      };
      return { ok: true, person: { userId: id, fullName, permissions } };
    } catch (error) {
      return { ok: false, problem: error instanceof ServerError ? error.problem : "FAILED" };
    }
  }

  /** Their permissions here, sorted; undefined if they can't be read. Nothing else is kept. */
  private async permissionsHere(server: DeviceServer, token: string) {
    const branch = this.branchId();
    const reply = await server.requestAs<unknown>(token, "GET", "/api/v1/me");
    const body = reply.ok ? me.safeParse(reply.body) : undefined;
    if (!branch || !body?.success) return undefined;
    return [
      ...new Set(
        body.data.permissions
          .filter((held) => held.allBranches || held.branchIds.includes(branch))
          .map((held) => held.permission),
      ),
    ].sort();
  }

  /** Who is signed in on this register now, if anyone. */
  person(): SignedInPerson | undefined {
    return (
      this.session && {
        userId: this.session.userId,
        fullName: this.session.fullName,
        permissions: this.session.permissions,
      }
    );
  }

  /** Whether the person signed in now holds this permission here. */
  holds(permission: string): SignedInPerson | undefined {
    const person = this.person();
    return person?.permissions.includes(permission) ? person : undefined;
  }

  signOut(): void {
    this.session = undefined;
  }
}
