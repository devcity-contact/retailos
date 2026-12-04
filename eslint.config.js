// ESLint for every TypeScript app and package (SET-09). Formatting is Prettier's job, so
// eslint-config-prettier switches off every rule that would argue with it.
// Rules here come from ../Doc/dev-guide.html#ts; tools/lint-rules.test.js proves each one still fires.
import js from "@eslint/js";
import prettier from "eslint-config-prettier";
import { defineConfig, globalIgnores } from "eslint/config";
import globals from "globals";
import tseslint from "typescript-eslint";

// Names of values that hold money or quantities. Arithmetic on them must use Decimal (INV-03).
const MONEY_NAME = String.raw`/(price|amount|total|cost|qty|quantity|tax|discount|balance)$/i`;
const ARITHMETIC = String.raw`/^[-+*\/%]$|^\*\*$/`;
const ARITHMETIC_ASSIGN = String.raw`/^([-+*\/%]|\*\*)=$/`;
const moneyMessage =
  "INV-03: money and quantities are Decimal (decimal.js), never number. Use .plus(), .minus(), .times(), .div().";

export default defineConfig([
  globalIgnores([
    "backend/",
    "**/dist/",
    "**/dist-electron/",
    "**/release/",
    "**/coverage/",
    "**/build/",
    "apps/register-android/android/",
  ]),

  js.configs.recommended,
  tseslint.configs.strict,
  tseslint.configs.stylistic,

  {
    languageOptions: { globals: { ...globals.node } },
  },

  {
    files: ["**/*.{ts,tsx,mts,cts}"],
    rules: {
      // dev-guide#ts: no `any`.
      "@typescript-eslint/no-explicit-any": "error",
      "@typescript-eslint/consistent-type-imports": "error",
      // INV-03: no plain-number arithmetic on money or quantity fields, and no parsing them as floats.
      "no-restricted-syntax": [
        "error",
        {
          selector: `BinaryExpression[operator=${ARITHMETIC}] > Identifier[name=${MONEY_NAME}]`,
          message: moneyMessage,
        },
        {
          selector: `BinaryExpression[operator=${ARITHMETIC}] > MemberExpression > Identifier.property[name=${MONEY_NAME}]`,
          message: moneyMessage,
        },
        {
          selector: `AssignmentExpression[operator=${ARITHMETIC_ASSIGN}] > Identifier.left[name=${MONEY_NAME}]`,
          message: moneyMessage,
        },
        {
          selector: `AssignmentExpression[operator=${ARITHMETIC_ASSIGN}] > MemberExpression.left > Identifier.property[name=${MONEY_NAME}]`,
          message: moneyMessage,
        },
        {
          selector: "CallExpression[callee.name='parseFloat']",
          message: "INV-03: parse money and quantities with new Decimal(text), never parseFloat.",
        },
        {
          selector:
            "CallExpression[callee.object.name='Number'][callee.property.name='parseFloat']",
          message:
            "INV-03: parse money and quantities with new Decimal(text), never Number.parseFloat.",
        },
      ],
    },
  },

  {
    // register-core is the pure domain shared by both shells: no React, UI or shell code (dev-guide#ts).
    files: ["packages/register-core/**/*.{ts,tsx,mts,cts}"],
    rules: {
      "no-restricted-imports": [
        "error",
        {
          patterns: [
            {
              group: [
                "react",
                "react/*",
                "react-dom",
                "react-dom/*",
                "@tanstack/*",
                "zustand",
                "zustand/*",
              ],
              message:
                "register-core is pure TypeScript: no React or UI state. Put UI code in apps/register.",
            },
            {
              group: [
                "electron",
                "electron/*",
                "@capacitor/*",
                "node:*",
                "fs",
                "path",
                "usb",
                "serialport",
              ],
              message:
                "register-core never talks to a shell or the OS: go through the ports in register-core/src/ports.",
            },
            {
              // Workspace package names (WEB-01, pnpm-workspace.yaml); keep this in step if the scope changes.
              group: ["@retailos/ui", "@retailos/ui/*", "**/apps/**"],
              message: "register-core does not depend on the UI package or on an app.",
            },
          ],
        },
      ],
    },
  },

  prettier,
]);
