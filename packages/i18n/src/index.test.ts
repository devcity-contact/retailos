import { afterEach, describe, expect, it, vi } from "vitest";
import { createI18n, detectLanguage, setLanguage } from "./index";

afterEach(() => {
  localStorage.clear();
  vi.unstubAllGlobals();
});

function browserLanguages(...languages: string[]) {
  vi.stubGlobal("navigator", { ...navigator, languages });
}

describe("detectLanguage", () => {
  it("uses the language picked on this device", () => {
    localStorage.setItem("retailos.language", "ta");
    browserLanguages("si-LK");
    expect(detectLanguage()).toBe("ta");
  });

  it("ignores a saved value that isn't a language", () => {
    localStorage.setItem("retailos.language", "fr");
    browserLanguages("en-GB");
    expect(detectLanguage()).toBe("en");
  });

  it("takes the browser's first language we have; si-LK counts as si", () => {
    browserLanguages("fr-FR", "si-LK", "en");
    expect(detectLanguage()).toBe("si");
  });

  it("falls back to English", () => {
    browserLanguages("fr-FR", "de");
    expect(detectLanguage()).toBe("en");
  });
});

describe("createI18n", () => {
  it("starts translated, with <html lang> set", () => {
    const i18n = createI18n("si");
    expect(i18n.t("ui.close")).toBe("වසන්න");
    expect(document.documentElement.lang).toBe("si");
  });

  it("falls back to English for a key a language lacks", () => {
    const i18n = createI18n("ta");
    i18n.addResource("en", "translation", "only.english", "Only in English");
    expect(i18n.t("only.english" as "ui.close")).toBe("Only in English");
  });

  it("puts plural forms together", () => {
    const i18n = createI18n("en");
    expect(i18n.t("form.tooShort", { count: 1 })).toBe("Use at least 1 character");
    expect(i18n.t("form.tooShort", { count: 3 })).toBe("Use at least 3 characters");
  });
});

it("setLanguage switches, updates <html lang> and remembers the choice", async () => {
  const i18n = createI18n("en");
  await setLanguage(i18n, "ta");
  expect(i18n.t("ui.close")).toBe("மூடு");
  expect(document.documentElement.lang).toBe("ta");
  expect(localStorage.getItem("retailos.language")).toBe("ta");
});
