// A stand-in for the RetailOS server in the shell's e2e tests (REGA-03 to REGA-05): enrollment, the
// device token (whose assertion it checks against the enrolled public key, as DEVC-04 does), the
// staff list, PIN sign-in, the person's permissions and the heartbeat. One real HTTP server on a free port; the shell calls it from its main
// process as it would the real one.
import { createPublicKey, verify } from "node:crypto";
import { createServer, type IncomingMessage, type ServerResponse } from "node:http";
import type { AddressInfo } from "node:net";

export const IDS = {
  device: "0193f6c2-0000-7000-8000-0000000000d1",
  tenant: "0193f6c2-0000-7000-8000-0000000000aa",
  register: "0193f6c2-0000-7000-8000-0000000000c1",
  branch: "0193f6c2-0000-7000-8000-0000000000b1",
  sachini: "0193f6c2-0000-7000-8000-000000000001",
  nimal: "0193f6c2-0000-7000-8000-000000000002",
};

export const CODE = "K7QM3XZP9WTB";
export const PIN = "4831";
/** Nimal is a manager: device.manage at the register's branch (REGA-06). */
export const MANAGER_PIN = "2580";

export interface Seen {
  enrolled: { code: string; publicKey: string; platform: string }[];
  assertions: { valid: boolean; claims: Record<string, unknown> }[];
  pins: { userId: string; pin: string; deviceToken: string | undefined }[];
  heartbeats: { body: Record<string, unknown>; appVersion: string | undefined }[];
}

function send(response: ServerResponse, status: number, body?: unknown) {
  response.writeHead(status, {
    "content-type": status < 300 ? "application/json" : "application/problem+json",
  });
  response.end(body === undefined ? undefined : JSON.stringify(body));
}

const problem = (status: number, code: string) => ({ title: code, status, code });

async function read(request: IncomingMessage): Promise<Record<string, string>> {
  let body = "";
  for await (const chunk of request) body += String(chunk);
  return body ? (JSON.parse(body) as Record<string, string>) : {};
}

/** Whether a device assertion is signed by `publicKey`, and its claims. */
function check(assertion: string, publicKey: string) {
  const [header = "", claims = "", signature = ""] = assertion.split(".");
  const key = createPublicKey({
    key: Buffer.from(publicKey, "base64"),
    format: "der",
    type: "spki",
  });
  const valid = verify(
    "sha256",
    Buffer.from(`${header}.${claims}`),
    { key, dsaEncoding: "ieee-p1363" },
    Buffer.from(signature, "base64url"),
  );
  return {
    valid,
    claims: JSON.parse(Buffer.from(claims, "base64url").toString()) as Record<string, unknown>,
  };
}

export async function fakeServer() {
  const seen: Seen = { enrolled: [], assertions: [], pins: [], heartbeats: [] };
  let publicKey: string | undefined;
  /** What the heartbeat answers (the minimum app version, whether it answers), and a lock. */
  const settings = { minimumAppVersion: null as string | null, down: false, locked: false };

  const server = createServer((request, response) => {
    void (async () => {
      const body = await read(request);
      const path = request.url ?? "";
      if (request.method === "POST" && path === "/api/v1/devices/enroll") {
        seen.enrolled.push(body as unknown as Seen["enrolled"][number]);
        if (body["code"] !== CODE) return send(response, 400, problem(400, "DEV-001"));
        publicKey = body["publicKey"];
        return send(response, 201, {
          deviceId: IDS.device,
          tenantId: IDS.tenant,
          registerId: IDS.register,
          registerCode: "R01",
          branchId: IDS.branch,
          branchCode: "GAL01",
          nextReceiptSeq: 1,
        });
      }
      // The server away: no answer the register can use, for anything but enrollment.
      if (settings.down) return send(response, 503, problem(503, "SYS-001"));
      // A locked device is refused everywhere, its own token included (DEVC-06).
      if (settings.locked) return send(response, 403, problem(403, "DEV-002"));
      if (request.method === "POST" && path === `/api/v1/devices/${IDS.device}/token`) {
        const result = publicKey
          ? check(body["assertion"] ?? "", publicKey)
          : { valid: false, claims: {} };
        seen.assertions.push(result);
        if (!result.valid) return send(response, 401, problem(401, "AUTH-001"));
        return send(response, 200, {
          accessToken: "device-token",
          expiresAt: new Date(Date.now() + 600_000).toISOString(),
        });
      }
      const deviceToken =
        request.headers.authorization === "Bearer device-token" &&
        request.headers["x-device-id"] === IDS.device;
      if (request.method === "GET" && path === "/api/v1/auth/pin/staff") {
        if (!deviceToken) return send(response, 401, problem(401, "AUTH-001"));
        return send(response, 200, [
          { userId: IDS.nimal, fullName: "Nimal Perera", roles: ["Manager"] },
          { userId: IDS.sachini, fullName: "Sachini Kumari", roles: ["Cashier"] },
        ]);
      }
      if (request.method === "POST" && path === "/api/v1/auth/pin") {
        seen.pins.push({
          userId: body["userId"] ?? "",
          pin: body["pin"] ?? "",
          deviceToken: request.headers.authorization,
        });
        if (!deviceToken) return send(response, 401, problem(401, "AUTH-001"));
        const nimal = body["userId"] === IDS.nimal && body["pin"] === MANAGER_PIN;
        if (!nimal && (body["userId"] !== IDS.sachini || body["pin"] !== PIN)) {
          return send(response, 401, problem(401, "AUTH-010"));
        }
        return send(response, 200, {
          accessToken: nimal ? "nimal-token" : "sachini-token",
          expiresAt: new Date(Date.now() + 600_000).toISOString(),
          userId: nimal ? IDS.nimal : IDS.sachini,
          fullName: nimal ? "Nimal Perera" : "Sachini Kumari",
        });
      }
      if (request.method === "GET" && path === "/api/v1/me") {
        // A person's token on this register, with its id.
        if (request.headers["x-device-id"] !== IDS.device) {
          return send(response, 401, problem(401, "AUTH-001"));
        }
        const here = { allBranches: false, branchIds: [IDS.branch] };
        if (request.headers.authorization === "Bearer nimal-token") {
          return send(response, 200, {
            permissions: [
              { permission: "device.manage", ...here },
              { permission: "sale.create", ...here },
            ],
          });
        }
        if (request.headers.authorization === "Bearer sachini-token") {
          return send(response, 200, { permissions: [{ permission: "sale.create", ...here }] });
        }
        return send(response, 401, problem(401, "AUTH-001"));
      }
      if (request.method === "POST" && path === "/sync/v1/heartbeat") {
        if (!deviceToken) return send(response, 401, problem(401, "AUTH-001"));
        seen.heartbeats.push({
          body,
          appVersion: request.headers["x-app-version"] as string | undefined,
        });
        return send(response, 200, {
          minimumAppVersion: settings.minimumAppVersion,
          serverTime: new Date().toISOString(),
          commands: [],
        });
      }
      send(response, 404, problem(404, "REQ-001"));
    })();
  });
  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  return {
    url: `http://localhost:${(server.address() as AddressInfo).port}`,
    seen,
    settings,
    close: () => new Promise((resolve) => server.close(resolve)),
  };
}
