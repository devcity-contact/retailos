// Unit tests (REGA-09): plain Node, since the package has no DOM.
import { defineConfig } from "vitest/config";

export default defineConfig({ test: { environment: "node" } });
