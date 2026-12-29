import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, expect, it, vi } from "vitest";
import { App } from "./App";
import type { DeviceStatus, EnrollResult, Shell, ShellInfo } from "./shell";

const GAL01_R01 = { deviceId: "d-1", registerCode: "R01", branchCode: "GAL01" };

function withShell({
  database = { ready: true, schemaVersion: 2 },
  device = { enrolled: false },
  enroll = () => Promise.resolve({ ok: true, device: GAL01_R01 }),
}: {
  database?: ShellInfo["database"];
  device?: DeviceStatus;
  enroll?: (code: string) => Promise<EnrollResult>;
} = {}) {
  const bridge: Shell = {
    info: () => Promise.resolve({ version: "0.0.0", database }),
    device: () => Promise.resolve(device),
    enroll: vi.fn(enroll),
  };
  (globalThis as { retailos?: Shell }).retailos = bridge;
  return bridge;
}

afterEach(() => {
  delete (globalThis as { retailos?: Shell }).retailos;
});

it("starts with the register's name and the next step, without a shell", () => {
  render(<App />);
  expect(screen.getByRole("heading", { name: "RetailOS Register" })).toBeInTheDocument();
  expect(screen.getByText("Set up this device to start selling.")).toBeInTheDocument();
});

it("says why the data can't be opened, and what to do (REGA-02)", async () => {
  withShell({ database: { ready: false, problem: "KEY_UNREADABLE" } });
  render(<App />);

  const alert = await screen.findByRole("alert");
  expect(alert).toHaveTextContent("This register's data can't be opened");
  expect(alert).toHaveTextContent("Sign in to Windows as the user who set up this register");
  expect(alert).toHaveTextContent("Code for support: KEY_UNREADABLE");
});

it("enrolls a new register with the code from the back office (R-01)", async () => {
  const bridge = withShell();
  render(<App />);

  await userEvent.type(await screen.findByLabelText("Enrollment code"), "k7qm-3xzp-9wtb");
  await userEvent.click(screen.getByRole("button", { name: "Enroll this register" }));

  expect(bridge.enroll).toHaveBeenCalledWith("K7QM-3XZP-9WTB");
  expect(await screen.findByRole("heading", { name: "GAL01-R01 is set up" })).toBeInTheDocument();
  expect(screen.getByText(/belongs to branch GAL01/)).toBeInTheDocument();
});

it("checks the code's shape first", async () => {
  const bridge = withShell();
  render(<App />);

  await userEvent.type(await screen.findByLabelText("Enrollment code"), "K7QM-3XZP");
  await userEvent.click(screen.getByRole("button", { name: "Enroll this register" }));

  expect(screen.getByLabelText("Enrollment code")).toHaveAccessibleDescription(
    /The code has 12 letters and numbers/,
  );
  expect(bridge.enroll).not.toHaveBeenCalled();
});

it("says why the server refused the code, and keeps it to fix", async () => {
  withShell({ enroll: () => Promise.resolve({ ok: false, problem: "CODE_INVALID" }) });
  render(<App />);

  await userEvent.type(await screen.findByLabelText("Enrollment code"), "K7QM-3XZP-9WTB");
  await userEvent.click(screen.getByRole("button", { name: "Enroll this register" }));

  expect(await screen.findByRole("alert")).toHaveTextContent("That code doesn't work");
  expect(screen.getByLabelText("Enrollment code")).toHaveValue("K7QM-3XZP-9WTB");
});

it("shows an enrolled register as which it is", async () => {
  withShell({ device: { enrolled: true, ...GAL01_R01 } });
  render(<App />);
  expect(await screen.findByRole("heading", { name: "GAL01-R01 is set up" })).toBeInTheDocument();
});
