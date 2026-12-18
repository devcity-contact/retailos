// The forms pattern end to end in the DOM (WEB-05): the schema's errors and the server's.
import { render, screen } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { z } from "zod";
import { errorReference, Form, FormError, FormSubmit, FormTextField, useZodForm } from "./form";

const schema = z.object({
  name: z.string().trim().min(1).max(10),
  email: z.union([z.literal(""), z.email()]),
});

/** What a real API error looks like to the form: an Error with a `problem` (ApiError). */
function apiError(problem: object) {
  return Object.assign(new Error("API error"), { problem: { errors: [], ...problem } });
}

function SupplierForm({ save }: { save: (values: z.output<typeof schema>) => unknown }) {
  const form = useZodForm(schema, { defaultValues: { name: "", email: "" } });
  return (
    <Form form={form} onSubmit={save}>
      <FormTextField name="name" label="Name" />
      <FormTextField name="email" label="E-mail" />
      <FormError />
      <FormSubmit>Save</FormSubmit>
    </Form>
  );
}

async function fillAndSave(name: string) {
  if (name) await userEvent.type(screen.getByLabelText("Name"), name);
  await userEvent.click(screen.getByRole("button", { name: "Save" }));
}

describe("checks in the browser", () => {
  it("doesn't save, shows translated messages and focuses the first bad field", async () => {
    const save = vi.fn();
    render(<SupplierForm save={save} />);
    await userEvent.type(screen.getByLabelText("E-mail"), "nope");
    await fillAndSave("");

    expect(save).not.toHaveBeenCalled();
    expect(screen.getByLabelText("Name")).toHaveAccessibleDescription("Required");
    expect(screen.getByLabelText("E-mail")).toHaveAccessibleDescription(
      "Enter an e-mail address like name@example.lk",
    );
    expect(screen.getByLabelText("Name")).toHaveFocus();
  });

  it("shows a field's error once it is left", async () => {
    render(<SupplierForm save={vi.fn()} />);
    await userEvent.type(screen.getByLabelText("Name"), "Lanka Traders Ltd");
    await userEvent.tab();
    expect(screen.getByLabelText("Name")).toHaveAccessibleDescription("Use at most 10 characters");
  });

  it("saves the checked values", async () => {
    const save = vi.fn();
    render(<SupplierForm save={save} />);
    await fillAndSave("  Lanka  ");
    expect(save).toHaveBeenCalledWith({ name: "Lanka", email: "" });
  });
});

describe("errors from the server", () => {
  it("puts VAL-001 field errors on their fields and focuses the first", async () => {
    const save = vi.fn().mockRejectedValue(
      apiError({
        code: "VAL-001",
        title: "Validation failed",
        errors: [{ field: "name", code: "UNIQUE", message: "A supplier with this name exists" }],
      }),
    );
    render(<SupplierForm save={save} />);
    await fillAndSave("Lanka");

    const name = screen.getByLabelText("Name");
    expect(name).toHaveAttribute("aria-invalid", "true");
    expect(name).toHaveAccessibleDescription("A supplier with this name exists");
    expect(name).toHaveFocus();
    expect(name).toHaveValue("Lanka");
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("shows a field error for a field the form doesn't have above the buttons", async () => {
    const save = vi.fn().mockRejectedValue(
      apiError({
        code: "VAL-001",
        title: "Validation failed",
        errors: [{ field: "address.city", code: "REQUIRED", message: "City is required" }],
      }),
    );
    render(<SupplierForm save={save} />);
    await fillAndSave("Lanka");
    expect(screen.getByRole("alert")).toHaveTextContent("City is requiredVAL-001");
  });

  it("shows any other problem with its code", async () => {
    const save = vi
      .fn()
      .mockRejectedValue(apiError({ code: "AUTH-003", title: "Permission denied", status: 403 }));
    render(<SupplierForm save={save} />);
    await fillAndSave("Lanka");
    expect(screen.getByRole("alert")).toHaveTextContent("Permission deniedAUTH-003");
  });

  it("shows the request id to quote to support", async () => {
    const save = vi.fn().mockRejectedValue(
      apiError({
        code: "SYS-001",
        title: "Something went wrong",
        status: 500,
        requestId: "0193f6c2-0000-7000-8000-000000000042",
      }),
    );
    render(<SupplierForm save={save} />);
    await fillAndSave("Lanka");
    expect(screen.getByRole("alert")).toHaveTextContent(
      "Something went wrongSYS-001Reference: 0193f6c2-0000-7000-8000-000000000042",
    );
  });

  it("keeps the values when the network is down", async () => {
    const save = vi.fn().mockRejectedValue(new TypeError("Failed to fetch"));
    render(<SupplierForm save={save} />);
    await fillAndSave("Lanka");
    expect(screen.getByRole("alert")).toHaveTextContent(/Can't reach the server/);
    expect(screen.getByLabelText("Name")).toHaveValue("Lanka");
  });
});

describe("errorReference", () => {
  it("is the request id of an API error", () => {
    expect(errorReference(apiError({ code: "AUTH-003", title: "x", requestId: "r-1" }))).toBe(
      "r-1",
    );
  });

  it("is undefined for any other error", () => {
    expect(errorReference(new TypeError("Failed to fetch"))).toBeUndefined();
    expect(errorReference(apiError({ code: "AUTH-003", title: "x" }))).toBeUndefined();
  });
});
