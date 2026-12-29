// The screenshot run (training, ../Doc/user-guide.html): starts the real Windows register against
// the e2e stand-in server, walks each user story, and saves a picture of each step into the Doc
// repository next to this one (../Doc/assets/screens/register), or SCREENSHOTS_DIR. Not part of CI:
// build the UI and the shell, then `pnpm --filter @retailos/register-electron screenshots`.
import { defineConfig } from "@playwright/test";

export default defineConfig({
  testDir: "./screenshots",
  workers: 1,
  reporter: "list",
});
