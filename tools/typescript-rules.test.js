// Proves the strict TypeScript settings still catch what they are there for (WEB-01). Run with
// `pnpm lint:rules`. Each case type-checks a small snippet as if it lived at `file`, with that package's
// real tsconfig.json, and expects the named TypeScript error. A setting that is switched off fails here.
import assert from "node:assert/strict";
import path from "node:path";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import ts from "typescript";

const root = path.dirname(path.dirname(fileURLToPath(import.meta.url)));

// Type-checks `code` as `file` (relative to the repository root) and returns the error codes.
function errorCodes(code, file) {
  const packageDir = path.join(root, file.split("/").slice(0, 2).join("/"));
  const configFile = ts.findConfigFile(packageDir, ts.sys.fileExists, "tsconfig.json");
  const { config } = ts.readConfigFile(configFile, ts.sys.readFile);
  // The file name makes "types" (e.g. vite/client) resolve from the package, as tsc does.
  const { options } = ts.parseJsonConfigFileContent(
    config,
    ts.sys,
    packageDir,
    undefined,
    configFile,
  );

  const snippet = path.join(root, file).replaceAll("\\", "/");
  const host = ts.createCompilerHost(options);
  const { getSourceFile, fileExists, readFile } = host;
  host.fileExists = (name) => name === snippet || fileExists(name);
  host.readFile = (name) => (name === snippet ? code : readFile(name));
  host.getSourceFile = (name, language, ...rest) =>
    name === snippet
      ? ts.createSourceFile(name, code, language)
      : getSourceFile(name, language, ...rest);

  const program = ts.createProgram([snippet], options, host);
  return ts.getPreEmitDiagnostics(program).map((d) => `TS${d.code}`);
}

const CORE = "packages/register-core/src/guard.ts";
const APP = "apps/register/src/guard.ts";
const ADMIN = "apps/admin/src/guard.tsx";

const mustFail = [
  ["implicit any", CORE, "export const f = (x) => x;\n", "TS7006"],
  ["null into a string", APP, "export const s: string = null;\n", "TS2322"],
  [
    "unchecked index access",
    CORE,
    "const list: string[] = [];\nexport const first: string = list[0];\n",
    "TS2322",
  ],
  ["unused local", APP, "export function f() {\n  const unused = 1;\n}\n", "TS6133"],
  ["unused parameter", APP, "export function f(unused: string) {}\n", "TS6133"],
  [
    "missing return",
    APP,
    "export function f(ok: boolean): string {\n  if (ok) {\n    return 'yes';\n  }\n}\n",
    "TS2366",
  ],
  [
    "switch fallthrough",
    APP,
    "export function f(n: number) {\n  let s = '';\n  switch (n) {\n    case 1:\n      s = 'one';\n    case 2:\n      s += 'two';\n  }\n  return s;\n}\n",
    "TS7029",
  ],
  [
    "override without the keyword",
    APP,
    "class A {\n  run() {}\n}\nexport class B extends A {\n  run() {}\n}\n",
    "TS4114",
  ],
  [
    "type imported without `import type`",
    APP,
    'import { CompilerOptions } from "typescript";\nexport type O = CompilerOptions;\n',
    "TS1484",
  ],
  [
    "a UI text key that isn't in en.json",
    ADMIN,
    'import { useTranslation } from "@retailos/i18n";\nexport function F() {\n  const { t } = useTranslation();\n  return t("admin.no.such.key");\n}\n',
    "TS2345",
  ],
  ["register-core uses the DOM", CORE, "export const t = document.title;\n", "TS2584"],
  ["register-core uses Node", CORE, "export const e = process.env;\n", "TS2591"],
];

for (const [name, file, code, error] of mustFail) {
  test(`fails: ${name}`, () => {
    const codes = errorCodes(code, file);
    assert.ok(codes.includes(error), `expected ${error}, got [${codes}] for:\n${code}`);
  });
}

const mustPass = [
  ["JSX in the admin app", ADMIN, "export const Hello = () => <p>Hello</p>;\n"],
  ["Vite types in the admin app", ADMIN, "export const mode: string = import.meta.env.MODE;\n"],
  [
    "a UI text key from en.json",
    ADMIN,
    'import { useTranslation } from "@retailos/i18n";\nexport function F() {\n  const { t } = useTranslation();\n  return t("admin.notFound.title");\n}\n',
  ],
  ["an app uses the DOM", APP, "export const t = document.title;\n"],
  [
    "an app imports workspace packages",
    APP,
    'import * as core from "@retailos/register-core";\nimport * as ui from "@retailos/ui";\nimport * as api from "@retailos/api-client";\nexport const all = [core, ui, api];\n',
  ],
  [
    "checked index access",
    CORE,
    "const list: string[] = [];\nexport const first: string = list[0] ?? '';\n",
  ],
];

for (const [name, file, code] of mustPass) {
  test(`passes: ${name}`, () => {
    assert.deepEqual(errorCodes(code, file), []);
  });
}
