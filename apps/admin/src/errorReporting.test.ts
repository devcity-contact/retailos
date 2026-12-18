// OBS-01: what may leave the browser in an error report.
import type { ErrorEvent } from "@sentry/react";
import { describe, expect, it } from "vitest";
import { cleanBreadcrumb, cleanEvent, mask, withoutQuery } from "./errorReporting";

describe("mask", () => {
  it("hides tokens, secrets, e-mail addresses and phone numbers", () => {
    expect(mask("Bearer eyJhbGciOiJ.eyJzdWIi.sig")).toBe("Bearer ***");
    expect(mask("pin=1234 and password: hunter2")).toBe("pin=*** and password: ***");
    expect(mask("Invited nimali@example.com")).toBe("Invited ***@example.com");
    expect(mask("Call 077 123 4567")).toBe("Call ***567");
    expect(mask("Receipt CMB01-R02-000123 for Rs 1,250.00")).toBe(
      "Receipt CMB01-R02-000123 for Rs 1,250.00",
    );
  });
});

describe("cleanEvent", () => {
  it("keeps the error but no personal data", () => {
    const event = {
      type: undefined,
      message: "Failed for nimali@example.com",
      exception: { values: [{ type: "Error", value: "token=abc123 rejected" }] },
      request: {
        url: "https://admin.example.com/users?email=nimali@example.com",
        method: "GET",
        headers: { Cookie: "refresh=xyz" },
        cookies: { refresh: "xyz" },
        query_string: "email=nimali@example.com",
      },
      user: { email: "nimali@example.com", ip_address: "203.0.113.9" },
      breadcrumbs: [
        { category: "console", message: "debug nimali@example.com" },
        {
          category: "navigation",
          data: { from: "/users?q=nimali", to: "/users/1#notes" },
        },
        { category: "ui.click", message: "button.save" },
      ],
    } as unknown as ErrorEvent;

    const cleaned = cleanEvent(event);

    expect(cleaned.message).toBe("Failed for ***@example.com");
    expect(cleaned.exception?.values?.[0]?.value).toBe("token=*** rejected");
    expect(cleaned.request).toEqual({ url: "https://admin.example.com/users", method: "GET" });
    expect(cleaned.user).toBeUndefined();
    expect(cleaned.breadcrumbs).toHaveLength(2);
    expect(cleaned.breadcrumbs?.[0]?.data).toEqual({ from: "/users", to: "/users/1" });
    expect(JSON.stringify(cleaned)).not.toContain("nimali@");
  });
});

describe("cleanBreadcrumb", () => {
  it("drops console output and strips query strings from requests", () => {
    expect(cleanBreadcrumb({ category: "console", message: "x" })).toBeNull();
    expect(
      cleanBreadcrumb({ category: "fetch", data: { url: "/api/v1/users?email=a@b.lk" } })?.data,
    ).toEqual({ url: "/api/v1/users" });
  });
});

describe("withoutQuery", () => {
  it("leaves a plain path alone", () => {
    expect(withoutQuery("/api/v1/tenant")).toBe("/api/v1/tenant");
    expect(withoutQuery(undefined)).toBeUndefined();
  });
});
