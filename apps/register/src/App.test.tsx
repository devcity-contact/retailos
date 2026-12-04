import { render, screen } from "@testing-library/react";
import { expect, it } from "vitest";
import { App } from "./App";

it("starts with the register's name and the next step", () => {
  render(<App />);
  expect(screen.getByRole("heading", { name: "RetailOS Register" })).toBeInTheDocument();
  expect(screen.getByText("Set up this device to start selling.")).toBeInTheDocument();
});
