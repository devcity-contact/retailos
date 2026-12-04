// End-to-end tests (WEB-07): Playwright drives the production build (`vite preview`), on a desktop and
// a phone screen. Build first: `pnpm --filter admin build && pnpm --filter admin e2e`.
// CI uses Playwright's own Chromium. Locally, PLAYWRIGHT_CHANNEL=msedge (or chrome) uses the browser
// already installed instead of downloading one.
import { defineConfig, devices } from "@playwright/test";

const ci = Boolean(process.env["CI"]);
const channel = process.env["PLAYWRIGHT_CHANNEL"];
const port = 4173;

export default defineConfig({
  testDir: "./e2e",
  fullyParallel: true,
  forbidOnly: ci,
  retries: ci ? 1 : 0,
  reporter: ci ? [["list"], ["html", { open: "never" }]] : "list",
  use: {
    baseURL: `http://localhost:${port}`,
    trace: "retain-on-failure",
  },
  webServer: {
    command: `vite preview --port ${port} --strictPort`,
    url: `http://localhost:${port}`,
    reuseExistingServer: !ci,
  },
  projects: [
    {
      name: "desktop",
      use: {
        ...devices["Desktop Chrome"],
        viewport: { width: 1366, height: 768 },
        ...(channel ? { channel } : {}),
      },
    },
    { name: "phone", use: { ...devices["Pixel 7"], ...(channel ? { channel } : {}) } },
  ],
});
