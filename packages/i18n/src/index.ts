// UI text in English, Sinhala and Tamil (WEB-04, ../Doc/dev-guide.html#ts). Every user-visible string is
// t("key"), with the key in en.json, si.json and ta.json at the root of this package. Keys are typed
// from en.json, so t("a.missing.key") is a type error; tools/i18n-keys.test.js checks that Sinhala and
// Tamil have every key, with the same {{placeholders}} and every plural form their language needs.
import i18next, { type i18n, type ParseKeys } from "i18next";
import { initReactI18next } from "react-i18next";
import en from "../en.json";
import si from "../si.json";
import ta from "../ta.json";

export { Trans, useTranslation } from "react-i18next";
export type { i18n } from "i18next";

/** Any key in en.json, e.g. "admin.dashboard.title": for a key passed around before t() reads it. */
export type TranslationKey = ParseKeys;

/** The UI languages, in switcher order (EN | සිං | தமி, as in the prototype). Each name is in its own
 * script and never translated. */
export const LANGUAGES = [
  { code: "en", name: "English", short: "EN" },
  { code: "si", name: "සිංහල", short: "සිං" },
  { code: "ta", name: "தமிழ்", short: "தமி" },
] as const;

export type Language = (typeof LANGUAGES)[number]["code"];

/** English is the default and the fallback for a missing key, as on the server (SET-14). */
export const DEFAULT_LANGUAGE: Language = "en";

const STORAGE_KEY = "retailos.language";

export const resources = {
  en: { translation: en },
  si: { translation: si },
  ta: { translation: ta },
} as const;

declare module "i18next" {
  interface CustomTypeOptions {
    defaultNS: "translation";
    resources: { translation: typeof en };
  }
}

export function isLanguage(value: unknown): value is Language {
  return LANGUAGES.some(({ code }) => code === value);
}

/**
 * The language to start in: the one picked on this device, else the first of the browser's languages
 * we have (si-LK counts as si), else English. A signed-in user's own setting (A-90) replaces it later.
 */
export function detectLanguage(): Language {
  const saved = globalThis.localStorage?.getItem(STORAGE_KEY);
  if (isLanguage(saved)) {
    return saved;
  }
  for (const tag of globalThis.navigator?.languages ?? []) {
    const base = tag.split("-")[0]?.toLowerCase();
    if (isLanguage(base)) {
      return base;
    }
  }
  return DEFAULT_LANGUAGE;
}

/**
 * Starts i18next for React, synchronously: the texts are bundled, so the first render is already
 * translated. Call once, before rendering. Keeps <html lang> in step, which picks the line height
 * and lets screen readers use the right voice.
 */
export function createI18n(language: Language = detectLanguage()): i18n {
  const instance = i18next.createInstance();
  instance.on("languageChanged", (lng) => {
    if (globalThis.document) {
      document.documentElement.lang = lng;
    }
  });
  void instance.use(initReactI18next).init({
    resources,
    lng: language,
    fallbackLng: DEFAULT_LANGUAGE,
    supportedLngs: LANGUAGES.map(({ code }) => code),
    initAsync: false,
    // React already escapes text it renders.
    interpolation: { escapeValue: false },
    returnNull: false,
  });
  return instance;
}

/** Switches the UI language and remembers it on this device. */
export async function setLanguage(instance: i18n, language: Language): Promise<void> {
  globalThis.localStorage?.setItem(STORAGE_KEY, language);
  await instance.changeLanguage(language);
}
