// Proves the project's own ESLint rules still fire (SET-09). Run with `pnpm lint:rules`.
// Each case lints a small snippet as if it lived at `file`, with the real eslint.config.js,
// and expects the named rule to report it. A rule that is switched off or mistyped fails here.
import assert from "node:assert/strict";
import { test } from "node:test";
import { ESLint } from "eslint";

const eslint = new ESLint({
  cwd: new URL("..", import.meta.url).pathname.replace(/^\/(\w:)/, "$1"),
});

async function ruleIds(code, file) {
  const [result] = await eslint.lintText(code, { filePath: file, warnIgnored: true });
  return result.messages.map((m) => m.ruleId);
}

const CORE = "packages/register-core/src/cart/guard.ts";
const APP = "apps/register/src/guard.ts";

const mustFail = [
  ["any is an error", APP, "export const x: any = 1;\n", "@typescript-eslint/no-explicit-any"],
  [
    "money arithmetic on a name (INV-03)",
    APP,
    "export const f = (price: number) => price * 2;\n",
    "no-restricted-syntax",
  ],
  [
    "money arithmetic on a field (INV-03)",
    APP,
    "export const f = (l: { lineTotal: number }) => 1 + l.lineTotal;\n",
    "no-restricted-syntax",
  ],
  [
    "money += (INV-03)",
    APP,
    "let total = 0;\ntotal += 5;\nexport { total };\n",
    "no-restricted-syntax",
  ],
  ["parseFloat (INV-03)", APP, 'export const p = parseFloat("1.50");\n', "no-restricted-syntax"],
  [
    "register-core imports React",
    CORE,
    'import { useState } from "react";\nexport const s = useState;\n',
    "no-restricted-imports",
  ],
  [
    "register-core imports Electron",
    CORE,
    'import { app } from "electron";\nexport const a = app;\n',
    "no-restricted-imports",
  ],
  [
    "register-core imports Node fs",
    CORE,
    'import { readFileSync } from "node:fs";\nexport const r = readFileSync;\n',
    "no-restricted-imports",
  ],
  [
    "type-only import without `import type`",
    APP,
    'import { Decimal } from "decimal.js";\nexport type D = Decimal;\n',
    "@typescript-eslint/consistent-type-imports",
  ],
];

for (const [name, file, code, rule] of mustFail) {
  test(`fails: ${name}`, async () => {
    assert.ok((await ruleIds(code, file)).includes(rule), `${rule} did not report:\n${code}`);
  });
}

const mustPass = [
  [
    "Decimal arithmetic",
    APP,
    'import { Decimal } from "decimal.js";\nexport const f = (price: string) => new Decimal(price).times(2);\n',
  ],
  ["plain counters", APP, "export const next = (index: number) => index + 1;\n"],
  ["React in an app", APP, 'import { useState } from "react";\nexport const s = useState;\n'],
];

for (const [name, file, code] of mustPass) {
  test(`passes: ${name}`, async () => {
    assert.deepEqual(await ruleIds(code, file), []);
  });
}
