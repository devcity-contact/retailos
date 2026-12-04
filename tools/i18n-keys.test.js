// The CI check for UI text (WEB-04). Run with `pnpm lint:rules`. English (en.json) is the reference:
// - Sinhala and Tamil have every English key and no others;
// - each text keeps the same {{placeholders}} (and {placeholders} that components fill in);
// - a plural (key_one, key_other …) has every form the language needs (Intl.PluralRules);
// - every text is a non-empty string, and review.json lists only keys that exist.
// A key used in code but missing from en.json is a type error instead (@retailos/i18n types t()).
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";

const read = (file) =>
  JSON.parse(readFileSync(new URL(`../packages/i18n/${file}`, import.meta.url), "utf8"));
const LANGUAGES = ["en", "si", "ta"];
const catalogs = Object.fromEntries(LANGUAGES.map((lng) => [lng, read(`${lng}.json`)]));
const review = read("review.json");

// { a: { b: "x" } } → { "a.b": "x" }; anything that isn't an object or a string is reported.
function flatten(object, prefix = "", out = {}) {
  for (const [key, value] of Object.entries(object)) {
    const path = prefix ? `${prefix}.${key}` : key;
    if (value !== null && typeof value === "object" && !Array.isArray(value)) {
      flatten(value, path, out);
    } else {
      out[path] = value;
    }
  }
  return out;
}

const PLURAL = /_(zero|one|two|few|many|other)$/;
const baseKey = (key) => key.replace(PLURAL, "");
// {{name}} is i18next's; {name} is filled in by a component, e.g. Radix's {hotkey}.
const placeholders = (text) =>
  [
    ...new Set(
      [...text.matchAll(/\{\{\s*([\w.]+)[^}]*\}\}|\{(\w+)\}/g)].map(([, i18n, own]) => i18n ?? own),
    ),
  ].sort();

const flat = Object.fromEntries(LANGUAGES.map((lng) => [lng, flatten(catalogs[lng])]));
const english = flat.en;
const englishBases = [...new Set(Object.keys(english).map(baseKey))].sort();

for (const lng of LANGUAGES) {
  const texts = flat[lng];

  test(`${lng}: every text is a non-empty string`, () => {
    const bad = Object.entries(texts)
      .filter(([, value]) => typeof value !== "string" || value.trim() === "")
      .map(([key]) => key);
    assert.deepEqual(bad, []);
  });

  if (lng === "en") continue;

  test(`${lng}: has every English key and no others`, () => {
    const bases = new Set(Object.keys(texts).map(baseKey));
    const missing = englishBases.filter((key) => !bases.has(key));
    const extra = [...bases].filter((key) => !englishBases.includes(key));
    assert.deepEqual({ missing, extra }, { missing: [], extra: [] });
  });

  test(`${lng}: keeps the English {{placeholders}}`, () => {
    const wrong = [];
    for (const base of englishBases) {
      const forms = (catalog) => Object.keys(catalog).filter((key) => baseKey(key) === base);
      const names = (catalog) =>
        [...new Set(forms(catalog).flatMap((key) => placeholders(String(catalog[key]))))].sort();
      if (forms(texts).length > 0 && names(texts).join() !== names(english).join()) {
        wrong.push(`${base}: ${names(texts).join(",")} instead of ${names(english).join(",")}`);
      }
    }
    assert.deepEqual(wrong, []);
  });

  test(`${lng}: plurals have every form the language needs`, () => {
    const needed = new Intl.PluralRules(lng).resolvedOptions().pluralCategories;
    const pluralBases = new Set(
      Object.keys(english)
        .filter((key) => PLURAL.test(key))
        .map(baseKey),
    );
    const missing = [];
    for (const base of pluralBases) {
      for (const form of needed) {
        if (!(`${base}_${form}` in texts)) missing.push(`${base}_${form}`);
      }
    }
    assert.deepEqual(missing, []);
  });
}

test("English plurals have every form English needs", () => {
  const pluralBases = new Set(
    Object.keys(english)
      .filter((key) => PLURAL.test(key))
      .map(baseKey),
  );
  const needed = new Intl.PluralRules("en").resolvedOptions().pluralCategories;
  const missing = [...pluralBases].flatMap((base) =>
    needed.filter((form) => !(`${base}_${form}` in english)).map((form) => `${base}_${form}`),
  );
  assert.deepEqual(missing, []);
});

test("review.json lists only existing Sinhala and Tamil keys", () => {
  assert.deepEqual(
    Object.keys(review)
      .filter((key) => !key.startsWith("$"))
      .sort(),
    ["si", "ta"],
  );
  for (const lng of ["si", "ta"]) {
    assert.deepEqual(
      review[lng].filter((key) => !(key in flat[lng])),
      [],
      `${lng} keys in review.json that don't exist`,
    );
  }
});
