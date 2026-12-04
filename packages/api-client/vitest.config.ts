// Unit tests (WEB-07): Vitest in Node, which has fetch's Response built in.
import { defineConfig } from "vitest/config";

export default defineConfig({
  test: {
    environment: "node",
  },
});
