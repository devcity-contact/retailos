// Runs before every test file (vitest.config.ts): jest-dom's matchers and a clean page after each test.
import "@testing-library/jest-dom/vitest";
import { cleanup } from "@testing-library/react";
import { afterEach } from "vitest";
import "./i18n";

afterEach(() => {
  cleanup();
  localStorage.clear();
});
