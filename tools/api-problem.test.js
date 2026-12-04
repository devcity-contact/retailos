// Problem Details handling in @retailos/api-client (WEB-05), run directly from its TypeScript source.
// Run with `pnpm lint:rules`.
import assert from "node:assert/strict";
import { test } from "node:test";
import { ApiError, isValidationProblem, problemFrom } from "../packages/api-client/src/problem.ts";

const problemResponse = (body, type = "application/problem+json") =>
  new Response(typeof body === "string" ? body : JSON.stringify(body), {
    status: 400,
    headers: { "content-type": type },
  });

const validation = {
  type: "urn:retailos:error:VAL-001",
  title: "Validation failed",
  status: 400,
  code: "VAL-001",
  requestId: "01J9Z",
  errors: [{ field: "lines[0].qty", code: "MIN", message: "Must be more than 0" }],
};

test("reads a VAL-001 problem with its field errors", async () => {
  const problem = await problemFrom(problemResponse(validation));
  assert.equal(problem?.code, "VAL-001");
  assert.deepEqual(problem?.errors, validation.errors);
  assert.equal(problem && isValidationProblem(problem), true);
});

test("a problem without field errors gets an empty list and isn't a validation problem", async () => {
  const problem = await problemFrom(
    problemResponse({ title: "Permission denied", status: 403, code: "AUTH-003" }),
  );
  assert.deepEqual(problem?.errors, []);
  assert.equal(problem && isValidationProblem(problem), false);
});

test("extra members are kept", async () => {
  const problem = await problemFrom(problemResponse({ ...validation, retryAfter: 30 }));
  assert.equal(problem?.["retryAfter"], 30);
});

test("anything else isn't a problem", async () => {
  assert.equal(await problemFrom(problemResponse(validation, "application/json")), null);
  assert.equal(await problemFrom(problemResponse("<html>Bad gateway</html>", "text/html")), null);
  assert.equal(await problemFrom(problemResponse("{not json")), null);
  assert.equal(await problemFrom(problemResponse({ title: "No code", status: 500 })), null);
});

test("ApiError carries the problem", () => {
  const error = new ApiError({ ...validation });
  assert.ok(error instanceof Error);
  assert.equal(error.name, "ApiError");
  assert.equal(error.message, "VAL-001: Validation failed");
  assert.equal(error.problem.code, "VAL-001");
});
