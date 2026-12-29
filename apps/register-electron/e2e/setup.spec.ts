// R-01 Device setup (REGA-03) in the real app: the code typed on screen, the key pair made in the
// main process, POST /api/v1/devices/enroll answered by a stand-in server, and the enrollment kept
// in the encrypted database across a restart.
import { expect, test } from "@playwright/test";
import { createServer, type Server } from "node:http";
import type { AddressInfo } from "node:net";
import { launch, newDataDir, removeDataDir } from "./launch.js";

interface Received {
  code: string;
  publicKey: string;
  platform: string;
}

let server: Server;
let api: string;
const received: Received[] = [];

test.beforeAll(async () => {
  server = createServer((request, response) => {
    let body = "";
    request.on("data", (chunk: Buffer) => (body += chunk.toString()));
    request.on("end", () => {
      if (request.method !== "POST" || request.url !== "/api/v1/devices/enroll") {
        response.writeHead(404).end();
        return;
      }
      const sent = JSON.parse(body) as Received;
      received.push(sent);
      const ok = sent.code === "K7QM3XZP9WTB";
      response.writeHead(ok ? 201 : 400, {
        "content-type": ok ? "application/json" : "application/problem+json",
      });
      response.end(
        JSON.stringify(
          ok
            ? {
                deviceId: "0193f6c2-0000-7000-8000-0000000000d1",
                tenantId: "0193f6c2-0000-7000-8000-0000000000aa",
                registerId: "0193f6c2-0000-7000-8000-0000000000c1",
                registerCode: "R01",
                branchId: "0193f6c2-0000-7000-8000-0000000000b1",
                branchCode: "GAL01",
                nextReceiptSeq: 1,
              }
            : { title: "Enrollment code not valid", status: 400, code: "DEV-001" },
        ),
      );
    });
  });
  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  api = `http://localhost:${(server.address() as AddressInfo).port}`;
});

test.afterAll(async () => {
  await new Promise((resolve) => server.close(resolve));
});

test("a new register enrolls with its code, and stays enrolled", async () => {
  const dir = newDataDir();
  const first = await launch(dir, api);
  const { page } = first;
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Set up this register");

  await page.getByLabel("Enrollment code").fill("k7qm-3xzp-9wbb");
  await page.getByRole("button", { name: "Enroll this register" }).click();
  await expect(page.getByRole("alert")).toContainText("That code doesn't work");

  await page.getByLabel("Enrollment code").fill("K7QM-3XZP-9WTB");
  await page.getByRole("button", { name: "Enroll this register" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("GAL01-R01 is set up");

  const last = received.at(-1);
  expect(last).toMatchObject({ code: "K7QM3XZP9WTB", platform: "WINDOWS" });
  // A P-256 SubjectPublicKeyInfo is 91 bytes.
  expect(Buffer.from(last?.publicKey ?? "", "base64")).toHaveLength(91);
  await first.app.close();

  const again = await launch(dir, api);
  await expect(again.page.getByRole("heading", { level: 1 })).toHaveText("GAL01-R01 is set up");
  await again.app.close();
  removeDataDir(dir);
});
