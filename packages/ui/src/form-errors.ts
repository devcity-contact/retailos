// The pure part of the forms pattern (WEB-05): where a server field error goes, and which text a
// validation issue gets. No relative imports and no React: tools/form-errors.test.js runs this file
// directly in Node.

/** The server's field path ("lines[0].qty") as a React Hook Form path ("lines.0.qty"). */
export function toFormPath(field: string): string {
  return field.replace(/\[(\d+)\]/g, ".$1").replace(/^\./, "");
}

/** True when the form's values have this path, so an error there can show on a field. */
export function hasPath(values: unknown, path: string): boolean {
  let current: unknown = values;
  for (const part of path.split(".")) {
    if (current === null || typeof current !== "object" || !(part in current)) {
      return false;
    }
    current = (current as Record<string, unknown>)[part];
  }
  return true;
}

export interface ServerFieldError {
  field: string;
  message: string;
}

/**
 * Splits a VAL-001 problem's field errors into those the form can show on a field and the rest,
 * which go to the form-level error so none is lost (e.g. a field the screen doesn't have).
 */
export function splitFieldErrors(
  errors: readonly ServerFieldError[],
  values: unknown,
): { onFields: { path: string; message: string }[]; elsewhere: string[] } {
  const onFields: { path: string; message: string }[] = [];
  const elsewhere: string[] = [];
  for (const { field, message } of errors) {
    const path = toFormPath(field);
    if (path && hasPath(values, path)) {
      onFields.push({ path, message });
    } else {
      elsewhere.push(message);
    }
  }
  return { onFields, elsewhere };
}

/** Keys under "form." in packages/i18n/en.json for client-side validation messages. */
export type FormMessageKey =
  | "form.required"
  | "form.tooShort"
  | "form.tooLong"
  | "form.tooSmall"
  | "form.tooSmallExclusive"
  | "form.tooBig"
  | "form.tooBigExclusive"
  | "form.tooFew"
  | "form.tooMany"
  | "form.invalidEmail"
  | "form.invalid";

/** The parts of a zod 4 issue this mapping reads. */
export interface ValidationIssue {
  code: string;
  input?: unknown;
  origin?: string;
  minimum?: number | bigint;
  maximum?: number | bigint;
  inclusive?: boolean;
  format?: string;
}

export interface FormMessage {
  key: FormMessageKey;
  values: Record<string, number | string>;
}

/**
 * The translated text for a validation issue, as a key and its values. An empty text field counts
 * as missing, not as too short. Codes it doesn't know get the generic "check this value".
 */
export function formMessageFor(issue: ValidationIssue): FormMessage {
  const min = issue.minimum === undefined ? 0 : Number(issue.minimum);
  const max = issue.maximum === undefined ? 0 : Number(issue.maximum);
  switch (issue.code) {
    case "invalid_type":
      return issue.input === undefined || issue.input === null || issue.input === ""
        ? { key: "form.required", values: {} }
        : { key: "form.invalid", values: {} };
    case "too_small":
      if (issue.origin === "string") {
        return min <= 1 && issue.inclusive !== false
          ? { key: "form.required", values: {} }
          : { key: "form.tooShort", values: { count: min } };
      }
      if (issue.origin === "array" || issue.origin === "set") {
        return { key: "form.tooFew", values: { count: min } };
      }
      return issue.inclusive === false
        ? { key: "form.tooSmallExclusive", values: { minimum: min } }
        : { key: "form.tooSmall", values: { minimum: min } };
    case "too_big":
      if (issue.origin === "string") {
        return { key: "form.tooLong", values: { count: max } };
      }
      if (issue.origin === "array" || issue.origin === "set") {
        return { key: "form.tooMany", values: { count: max } };
      }
      return issue.inclusive === false
        ? { key: "form.tooBigExclusive", values: { maximum: max } }
        : { key: "form.tooBig", values: { maximum: max } };
    case "invalid_format":
      return issue.format === "email"
        ? { key: "form.invalidEmail", values: {} }
        : { key: "form.invalid", values: {} };
    default:
      return { key: "form.invalid", values: {} };
  }
}
