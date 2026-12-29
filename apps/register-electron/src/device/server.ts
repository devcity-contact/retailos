// The register's calls to the server as itself (REGA-04): a device token for each, got by signing a
// short assertion with the private key kept at enrollment (DEVC-04). The key never leaves the main
// process; the token lives in memory only and is refreshed a minute before it runs out.
import { createPrivateKey, randomUUID, sign } from "node:crypto";
import type { Database } from "better-sqlite3-multiple-ciphers";

/** Why a call to the server didn't work; the register UI says what to do for each. */
export type ServerProblem =
  /** No answer: no internet, or the server is away. */
  | "OFFLINE"
  /** The device is locked or retired, or its register turned off (DEV-002). */
  | "DEVICE_LOCKED"
  /** This app is older than the server supports (DEV-004). */
  | "APP_TOO_OLD"
  /** The server doesn't know this device any more (AUTH-001 for its assertion). */
  | "NOT_ENROLLED"
  | "FAILED";

export class ServerError extends Error {
  constructor(readonly problem: ServerProblem) {
    super(problem);
    this.name = "ServerError";
  }
}

interface Identity {
  deviceId: string;
  tenantId: string;
  privateKey: Buffer;
}

function identity(db: Database): Identity | undefined {
  const row = db
    .prepare("select device_id, tenant_id, private_key from device_identity where id = 1")
    .get() as { device_id: string; tenant_id: string; private_key: Buffer } | undefined;
  return row && { deviceId: row.device_id, tenantId: row.tenant_id, privateKey: row.private_key };
}

const base64url = (data: Buffer | string) => Buffer.from(data).toString("base64url");

/** The JWT the device signs for its token: ES256, one minute, used once. */
export function assertion(device: Identity, now: Date): string {
  const header = base64url(JSON.stringify({ alg: "ES256", typ: "JWT" }));
  const iat = Math.floor(now.getTime() / 1000);
  const claims = base64url(
    JSON.stringify({
      iss: device.deviceId,
      tid: device.tenantId,
      aud: "retailos",
      iat,
      exp: iat + 60,
      jti: randomUUID(),
    }),
  );
  const key = createPrivateKey({ key: device.privateKey, format: "der", type: "pkcs8" });
  // JWS wants the signature as r || s, not DER.
  const signature = sign("sha256", Buffer.from(`${header}.${claims}`), {
    key,
    dsaEncoding: "ieee-p1363",
  });
  return `${header}.${claims}.${base64url(signature)}`;
}

export interface ServerDeps {
  db: Database;
  api: string;
  appVersion: string;
  fetch?: typeof fetch;
  now?: () => Date;
  /** The server refused this device (DEV-002): it is locked, replaced or turned off (REGA-07). */
  onRefused?: () => void;
  /** The server issued it a device token: it may be used. */
  onAdmitted?: () => void;
}

/** The server's answer to a call as this register: what it sent back, or why it refused. */
export type Reply<T> =
  | { ok: true; status: number; body: T }
  | { ok: false; status: number; code?: string; retryAfter?: number };

/** A refusal's problem code, if it has one. */
async function problemCode(response: Response): Promise<string | undefined> {
  const body = (await response.json().catch(() => null)) as { code?: unknown } | null;
  return typeof body?.code === "string" ? body.code : undefined;
}

/** What a refusal about the device itself, or a server error, stands for; undefined otherwise. */
function deviceProblem(status: number, code: string | undefined): ServerProblem | undefined {
  if (code === "DEV-002") return "DEVICE_LOCKED";
  if (code === "DEV-004") return "APP_TOO_OLD";
  if (status >= 500) return "OFFLINE";
  return undefined;
}

export class DeviceServer {
  private token: { value: string; expiresAt: number } | undefined;
  private readonly send: typeof fetch;
  private readonly now: () => Date;

  constructor(private readonly deps: ServerDeps) {
    this.send = deps.fetch ?? fetch;
    this.now = deps.now ?? (() => new Date());
  }

  private async call(url: string, init: RequestInit): Promise<Response> {
    try {
      return await this.send(url, {
        ...init,
        headers: {
          accept: "application/json",
          "x-app-version": this.deps.appVersion,
          ...(init.headers as Record<string, string>),
        },
        signal: AbortSignal.timeout(15_000),
      });
    } catch {
      throw new ServerError("OFFLINE");
    }
  }

  /** Forgets the token, so the next call signs for one, and says the device was refused. */
  private refused(): void {
    this.token = undefined;
    this.deps.onRefused?.();
  }

  /** This register's own token, from memory or newly signed for. */
  async deviceToken(): Promise<{ token: string; deviceId: string }> {
    const device = identity(this.deps.db);
    if (!device) throw new ServerError("NOT_ENROLLED");
    if (this.token && this.token.expiresAt - this.now().getTime() > 60_000) {
      device.privateKey.fill(0);
      return { token: this.token.value, deviceId: device.deviceId };
    }
    let signed: string;
    try {
      signed = assertion(device, this.now());
    } finally {
      device.privateKey.fill(0);
    }
    const response = await this.call(`${this.deps.api}/api/v1/devices/${device.deviceId}/token`, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ assertion: signed }),
    });
    if (!response.ok) {
      const code = await problemCode(response);
      const problem = deviceProblem(response.status, code);
      if (problem === "DEVICE_LOCKED") this.refused();
      throw new ServerError(problem ?? (response.status === 401 ? "NOT_ENROLLED" : "FAILED"));
    }
    const body = (await response.json().catch(() => null)) as {
      accessToken?: unknown;
      expiresAt?: unknown;
    } | null;
    if (typeof body?.accessToken !== "string" || typeof body.expiresAt !== "string") {
      throw new ServerError("FAILED");
    }
    this.token = { value: body.accessToken, expiresAt: Date.parse(body.expiresAt) };
    this.deps.onAdmitted?.();
    return { token: body.accessToken, deviceId: device.deviceId };
  }

  /**
   * A call as this register, with its token and device id. A refusal about the device, a server
   * error or no answer throws a ServerError; any other refusal is the reply, for the caller to read.
   */
  async request<T>(method: string, path: string, body?: unknown): Promise<Reply<T>> {
    const { token, deviceId } = await this.deviceToken();
    return this.answer<T>(token, deviceId, method, path, body);
  }

  /**
   * A call as a person signed in on this register (REGA-06), with their token, which is bound to
   * this device and so comes with its id. Refusals as for request().
   */
  async requestAs<T>(
    personToken: string,
    method: string,
    path: string,
    body?: unknown,
  ): Promise<Reply<T>> {
    const device = identity(this.deps.db);
    if (!device) throw new ServerError("NOT_ENROLLED");
    device.privateKey.fill(0);
    return this.answer<T>(personToken, device.deviceId, method, path, body, false);
  }

  private async answer<T>(
    token: string,
    deviceId: string,
    method: string,
    path: string,
    body: unknown,
    asDevice = true,
  ): Promise<Reply<T>> {
    const response = await this.call(`${this.deps.api}${path}`, {
      method,
      headers: {
        authorization: `Bearer ${token}`,
        "x-device-id": deviceId,
        ...(body === undefined ? {} : { "content-type": "application/json" }),
      },
      ...(body === undefined ? {} : { body: JSON.stringify(body) }),
    });
    if (response.ok) {
      return { ok: true, status: response.status, body: (await response.json()) as T };
    }
    const code = await problemCode(response);
    const problem = deviceProblem(response.status, code);
    if (problem === "DEVICE_LOCKED") this.refused();
    if (problem) throw new ServerError(problem);
    // A device token the server no longer takes: sign for a new one next time.
    if (response.status === 401 && asDevice) this.token = undefined;
    const retryAfter = Number(response.headers.get("retry-after")) || undefined;
    return {
      ok: false,
      status: response.status,
      ...(code ? { code } : {}),
      ...(retryAfter ? { retryAfter } : {}),
    };
  }
}
