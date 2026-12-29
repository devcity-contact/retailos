// The encrypted local database (REGA-02) in the real app: made on first start with a key Windows
// DPAPI wraps for this user, opened again on the next, and a register that can't open it says why.
// ../Doc/security.html#register-security.
import { expect, test } from "@playwright/test";
import { readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { MIGRATIONS } from "../src/db/migrations.js";
import { info, launch, newDataDir, removeDataDir } from "./launch.js";

test("the first start makes an encrypted database, and the next opens it again", async () => {
  const dir = newDataDir();
  const first = await launch(dir);
  expect((await info(first.page)).database).toEqual({
    ready: true,
    schemaVersion: MIGRATIONS.length,
  });
  await first.app.close();

  const database = readFileSync(join(dir, "register.db"));
  expect(database.subarray(0, 15).toString("latin1")).not.toBe("SQLite format 3");
  // A DPAPI blob, not the 32 bytes of the key itself.
  expect(readFileSync(join(dir, "register.key")).length).toBeGreaterThan(32);

  const again = await launch(dir);
  expect((await info(again.page)).database).toEqual({
    ready: true,
    schemaVersion: MIGRATIONS.length,
  });
  await expect(again.page.getByRole("heading", { level: 1 })).toHaveText("Set up this register");
  await again.app.close();
  removeDataDir(dir);
});

test("a key Windows can't unwrap stops the register, and it says what to do", async () => {
  const dir = newDataDir();
  const first = await launch(dir);
  await first.app.close();
  writeFileSync(join(dir, "register.key"), "a key from another computer");

  const again = await launch(dir);
  expect((await info(again.page)).database).toEqual({ ready: false, problem: "KEY_UNREADABLE" });
  const alert = again.page.getByRole("alert");
  await expect(alert).toContainText("This register's data can't be opened");
  await expect(alert).toContainText("Code for support: KEY_UNREADABLE");
  await again.app.close();
  removeDataDir(dir);
});
