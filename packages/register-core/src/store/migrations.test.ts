// The local schema's migration plan (REGA-09): what a database still needs, and the two refusals.
import { describe, expect, it } from "vitest";
import { MIGRATIONS, checksum, pendingMigrations, type MigrationError } from "./migrations.js";

const ran = (count: number) =>
  MIGRATIONS.slice(0, count).map((m) => ({
    version: m.version,
    name: m.name,
    checksum: checksum(m),
  }));

describe("pending migrations", () => {
  it("are all of them for a new database, and none for one up to date", () => {
    expect(pendingMigrations([])).toEqual(MIGRATIONS);
    expect(pendingMigrations(ran(MIGRATIONS.length))).toEqual([]);
  });

  it("are the ones after those it ran", () => {
    expect(pendingMigrations(ran(1))).toEqual(MIGRATIONS.slice(1));
  });

  it("refuse a database from a newer app (TOO_NEW)", () => {
    const newer = [
      ...ran(MIGRATIONS.length),
      { version: MIGRATIONS.length + 1, name: "x", checksum: "0" },
    ];
    expect(() => pendingMigrations(newer)).toThrow(
      expect.objectContaining({ problem: "TOO_NEW" }) as MigrationError,
    );
  });

  it("refuse a migration changed after it ran (MIGRATION_CHANGED)", () => {
    const changed = ran(2).map((row, i) => (i === 1 ? { ...row, checksum: "edited" } : row));
    expect(() => pendingMigrations(changed)).toThrow(
      expect.objectContaining({ problem: "MIGRATION_CHANGED" }) as MigrationError,
    );
  });

  it("are numbered from 1 with no gaps", () => {
    expect(MIGRATIONS.map((m) => m.version)).toEqual(MIGRATIONS.map((_, i) => i + 1));
  });
});
