// Checks the design tokens in packages/ui/tokens/tokens.css (WEB-03). Run with `pnpm lint:rules`.
// - The dark tokens appear twice (picked theme, and system dark): both copies must be the same.
// - Every token the Tailwind theme (packages/ui/src/styles.css) uses exists in the light set.
// - Text colours meet the contrast rules in ../Doc/stitch-prompts.html (WCAG 2.2 AA) in both themes.
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";

const read = (file) => readFileSync(new URL(`../${file}`, import.meta.url), "utf8");
const tokensCss = read("packages/ui/tokens/tokens.css").replace(/\/\*[\s\S]*?\*\//g, "");
const stylesCss = read("packages/ui/src/styles.css");

// The declarations of the first block that starts with `selector {`, as a name → value map.
function block(selector) {
  const start = tokensCss.indexOf(`${selector} {`);
  assert.notEqual(start, -1, `no block for ${selector}`);
  const body = tokensCss.slice(tokensCss.indexOf("{", start) + 1, tokensCss.indexOf("}", start));
  return Object.fromEntries(
    [...body.matchAll(/(--[\w-]+)\s*:\s*([^;]+);/g)].map(([, name, value]) => [
      name,
      value.replace(/\s+/g, " ").trim(),
    ]),
  );
}

const light = block(":root");
const dark = block(':root[data-theme="dark"]');
const systemDark = block(':root:not([data-theme="light"])');
const darkTheme = { ...light, ...dark };

test("the system-dark tokens are the same as the picked dark theme", () => {
  assert.deepEqual(systemDark, dark);
});

test("every dark token also exists in the light theme", () => {
  assert.deepEqual(
    Object.keys(dark).filter((name) => !(name in light)),
    [],
  );
});

test("every token the Tailwind theme uses exists", () => {
  const used = [...stylesCss.matchAll(/var\((--[\w-]+)\)/g)].map(([, name]) => name);
  assert.deepEqual(
    [...new Set(used)].filter((name) => !(name in light)),
    [],
  );
});

// WCAG relative luminance and contrast ratio of two #rrggbb colours.
function luminance(hex) {
  const [r, g, b] = [1, 3, 5].map((i) => {
    const c = parseInt(hex.slice(i, i + 2), 16) / 255;
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}
function contrast(a, b) {
  const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x);
  return (hi + 0.05) / (lo + 0.05);
}

// [text, background, minimum]: 4.5 for body text; 3 for large or bold text (button labels 16 px+).
const pairs = [
  ["--text", "--bg", 4.5],
  ["--text", "--surface", 4.5],
  ["--text-2", "--surface", 4.5],
  ["--text-2", "--subtle", 4.5],
  ["--primary-text", "--surface", 4.5],
  ["--success-text", "--surface", 4.5],
  ["--warning-text", "--surface", 4.5],
  ["--error-text", "--surface", 4.5],
  ["--success-text", "--success-tint", 4.5],
  ["--warning-text", "--warning-tint", 4.5],
  ["--error-text", "--error-tint", 4.5],
  ["--primary-text", "--primary-tint", 4.5],
  ["--inverse-text", "--inverse", 4.5],
  ["--on-primary", "--primary", 3],
];

for (const [themeName, theme] of [
  ["light", light],
  ["dark", darkTheme],
]) {
  for (const [fg, bg, min] of pairs) {
    test(`${themeName}: ${fg} on ${bg} has contrast ${min}:1 or more`, () => {
      const ratio = contrast(theme[fg], theme[bg]);
      assert.ok(ratio >= min, `${theme[fg]} on ${theme[bg]} is ${ratio.toFixed(2)}:1`);
    });
  }
}

test("charcoal text on the green fill (never white on green)", () => {
  assert.ok(contrast("#272932", light["--success"]) >= 4.5);
  assert.ok(contrast("#ffffff", light["--success"]) < 3, "white on green is unreadable");
});
