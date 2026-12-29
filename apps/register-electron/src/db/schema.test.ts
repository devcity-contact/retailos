// The Windows shell's copy of the local schema (REGA-09) is the one in @retailos/register-core, which
// the Android shell runs: the same migrations, in the same order, with the same checksums. Add a
// migration to both in one change; this test fails until they match.
import {
  MIGRATIONS as SHARED,
  SCHEMA_MIGRATION_TABLE,
  checksum as sharedChecksum,
} from "@retailos/register-core";
import { createHash } from "node:crypto";
import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import { MIGRATIONS } from "./migrations.js";

describe("the local schema", () => {
  it("is the same migrations on Windows and Android", () => {
    expect(MIGRATIONS).toEqual(SHARED);
  });

  it("has the same checksums: node:crypto's SHA-256 and the shared one agree", () => {
    for (const migration of MIGRATIONS) {
      const node = createHash("sha256").update(migration.sql).digest("hex");
      expect(sharedChecksum(migration)).toBe(node);
    }
  });

  it("keeps its runs in the same schema_migration table", () => {
    const source = readFileSync(new URL("./migrations.ts", import.meta.url), "utf8");
    const normalise = (sql: string) => sql.replace(/\s+/g, " ").trim();
    expect(normalise(source)).toContain(normalise(SCHEMA_MIGRATION_TABLE));
  });
});
