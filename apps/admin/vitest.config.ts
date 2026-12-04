// Component tests (WEB-07): Vitest with Testing Library in happy-dom. The browser tests of the built
// app are Playwright's (playwright.config.ts, e2e/).
import { defineConfig } from "vitest/config";

export default defineConfig({
  test: {
    environment: "happy-dom",
    include: ["src/**/*.test.{ts,tsx}"],
    setupFiles: ["./src/test-setup.ts"],
  },
});
