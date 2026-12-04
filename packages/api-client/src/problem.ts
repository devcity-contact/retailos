// API errors (WEB-05): RFC 9457 Problem Details with a stable code (../Doc/api.html#errors). The body
// is checked with zod at the edge, so a proxy's HTML error page never reaches a form as a "problem".
// No relative imports: tools/api-problem.test.js runs this file directly in Node.
import { z } from "zod";

/** One field error of a VAL-001 problem. `field` uses the server's path, e.g. "lines[0].qty". */
export const fieldErrorSchema = z.object({
  field: z.string(),
  code: z.string(),
  /** Already in the user's language (Accept-Language). */
  message: z.string(),
});

export const problemSchema = z.looseObject({
  type: z.string().optional(),
  title: z.string(),
  status: z.number().int(),
  /** Stable code from the catalog (../Doc/modules.html#errors), e.g. VAL-001, PRC-001. */
  code: z.string(),
  detail: z.string().optional(),
  instance: z.string().optional(),
  /** Quote it in support tickets. */
  requestId: z.string().optional(),
  errors: z.array(fieldErrorSchema).default([]),
});

export type FieldError = z.infer<typeof fieldErrorSchema>;
export type Problem = z.infer<typeof problemSchema>;

export const VALIDATION_FAILED = "VAL-001";

/** An API call that ended in a Problem Details response. Forms show it on the right fields. */
export class ApiError extends Error {
  readonly problem: Problem;

  constructor(problem: Problem) {
    super(`${problem.code}: ${problem.title}`);
    this.name = "ApiError";
    this.problem = problem;
  }
}

/** The response's Problem Details, or null when it isn't one (or doesn't have our shape). */
export async function problemFrom(response: Response): Promise<Problem | null> {
  const type = response.headers.get("content-type") ?? "";
  if (!type.includes("application/problem+json")) {
    return null;
  }
  try {
    const parsed = problemSchema.safeParse(await response.json());
    return parsed.success ? parsed.data : null;
  } catch {
    return null;
  }
}

/** True for VAL-001: the request had field errors, listed in `errors`. */
export function isValidationProblem(problem: Problem): boolean {
  return problem.code === VALIDATION_FAILED && problem.errors.length > 0;
}
