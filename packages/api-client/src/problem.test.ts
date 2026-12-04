// Problem Details handling (WEB-05).
import { describe, expect, it } from "vitest";
import { ApiError, isValidationProblem, problemFrom } from "./problem";

const problemResponse = (body: unknown, type = "application/problem+json") =>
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

describe("problemFrom", () => {
  it("reads a VAL-001 problem with its field errors", async () => {
    const problem = await problemFrom(problemResponse(validation));
    expect(problem?.code).toBe("VAL-001");
    expect(problem?.errors).toEqual(validation.errors);
    expect(problem && isValidationProblem(problem)).toBe(true);
  });

  it("gives a problem without field errors an empty list; it isn't a validation problem", async () => {
    const problem = await problemFrom(
      problemResponse({ title: "Permission denied", status: 403, code: "AUTH-003" }),
    );
    expect(problem?.errors).toEqual([]);
    expect(problem && isValidationProblem(problem)).toBe(false);
  });

  it("keeps extra members", async () => {
    const problem = await problemFrom(problemResponse({ ...validation, retryAfter: 30 }));
    expect(problem?.["retryAfter"]).toBe(30);
  });

  it.each([
    ["plain JSON", problemResponse(validation, "application/json")],
    ["an HTML error page", problemResponse("<html>Bad gateway</html>", "text/html")],
    ["broken JSON", problemResponse("{not json")],
    ["a body without a code", problemResponse({ title: "No code", status: 500 })],
  ])("returns null for %s", async (_name, response) => {
    expect(await problemFrom(response)).toBeNull();
  });
});

it("ApiError carries the problem", () => {
  const error = new ApiError({ ...validation });
  expect(error).toBeInstanceOf(Error);
  expect(error.name).toBe("ApiError");
  expect(error.message).toBe("VAL-001: Validation failed");
  expect(error.problem.code).toBe("VAL-001");
});
