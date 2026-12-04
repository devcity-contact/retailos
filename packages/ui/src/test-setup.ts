// Runs before every test file in this package (vitest.config.ts): jest-dom's matchers
// (toBeInTheDocument …), the UI texts in English, and a clean page and storage after each test.
import "@testing-library/jest-dom/vitest";
import { createI18n } from "@retailos/i18n";
import { cleanup } from "@testing-library/react";
import { afterEach } from "vitest";

createI18n("en");

afterEach(() => {
  cleanup();
  localStorage.clear();
  delete document.documentElement.dataset["theme"];
});
