// Runs before every test file (vitest.config.ts): jest-dom's matchers, and after each test a clean
// page, storage, theme and English.
import "@testing-library/jest-dom/vitest";
import { cleanup } from "@testing-library/react";
import { afterEach } from "vitest";
import { i18n } from "./i18n";

afterEach(async () => {
  cleanup();
  localStorage.clear();
  delete document.documentElement.dataset["theme"];
  await i18n.changeLanguage("en");
});
