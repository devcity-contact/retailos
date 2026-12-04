// Unit tests (WEB-07): Vitest in happy-dom, for localStorage, navigator and <html lang>.
import { defineConfig } from "vitest/config";

export default defineConfig({
  test: {
    environment: "happy-dom",
  },
});
