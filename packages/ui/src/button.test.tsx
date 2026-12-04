import { render, screen } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { expect, it, vi } from "vitest";
import { Button } from "./button";

it("is a plain button, not a form submit, unless asked", () => {
  render(
    <form>
      <Button>Cancel</Button>
      <Button type="submit">Save</Button>
    </form>,
  );
  expect(screen.getByRole("button", { name: "Cancel" })).toHaveAttribute("type", "button");
  expect(screen.getByRole("button", { name: "Save" })).toHaveAttribute("type", "submit");
});

it("shows a keyboard shortcut as a key cap", () => {
  render(<Button shortcut="F10">Charge</Button>);
  const button = screen.getByRole("button", { name: /Charge/ });
  expect(button.querySelector("kbd")).toHaveTextContent("F10");
});

it("doesn't click while disabled", async () => {
  const onClick = vi.fn();
  render(
    <Button disabled onClick={onClick}>
      Pay
    </Button>,
  );
  await userEvent.click(screen.getByRole("button", { name: "Pay" }));
  expect(onClick).not.toHaveBeenCalled();
});

it("styles its child with asChild, e.g. a link", () => {
  render(
    <Button asChild variant="primary">
      <a href="/products">Products</a>
    </Button>,
  );
  const link = screen.getByRole("link", { name: "Products" });
  expect(link).toHaveClass("bg-primary");
  expect(link).not.toHaveAttribute("type");
});
