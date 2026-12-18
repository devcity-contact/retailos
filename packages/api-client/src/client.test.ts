// The typed client's headers and errors (CORE-11).
import { describe, expect, it, vi } from "vitest";
import { clientFor, type ClientOptions } from "./client";
import { ApiError } from "./problem";

/** One endpoint, written the way openapi-typescript writes it. */
interface TestPaths {
  "/api/v1/things/{id}": {
    parameters: { query?: never; header?: never; path?: never; cookie?: never };
    get: {
      parameters: { query?: never; header?: never; path: { id: string }; cookie?: never };
      requestBody?: never;
      responses: {
        200: {
          headers: Record<string, unknown>;
          content: { "application/json": { id: string; price: string } };
        };
      };
    };
    put?: never;
    post?: never;
    delete?: never;
    options?: never;
    head?: never;
    patch?: never;
    trace?: never;
  };
}

/** A client whose fetch answers with `response` and remembers the requests it was sent. */
function clientAnswering(response: () => Response, options: Partial<ClientOptions> = {}) {
  const sent: Request[] = [];
  const fetch = vi.fn((input: RequestInfo | URL) => {
    sent.push(input as Request);
    return Promise.resolve(response());
  });
  const client = clientFor<TestPaths>({ baseUrl: "https://api.example.lk", fetch, ...options });
  const getThing = () => client.GET("/api/v1/things/{id}", { params: { path: { id: "t-1" } } });
  return { getThing, sent };
}

const json = (body: unknown, status = 200, type = "application/json") =>
  new Response(JSON.stringify(body), { status, headers: { "content-type": type } });

describe("clientFor", () => {
  it("sends the request to the server with the app's headers", async () => {
    let language = "si";
    const { getThing, sent } = clientAnswering(() => json({ id: "t-1", price: "320.0000" }), {
      appVersion: "1.6.0",
      deviceId: "0190a3b4-5c6d-7e8f-9a0b-1c2d3e4f5a6b",
      language: () => language,
    });

    const { data } = await getThing();
    language = "ta";
    await getThing();

    expect(data).toEqual({ id: "t-1", price: "320.0000" });
    expect(sent[0]?.url).toBe("https://api.example.lk/api/v1/things/t-1");
    expect(sent[0]?.headers.get("X-App-Version")).toBe("1.6.0");
    expect(sent[0]?.headers.get("X-Device-Id")).toBe("0190a3b4-5c6d-7e8f-9a0b-1c2d3e4f5a6b");
    expect(sent[0]?.headers.get("Accept-Language")).toBe("si");
    expect(sent[1]?.headers.get("Accept-Language")).toBe("ta");
  });

  it("leaves out the headers it doesn't know", async () => {
    const { getThing, sent } = clientAnswering(() => json({ id: "t-1", price: "1.0000" }));

    await getThing();

    expect(sent[0]?.headers.has("X-App-Version")).toBe(false);
    expect(sent[0]?.headers.has("X-Device-Id")).toBe(false);
    expect(sent[0]?.headers.has("Accept-Language")).toBe(false);
  });

  it("throws a Problem Details response as an ApiError", async () => {
    const problem = {
      type: "urn:retailos:error:VAL-001",
      title: "Validation failed",
      status: 400,
      code: "VAL-001",
      requestId: "r-1",
      errors: [{ field: "price", code: "TOO_SMALL", message: "Must be at least 0" }],
    };
    const { getThing } = clientAnswering(() => json(problem, 400, "application/problem+json"));

    const failure = await getThing().catch((error: unknown) => error);

    expect(failure).toBeInstanceOf(ApiError);
    expect((failure as ApiError).problem.code).toBe("VAL-001");
    expect((failure as ApiError).problem.errors).toEqual(problem.errors);
  });

  it("returns any other failed response as an error, without throwing", async () => {
    const { getThing } = clientAnswering(
      () => new Response("<html>Bad gateway</html>", { status: 502 }),
    );

    const { data, error, response } = await getThing();

    expect(data).toBeUndefined();
    expect(error).toBe("<html>Bad gateway</html>");
    expect(response.status).toBe(502);
  });

  it("sends the access token it is given, refreshed if need be (ADMA-01)", async () => {
    let token: string | undefined = "first";
    const { getThing, sent } = clientAnswering(() => json({ id: "t-1", price: "1" }), {
      accessToken: () => Promise.resolve(token),
    });

    await getThing();
    token = undefined;
    await getThing();

    expect(sent[0]?.headers.get("Authorization")).toBe("Bearer first");
    expect(sent[1]?.headers.has("Authorization")).toBe(false);
  });

  it("keeps a token the call brings itself", async () => {
    const sent: Request[] = [];
    const fetch = vi.fn((input: RequestInfo | URL) => {
      sent.push(input as Request);
      return Promise.resolve(json({ id: "t-1", price: "1" }));
    });
    const client = clientFor<TestPaths>({
      baseUrl: "https://api.example.lk",
      fetch,
      accessToken: () => "everyday",
    });

    await client.GET("/api/v1/things/{id}", {
      params: { path: { id: "t-1" } },
      headers: { Authorization: "Bearer setup-only" },
    });

    expect(sent[0]?.headers.get("Authorization")).toBe("Bearer setup-only");
  });

  it("lets the browser send the refresh cookie when asked to", async () => {
    const { getThing, sent } = clientAnswering(() => json({ id: "t-1", price: "1" }), {
      credentials: "include",
    });

    await getThing();

    expect(sent[0]?.credentials).toBe("include");
  });
});
