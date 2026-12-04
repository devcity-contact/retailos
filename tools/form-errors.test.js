// The forms pattern's pure logic (WEB-05), run directly from its TypeScript source (Node 22.18+ strips
// the types). Run with `pnpm lint:rules`. Validation messages are checked against issues from the real
// zod, so a zod upgrade that changes an issue's shape fails here.
import assert from "node:assert/strict";
import { createRequire } from "node:module";
import { test } from "node:test";
import { pathToFileURL } from "node:url";
import {
  formMessageFor,
  hasPath,
  splitFieldErrors,
  toFormPath,
} from "../packages/ui/src/form-errors.ts";

// zod as the UI package resolves it (pnpm keeps it out of the root node_modules).
const require = createRequire(new URL("../packages/ui/package.json", import.meta.url));
const { z } = await import(pathToFileURL(require.resolve("zod")).href);

test("server field paths become form paths", () => {
  assert.equal(toFormPath("name"), "name");
  assert.equal(toFormPath("lines[0].qty"), "lines.0.qty");
  assert.equal(toFormPath("lines[12].batches[3].code"), "lines.12.batches.3.code");
  assert.equal(toFormPath("[0].qty"), "0.qty");
});

test("hasPath follows objects and arrays", () => {
  const values = { name: "", address: { city: undefined }, lines: [{ qty: "1" }] };
  assert.equal(hasPath(values, "name"), true);
  assert.equal(hasPath(values, "address.city"), true);
  assert.equal(hasPath(values, "lines.0.qty"), true);
  assert.equal(hasPath(values, "lines.1.qty"), false);
  assert.equal(hasPath(values, "phone"), false);
  assert.equal(hasPath(values, "name.length"), false);
});

test("field errors the form can't show go to the form-level error", () => {
  const values = { name: "x", lines: [{ qty: "0" }] };
  const result = splitFieldErrors(
    [
      { field: "name", message: "Name taken" },
      { field: "lines[0].qty", message: "Must be more than 0" },
      { field: "address.city", message: "City is required" },
    ],
    values,
  );
  assert.deepEqual(result, {
    onFields: [
      { path: "name", message: "Name taken" },
      { path: "lines.0.qty", message: "Must be more than 0" },
    ],
    elsewhere: ["City is required"],
  });
});

// The first issue zod reports for `value` against `schema`. reportInput: the error map the forms use
// gets the input too, which tells a missing value from a wrong one.
function issueFor(schema, value) {
  const result = schema.safeParse(value, { reportInput: true });
  assert.equal(result.success, false, `expected ${JSON.stringify(value)} to fail`);
  return result.error.issues[0];
}

const cases = [
  ["empty required text", z.string().min(1), "", "form.required", {}],
  ["missing value", z.object({ a: z.string() }), {}, "form.required", {}],
  ["wrong type", z.string(), 5, "form.invalid", {}],
  ["text too short", z.string().min(3), "ab", "form.tooShort", { count: 3 }],
  ["text too long", z.string().max(80), "x".repeat(81), "form.tooLong", { count: 80 }],
  ["number too small", z.number().min(1), 0, "form.tooSmall", { minimum: 1 }],
  ["number not positive", z.number().positive(), 0, "form.tooSmallExclusive", { minimum: 0 }],
  ["number too big", z.number().max(100), 101, "form.tooBig", { maximum: 100 }],
  ["number below a limit", z.number().lt(10), 10, "form.tooBigExclusive", { maximum: 10 }],
  ["too few items", z.array(z.string()).min(2), ["a"], "form.tooFew", { count: 2 }],
  ["too many items", z.array(z.string()).max(1), ["a", "b"], "form.tooMany", { count: 1 }],
  ["bad e-mail", z.email(), "nope", "form.invalidEmail", {}],
  ["pattern", z.string().regex(/^\d+$/), "abc", "form.invalid", {}],
  ["choice", z.enum(["a", "b"]), "c", "form.invalid", {}],
];

for (const [name, schema, value, key, values] of cases) {
  test(`message for ${name}: ${key}`, () => {
    assert.deepEqual(formMessageFor(issueFor(schema, value)), { key, values });
  });
}

test("every message key exists in en.json", async () => {
  const { default: en } = await import("../packages/i18n/en.json", { with: { type: "json" } });
  for (const [, , , key] of cases) {
    const name = key.split(".")[1];
    assert.ok(name in en.form || `${name}_other` in en.form, `${key} missing from en.json`);
  }
});
