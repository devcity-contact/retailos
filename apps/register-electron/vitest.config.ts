// Unit tests of the shell's rules (REGA-01), in Node: they need no Electron. e2e/ starts the real app.
import { defineConfig } from "vitest/config";

export default defineConfig({
  test: { include: ["src/**/*.test.ts"], environment: "node" },
});
