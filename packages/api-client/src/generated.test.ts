// The generated types (CORE-11): errors are Problems, and money stays a string (INV-03).
import openapiTS, { astToString } from "openapi-typescript";
import { describe, expect, expectTypeOf, it } from "vitest";
import type { components } from "./generated/api";

describe("generated types", () => {
  it("describe the server's Problem Details", () => {
    type Problem = components["schemas"]["Problem"];
    expectTypeOf<Problem["code"]>().toEqualTypeOf<string>();
    expectTypeOf<Problem["status"]>().toEqualTypeOf<number>();
    expectTypeOf<NonNullable<Problem["errors"]>[number]["field"]>().toEqualTypeOf<string>();
  });

  it("keep money, quantities and decimals as strings", async () => {
    // A line as the backend describes it (platform.openapi.OpenApiConfiguration, CORE-10).
    const decimal = (places: number) => ({
      type: "string",
      pattern: `^-?\\d{1,30}(\\.\\d{1,${places}})?$`,
    });
    const document = {
      openapi: "3.1.0",
      info: { title: "test", version: "v1" },
      paths: {},
      components: {
        schemas: {
          LineView: {
            type: "object",
            properties: { unitPrice: decimal(4), quantity: decimal(3), taxRate: decimal(10) },
            required: ["unitPrice", "quantity", "taxRate"],
          },
        },
      },
    };

    const types = astToString(await openapiTS(document as Parameters<typeof openapiTS>[0]));

    expect(types).toContain("unitPrice: string;");
    expect(types).toContain("quantity: string;");
    expect(types).toContain("taxRate: string;");
    expect(types).not.toContain("number");
  });
});
