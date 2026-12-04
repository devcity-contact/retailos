import { render, screen } from "@testing-library/react";
import { expect, it } from "vitest";
import { TextField } from "./text-field";

it("is found by its label", () => {
  render(<TextField label="Supplier name" />);
  expect(screen.getByLabelText("Supplier name")).toBeInstanceOf(HTMLInputElement);
});

it("links the hint for screen readers", () => {
  render(<TextField label="Barcode" hint="EAN-13 or the shop's own code" />);
  const input = screen.getByLabelText("Barcode");
  expect(input).toHaveAccessibleDescription("EAN-13 or the shop's own code");
  expect(input).not.toHaveAttribute("aria-invalid");
});

it("marks the input invalid and reads the error first", () => {
  render(<TextField label="Price" hint="In rupees" error="Must be more than the cost" />);
  const input = screen.getByLabelText("Price");
  expect(input).toHaveAttribute("aria-invalid", "true");
  expect(input).toHaveAccessibleDescription("Must be more than the cost In rupees");
});
