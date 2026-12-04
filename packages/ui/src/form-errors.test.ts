// The forms pattern's pure logic (WEB-05). Validation messages are checked against issues from the
// real zod, so a zod upgrade that changes an issue's shape fails here.
import { describe, expect, it } from "vitest";
import { z } from "zod";
import en from "../../i18n/en.json";
import { formMessageFor, hasPath, splitFieldErrors, toFormPath } from "./form-errors";

describe("toFormPath", () => {
  it.each([
    ["name", "name"],
    ["lines[0].qty", "lines.0.qty"],
    ["lines[12].batches[3].code", "lines.12.batches.3.code"],
    ["[0].qty", "0.qty"],
  ])("%s becomes %s", (field, path) => {
    expect(toFormPath(field)).toBe(path);
  });
});

describe("hasPath", () => {
  const values = { name: "", address: { city: undefined }, lines: [{ qty: "1" }] };

  it.each([
    ["name", true],
    ["address.city", true],
    ["lines.0.qty", true],
    ["lines.1.qty", false],
    ["phone", false],
    ["name.length", false],
  ])("%s: %s", (path, expected) => {
    expect(hasPath(values, path)).toBe(expected);
  });
});

it("sends field errors the form can't show to the form-level error", () => {
  const result = splitFieldErrors(
    [
      { field: "name", message: "Name taken" },
      { field: "lines[0].qty", message: "Must be more than 0" },
      { field: "address.city", message: "City is required" },
    ],
    { name: "x", lines: [{ qty: "0" }] },
  );
  expect(result).toEqual({
    onFields: [
      { path: "name", message: "Name taken" },
      { path: "lines.0.qty", message: "Must be more than 0" },
    ],
    elsewhere: ["City is required"],
  });
});

// The first issue zod reports for `value`. reportInput: the error map the forms use gets the input
// too, which tells a missing value from a wrong one.
function issueFor(schema: z.ZodType, value: unknown) {
  const result = schema.safeParse(value, { reportInput: true });
  if (result.success) throw new Error(`expected ${JSON.stringify(value)} to fail`);
  const issue = result.error.issues[0];
  if (!issue) throw new Error("no issue");
  return issue;
}

describe("formMessageFor", () => {
  it.each([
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
  ] as const)("%s: %s", (_name, schema, value, key, values) => {
    const message = formMessageFor(issueFor(schema, value));
    expect(message).toEqual({ key, values });
    const name = key.split(".")[1] ?? "";
    expect(name in en.form || `${name}_other` in en.form).toBe(true);
  });
});
