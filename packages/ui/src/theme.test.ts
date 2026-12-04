import { expect, it } from "vitest";
import { applyTheme, effectiveTheme, storedTheme } from "./theme";

it("follows the system until a theme is picked", () => {
  expect(storedTheme()).toBe("system");
  applyTheme();
  expect(document.documentElement.dataset["theme"]).toBeUndefined();
});

it("keeps a picked theme on the device and shows it", () => {
  applyTheme("dark");
  expect(document.documentElement.dataset["theme"]).toBe("dark");
  expect(storedTheme()).toBe("dark");
  expect(effectiveTheme()).toBe("dark");
});

it("goes back to the system's choice", () => {
  applyTheme("light");
  applyTheme("system");
  expect(storedTheme()).toBe("system");
  expect(document.documentElement.dataset["theme"]).toBeUndefined();
});
