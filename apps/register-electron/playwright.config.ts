// The Windows shell, started for real (REGA-01): Playwright launches Electron on the built main
// process and the register UI's build. Build both first: `pnpm --filter register build` and
// `pnpm --filter register-electron build`. On Linux CI it runs under xvfb.
import { defineConfig } from "@playwright/test";

export default defineConfig({
  testDir: "./e2e",
  forbidOnly: Boolean(process.env["CI"]),
  retries: process.env["CI"] ? 1 : 0,
  workers: 1,
  reporter: process.env["CI"] ? [["list"], ["html", { open: "never" }]] : "list",
  use: { trace: "retain-on-failure" },
});
