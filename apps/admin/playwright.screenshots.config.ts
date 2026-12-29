// The screenshot run (training, ../Doc/user-guide.html): walks each built feature's user story on
// the production build, against the same made-up API as the e2e tests, and saves a picture of each
// step into the Doc repository next to this one (../Doc/assets/screens/admin), or SCREENSHOTS_DIR.
// Not part of CI: run it after a feature is built, `pnpm --filter admin build && pnpm --filter admin
// screenshots`, and commit the pictures in POS-Doc.
import { defineConfig, devices } from "@playwright/test";

const channel = process.env["PLAYWRIGHT_CHANNEL"];
// The made-up API answers the e2e server's origin, so this uses the same port (not both at once).
const port = 4173;

export default defineConfig({
  testDir: "./screenshots",
  fullyParallel: false,
  workers: 1,
  reporter: "list",
  use: {
    baseURL: `http://localhost:${port}`,
    ...devices["Desktop Chrome"],
    viewport: { width: 1280, height: 800 },
    colorScheme: "light",
    locale: "en-GB",
    timezoneId: "Asia/Colombo",
    ...(channel ? { channel } : {}),
  },
  webServer: {
    command: `vite preview --port ${port} --strictPort`,
    url: `http://localhost:${port}`,
    reuseExistingServer: true,
  },
});
