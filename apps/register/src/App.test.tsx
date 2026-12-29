import { render, screen } from "@testing-library/react";
import { afterEach, expect, it } from "vitest";
import { App } from "./App";
import type { Shell } from "./shell";

const withShell = (database: Awaited<ReturnType<Shell["info"]>>["database"]) => {
  (globalThis as { retailos?: Shell }).retailos = {
    info: () => Promise.resolve({ version: "0.0.0", database }),
  };
};

afterEach(() => {
  delete (globalThis as { retailos?: Shell }).retailos;
});

it("starts with the register's name and the next step", () => {
  render(<App />);
  expect(screen.getByRole("heading", { name: "RetailOS Register" })).toBeInTheDocument();
  expect(screen.getByText("Set up this device to start selling.")).toBeInTheDocument();
});

it("starts as usual when the Windows shell opened its database", async () => {
  withShell({ ready: true, schemaVersion: 1 });
  render(<App />);
  expect(await screen.findByText("Set up this device to start selling.")).toBeInTheDocument();
});

it("says why the data can't be opened, and what to do (REGA-02)", async () => {
  withShell({ ready: false, problem: "KEY_UNREADABLE" });
  render(<App />);

  const alert = await screen.findByRole("alert");
  expect(alert).toHaveTextContent("This register's data can't be opened");
  expect(alert).toHaveTextContent("Sign in to Windows as the user who set up this register");
  expect(alert).toHaveTextContent("Code for support: KEY_UNREADABLE");
});
