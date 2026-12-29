import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, expect, it, vi } from "vitest";
import { App } from "./App";
import type { DeviceStatus, Shell, ShellInfo, SignInResult, StaffResult } from "./shell";

const GAL01_R01 = { deviceId: "d-1", registerCode: "R01", branchCode: "GAL01" };
const SACHINI = { userId: "u-1", fullName: "Sachini Kumari", roles: ["Cashier"] };
const NIMAL = { userId: "u-2", fullName: "Nimal Perera", roles: ["Manager", "Cashier"] };

function withShell({
  database = { ready: true, schemaVersion: 2 },
  device = { enrolled: false },
  staff = { ok: true, people: [SACHINI, NIMAL] },
  signIn = (userId) =>
    Promise.resolve({ ok: true, person: { userId, fullName: "Sachini Kumari" } }),
}: {
  database?: ShellInfo["database"];
  device?: DeviceStatus;
  staff?: StaffResult;
  signIn?: (userId: string, pin: string) => Promise<SignInResult>;
} = {}) {
  const bridge: Shell = {
    info: () => Promise.resolve({ version: "0.0.0", database }),
    device: () => Promise.resolve(device),
    enroll: vi.fn(() => Promise.resolve({ ok: true as const, device: GAL01_R01 })),
    staff: vi.fn(() => Promise.resolve(staff)),
    signIn: vi.fn(signIn),
    person: () => Promise.resolve(null),
    signOut: vi.fn(() => Promise.resolve()),
  };
  (globalThis as { retailos?: Shell }).retailos = bridge;
  return bridge;
}

const enrolled = { enrolled: true as const, ...GAL01_R01 };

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
  expect(alert).toHaveTextContent("Code for support: KEY_UNREADABLE");
});

it("enrolls a new register with the code, then asks who's working (R-01)", async () => {
  const bridge = withShell();
  render(<App />);

  await userEvent.type(await screen.findByLabelText("Enrollment code"), "k7qm-3xzp-9wtb");
  await userEvent.click(screen.getByRole("button", { name: "Enroll this register" }));

  expect(bridge.enroll).toHaveBeenCalledWith("K7QM-3XZP-9WTB");
  expect(await screen.findByRole("heading", { name: "Who's working?" })).toBeInTheDocument();
  expect(screen.getByRole("status")).toHaveTextContent("GAL01-R01 is set up");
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

it("signs a cashier in with their name and PIN, from the keypad (R-02)", async () => {
  const bridge = withShell({ device: enrolled });
  render(<App />);

  const staff = await screen.findByRole("list", { name: "Staff at this branch" });
  expect(within(staff).getByRole("button", { name: /Nimal Perera/ })).toHaveTextContent(
    "Manager, Cashier",
  );
  await userEvent.click(within(staff).getByRole("button", { name: /Sachini Kumari/ }));
  expect(screen.getByLabelText("PIN for Sachini Kumari")).toHaveFocus();
  for (const key of ["4", "8", "3", "1"]) {
    await userEvent.click(screen.getByRole("button", { name: key }));
  }
  await userEvent.click(screen.getByRole("button", { name: "Sign in" }));

  expect(bridge.signIn).toHaveBeenCalledWith("u-1", "4831");
  expect(await screen.findByRole("heading", { name: "Hello, Sachini Kumari" })).toBeInTheDocument();

  await userEvent.click(screen.getByRole("button", { name: "Sign out" }));
  expect(bridge.signOut).toHaveBeenCalled();
  expect(await screen.findByRole("heading", { name: "Who's working?" })).toBeInTheDocument();
});

it("asks for a name before the PIN", async () => {
  const bridge = withShell({ device: enrolled });
  render(<App />);

  await userEvent.type(await screen.findByLabelText("PIN"), "4831");
  await userEvent.click(screen.getByRole("button", { name: "Sign in" }));

  expect(screen.getByRole("alert")).toHaveTextContent("Choose your name first.");
  expect(bridge.signIn).not.toHaveBeenCalled();
});

it("says a PIN was wrong, and clears it", async () => {
  withShell({
    device: enrolled,
    signIn: () => Promise.resolve({ ok: false, problem: "WRONG_PIN" }),
  });
  render(<App />);

  await userEvent.click(await screen.findByRole("button", { name: /Sachini Kumari/ }));
  await userEvent.type(screen.getByLabelText("PIN for Sachini Kumari"), "9999");
  await userEvent.click(screen.getByRole("button", { name: "Sign in" }));

  expect(await screen.findByRole("alert")).toHaveTextContent("Wrong PIN.");
  expect(screen.getByLabelText("PIN for Sachini Kumari")).toHaveValue("");
});

it("says how long to wait after too many wrong PINs", async () => {
  withShell({
    device: enrolled,
    signIn: () => Promise.resolve({ ok: false, problem: "LOCKED_OUT", retryAfterSeconds: 290 }),
  });
  render(<App />);

  await userEvent.click(await screen.findByRole("button", { name: /Sachini Kumari/ }));
  await userEvent.type(screen.getByLabelText("PIN for Sachini Kumari"), "1234");
  await userEvent.click(screen.getByRole("button", { name: "Sign in" }));

  expect(await screen.findByRole("alert")).toHaveTextContent("Try again in 5 minutes");
});

it("offers to try again when the staff can't be loaded", async () => {
  const bridge = withShell({ device: enrolled, staff: { ok: false, problem: "OFFLINE" } });
  render(<App />);

  expect(await screen.findByRole("alert")).toHaveTextContent("Can't reach RetailOS");
  await userEvent.click(screen.getByRole("button", { name: "Try again" }));
  expect(bridge.staff).toHaveBeenCalledTimes(2);
});
