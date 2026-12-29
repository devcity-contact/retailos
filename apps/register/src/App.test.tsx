import { Capacitor } from "@capacitor/core";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, expect, it, vi } from "vitest";
import { App } from "./App";
import { i18n } from "./i18n";
import type {
  DeviceSettings,
  LockStatus,
  DeviceStatus,
  SaveSettingsResult,
  RegisterStatus,
  Shell,
  ShellInfo,
  SignInResult,
  StaffResult,
} from "./shell";

const GAL01_R01 = { deviceId: "d-1", registerCode: "R01", branchCode: "GAL01" };
const SACHINI = { userId: "u-1", fullName: "Sachini Kumari", roles: ["Cashier"] };
const NIMAL = { userId: "u-2", fullName: "Nimal Perera", roles: ["Manager", "Cashier"] };
const DEFAULTS: DeviceSettings = {
  printer: {
    connection: "usb",
    address: null,
    port: 9100,
    paperWidth: 80,
    rasterScripts: true,
    drawerOnCash: true,
    copies: 1,
  },
  scanner: { suffix: "enter", prefix: "", beep: true },
  display: { theme: "light", language: "en" },
};
const ONLINE: RegisterStatus = {
  connection: {
    state: "ONLINE",
    checkedAt: "2026-12-29T09:00:00Z",
    latencyMs: 38,
    lastOnlineAt: "2026-12-29T09:00:00Z",
  },
  clockSkewMs: 1_200,
  storage: { freeMb: 43_622, databaseMb: 1.5 },
  app: { version: "1.6.0", minimumVersion: "1.6.0", belowMinimum: false },
};

function withShell({
  database = { ready: true, schemaVersion: 2 },
  device = { enrolled: false },
  staff = { ok: true, people: [SACHINI, NIMAL] },
  signIn = (userId) =>
    Promise.resolve({
      ok: true,
      person: { userId, fullName: "Sachini Kumari", permissions: ["sale.create"] },
    }),
  status = ONLINE,
  tested = ONLINE,
  settings = DEFAULTS,
  save = (sent) => Promise.resolve({ ok: true, settings: sent }),
  lock = { locked: false },
  checked = { locked: false },
}: {
  database?: ShellInfo["database"];
  device?: DeviceStatus;
  staff?: StaffResult;
  signIn?: (userId: string, pin: string) => Promise<SignInResult>;
  status?: RegisterStatus;
  tested?: RegisterStatus;
  settings?: DeviceSettings;
  save?: (settings: DeviceSettings) => Promise<SaveSettingsResult>;
  lock?: LockStatus;
  checked?: LockStatus;
} = {}) {
  const bridge: Shell = {
    info: () => Promise.resolve({ version: "0.0.0", database }),
    device: () => Promise.resolve(device),
    enroll: vi.fn(() => Promise.resolve({ ok: true as const, device: GAL01_R01 })),
    staff: vi.fn(() => Promise.resolve(staff)),
    signIn: vi.fn(signIn),
    person: () => Promise.resolve(null),
    signOut: vi.fn(() => Promise.resolve()),
    status: vi.fn(() => Promise.resolve(status)),
    testConnection: vi.fn(() => Promise.resolve(tested)),
    settings: vi.fn(() => Promise.resolve(settings)),
    saveSettings: vi.fn(save),
    lock: vi.fn(() => Promise.resolve(lock)),
    checkLock: vi.fn(() => Promise.resolve(checked)),
  };
  (globalThis as { retailos?: Shell }).retailos = bridge;
  return bridge;
}

const enrolled = { enrolled: true as const, ...GAL01_R01 };

afterEach(async () => {
  delete (globalThis as { retailos?: Shell }).retailos;
  delete document.documentElement.dataset["theme"];
  await i18n.changeLanguage("en");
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

it("shows the register's status without signing in, and goes back (R-19)", async () => {
  withShell({ device: enrolled });
  render(<App />);

  await userEvent.click(await screen.findByRole("button", { name: "Register status" }));

  const connection = await screen.findByRole("region", { name: "Connection" });
  expect(connection).toHaveTextContent("Online · 38 ms");
  expect(screen.getByRole("region", { name: "Clock" })).toHaveTextContent("In sync");
  expect(screen.getByRole("region", { name: "Clock" })).toHaveTextContent("by 1 s");
  expect(screen.getByRole("region", { name: "Storage" })).toHaveTextContent("42.6 GB free");
  expect(screen.getByRole("region", { name: "Storage" })).toHaveTextContent("1.5 MB");
  const app = screen.getByRole("region", { name: "App" });
  expect(app).toHaveTextContent("Version 1.6.0");
  expect(app).toHaveTextContent("Up to date");
  expect(app).toHaveTextContent("GAL01 · Register R01");
  expect(app).toHaveTextContent("Device d-1");
  expect(screen.queryByText("Needs attention")).not.toBeInTheDocument();

  await userEvent.click(screen.getByRole("button", { name: "Back" }));
  expect(await screen.findByRole("heading", { name: "Who's working?" })).toBeInTheDocument();
});

it("tests the connection on request, and marks what needs attention", async () => {
  const bridge = withShell({
    device: enrolled,
    tested: {
      connection: {
        state: "OFFLINE",
        checkedAt: "2026-12-29T09:05:00Z",
        latencyMs: null,
        lastOnlineAt: "2026-12-29T09:00:00Z",
      },
      clockSkewMs: -420_000,
      storage: { freeMb: 512, databaseMb: 1.5 },
      app: { version: "1.6.0", minimumVersion: "1.7.0", belowMinimum: true },
    },
  });
  render(<App />);
  await userEvent.click(await screen.findByRole("button", { name: "Register status" }));
  await screen.findByRole("region", { name: "Connection" });

  await userEvent.click(screen.getByRole("button", { name: "Test connection" }));

  expect(bridge.testConnection).toHaveBeenCalledOnce();
  const connection = screen.getByRole("region", { name: "Connection" });
  expect(connection).toHaveTextContent("Offline");
  expect(connection).toHaveTextContent("last online at");
  expect(within(connection).getByText("Needs attention")).toBeInTheDocument();
  const clock = screen.getByRole("region", { name: "Clock" });
  expect(clock).toHaveTextContent("420 s behind");
  expect(clock).toHaveTextContent("Fix the date and time in Windows settings.");
  expect(screen.getByRole("region", { name: "Storage" })).toHaveTextContent("512 MB free");
  expect(screen.getByRole("region", { name: "App" })).toHaveTextContent(
    "Update needed: RetailOS works with 1.7.0 or newer.",
  );
  expect(screen.getAllByText("Needs attention")).toHaveLength(4);
});

it("opens the status from the signed-in screen too, and comes back to it", async () => {
  withShell({ device: enrolled });
  render(<App />);
  await userEvent.click(await screen.findByRole("button", { name: /Sachini Kumari/ }));
  for (const digit of "1234") {
    await userEvent.click(screen.getByRole("button", { name: digit }));
  }
  await userEvent.click(screen.getByRole("button", { name: "Sign in" }));
  await screen.findByRole("heading", { name: "Hello, Sachini Kumari" });

  await userEvent.click(screen.getByRole("button", { name: "Register status" }));
  await screen.findByRole("region", { name: "Connection" });
  await userEvent.click(screen.getByRole("button", { name: "Back" }));

  expect(await screen.findByRole("heading", { name: "Hello, Sachini Kumari" })).toBeInTheDocument();
});

const MANAGER = (userId: string) =>
  Promise.resolve({
    ok: true as const,
    person: { userId, fullName: "Nimal Perera", permissions: ["device.manage", "sale.create"] },
  });

async function signInAs(name: RegExp) {
  await userEvent.click(await screen.findByRole("button", { name }));
  for (const digit of "1234") {
    await userEvent.click(screen.getByRole("button", { name: digit }));
  }
  await userEvent.click(screen.getByRole("button", { name: "Sign in" }));
}

it("shows device settings to a manager only (R-20)", async () => {
  withShell({ device: enrolled });
  render(<App />);
  await signInAs(/Sachini Kumari/);
  await screen.findByRole("heading", { name: "Hello, Sachini Kumari" });
  expect(screen.queryByRole("button", { name: "Device settings" })).not.toBeInTheDocument();
});

it("saves a network printer, after asking for its address", async () => {
  const bridge = withShell({ device: enrolled, signIn: MANAGER });
  render(<App />);
  await signInAs(/Nimal Perera/);
  await userEvent.click(await screen.findByRole("button", { name: "Device settings" }));
  await screen.findByRole("heading", { name: "Device settings" });

  const save = screen.getByRole("button", { name: "Save" });
  expect(save).toBeDisabled();
  await userEvent.click(
    within(screen.getByRole("group", { name: "Connection" })).getByRole("button", {
      name: "Network",
    }),
  );
  expect(screen.getByText("You have unsaved changes on this register.")).toBeInTheDocument();
  await userEvent.click(save);
  expect(await screen.findByRole("alert")).toHaveTextContent("Type the network printer's address.");
  expect(bridge.saveSettings).not.toHaveBeenCalled();

  await userEvent.type(screen.getByLabelText("Printer address"), " 192.168.1.50 ");
  await userEvent.click(
    within(screen.getByRole("group", { name: "Paper width" })).getByRole("button", {
      name: "58 mm",
    }),
  );
  await userEvent.click(screen.getByRole("switch", { name: "Open the cash drawer on cash sales" }));
  await userEvent.click(save);

  expect(bridge.saveSettings).toHaveBeenCalledWith({
    ...DEFAULTS,
    printer: {
      ...DEFAULTS.printer,
      connection: "network",
      address: "192.168.1.50",
      paperWidth: 58,
      drawerOnCash: false,
    },
  });
  expect(await screen.findByText("Saved on this register.")).toBeInTheDocument();
  expect(save).toBeDisabled();

  await userEvent.click(screen.getByRole("button", { name: "Back" }));
  expect(await screen.findByRole("heading", { name: "Hello, Nimal Perera" })).toBeInTheDocument();
});

it("says when the shell refuses the save, and discards changes on request", async () => {
  withShell({
    device: enrolled,
    signIn: MANAGER,
    save: () => Promise.resolve({ ok: false, problem: "NOT_ALLOWED" }),
  });
  render(<App />);
  await signInAs(/Nimal Perera/);
  await userEvent.click(await screen.findByRole("button", { name: "Device settings" }));
  await userEvent.click(await screen.findByRole("button", { name: "Scanner" }));
  await userEvent.click(screen.getByRole("switch", { name: "Beep on scan" }));
  await userEvent.click(screen.getByRole("button", { name: "Save" }));

  expect(await screen.findByRole("alert")).toHaveTextContent(
    "Only an owner or manager at this branch can change these settings.",
  );
  await userEvent.click(screen.getByRole("button", { name: "Discard" }));
  expect(screen.getByRole("switch", { name: "Beep on scan" })).toBeChecked();
});

it("tests the scanner: shows what arrived and the key that ended it", async () => {
  withShell({ device: enrolled, signIn: MANAGER });
  render(<App />);
  await signInAs(/Nimal Perera/);
  await userEvent.click(await screen.findByRole("button", { name: "Device settings" }));
  await userEvent.click(await screen.findByRole("button", { name: "Scanner" }));

  await userEvent.type(screen.getByLabelText("Test the scanner"), "4791111000011{Enter}");
  expect(screen.getByText("Read 4791111000011, ended with Enter")).toBeInTheDocument();
  expect(screen.getByLabelText("Test the scanner")).toHaveValue("");
});

it("shows the register in its saved language and theme from the start", async () => {
  withShell({
    device: enrolled,
    signIn: MANAGER,
    settings: { ...DEFAULTS, display: { theme: "dark", language: "si" } },
  });
  render(<App />);

  expect(await screen.findByRole("heading", { level: 1 })).toHaveTextContent(
    i18n.t("register.signin.title", { lng: "si" }),
  );
  expect(document.documentElement.dataset["theme"]).toBe("dark");
});

it("switches the language as soon as it is saved", async () => {
  withShell({ device: enrolled, signIn: MANAGER });
  render(<App />);
  await signInAs(/Nimal Perera/);
  await userEvent.click(await screen.findByRole("button", { name: "Device settings" }));
  await userEvent.click(await screen.findByRole("button", { name: "Display & language" }));
  await userEvent.click(screen.getByRole("button", { name: "தமிழ்" }));
  await userEvent.click(screen.getByRole("button", { name: "Dark" }));
  await userEvent.click(screen.getByRole("button", { name: "Save" }));

  expect(
    await screen.findByRole("heading", { name: i18n.t("register.settings.title", { lng: "ta" }) }),
  ).toBeInTheDocument();
  expect(document.documentElement.dataset["theme"]).toBe("dark");
});

const LOCKED: LockStatus = { locked: true, since: "2026-12-29T09:00:00Z" };

it("shows the lock screen from start on a locked register, and asks nobody to sign in (REGA-07)", async () => {
  const bridge = withShell({ device: enrolled, lock: LOCKED, checked: LOCKED });
  render(<App />);

  expect(
    await screen.findByRole("heading", { name: "This register is locked" }),
  ).toBeInTheDocument();
  expect(screen.getByText(/GAL01 · Register R01 · locked since/)).toBeInTheDocument();
  expect(bridge.staff).not.toHaveBeenCalled();

  await userEvent.click(screen.getByRole("button", { name: "Check again" }));
  expect(await screen.findByRole("alert")).toHaveTextContent("Still locked.");
  expect(bridge.checkLock).toHaveBeenCalledOnce();
});

it("opens on sign-in once the server lets the register in again", async () => {
  withShell({ device: enrolled, lock: LOCKED });
  render(<App />);
  await userEvent.click(await screen.findByRole("button", { name: "Check again" }));
  expect(await screen.findByRole("heading", { name: "Who's working?" })).toBeInTheDocument();
});

it("shows the status screen from the lock screen, and comes back to it", async () => {
  withShell({ device: enrolled, lock: LOCKED });
  render(<App />);
  await userEvent.click(await screen.findByRole("button", { name: "Register status" }));
  await screen.findByRole("region", { name: "Connection" });
  await userEvent.click(screen.getByRole("button", { name: "Back" }));
  expect(
    await screen.findByRole("heading", { name: "This register is locked" }),
  ).toBeInTheDocument();
});

it("goes to the lock screen as soon as sign-in hears the register was locked", async () => {
  const bridge = withShell({
    device: enrolled,
    staff: { ok: false, problem: "DEVICE_LOCKED" },
  });
  vi.mocked(bridge.lock).mockResolvedValueOnce({ locked: false }).mockResolvedValue(LOCKED);
  render(<App />);
  expect(
    await screen.findByRole("heading", { name: "This register is locked" }),
  ).toBeInTheDocument();
});

it("goes to the lock screen while signed in, at the next check", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  try {
    const bridge = withShell({ device: enrolled });
    render(<App />);
    await signInAs(/Sachini Kumari/);
    await screen.findByRole("heading", { name: "Hello, Sachini Kumari" });

    vi.mocked(bridge.lock).mockResolvedValue(LOCKED);
    await vi.advanceTimersByTimeAsync(5_000);
    expect(
      await screen.findByRole("heading", { name: "This register is locked" }),
    ).toBeInTheDocument();
  } finally {
    vi.useRealTimers();
  }
});

it("opens by itself once the shell hears the register was let in again", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  try {
    const bridge = withShell({ device: enrolled, lock: LOCKED });
    render(<App />);
    await screen.findByRole("heading", { name: "This register is locked" });

    vi.mocked(bridge.lock).mockResolvedValue({ locked: false });
    await vi.advanceTimersByTimeAsync(5_000);
    expect(await screen.findByRole("heading", { name: "Who's working?" })).toBeInTheDocument();
  } finally {
    vi.useRealTimers();
  }
});

it("opens the encrypted database on Android first, then the start screen (REGA-09)", async () => {
  const platform = vi.spyOn(Capacitor, "getPlatform").mockReturnValue("android");
  vi.doMock("./android/start", () => ({
    startAndroid: () => Promise.resolve({ ready: true, schemaVersion: 3 }),
  }));
  try {
    render(<App />);
    expect(await screen.findByRole("heading", { name: "RetailOS Register" })).toBeInTheDocument();
  } finally {
    platform.mockRestore();
    vi.doUnmock("./android/start");
  }
});

it("says on Android why the data can't be opened, in the device's terms", async () => {
  const platform = vi.spyOn(Capacitor, "getPlatform").mockReturnValue("android");
  vi.doMock("./android/start", () => ({
    startAndroid: () => Promise.resolve({ ready: false, problem: "KEY_UNREADABLE" }),
  }));
  try {
    render(<App />);
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("can't be read on this device");
    expect(alert).not.toHaveTextContent("Windows");
    expect(alert).toHaveTextContent("Code for support: KEY_UNREADABLE");
  } finally {
    platform.mockRestore();
    vi.doUnmock("./android/start");
  }
});
