// A refused request's words for a message that isn't on a form (a switch, an upload, a button):
// forms show theirs themselves (@retailos/ui Form).
import { ApiError } from "@retailos/api-client";

/** A field error's message, or the problem's title and detail; null for anything but a refusal. */
export function problemText(failure: unknown): string | null {
  if (!(failure instanceof ApiError)) return null;
  const { problem } = failure;
  return problem.errors[0]?.message ?? [problem.title, problem.detail].filter(Boolean).join(": ");
}
