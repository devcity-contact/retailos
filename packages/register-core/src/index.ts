// Public entry of @retailos/register-core (WEB-01): the register's pure domain (cart, pricing, tax,
// sale, shift, sync). Its tsconfig has no DOM and no Node types, and ESLint keeps out React, shells and
// the UI package (../Doc/dev-guide.html#ts). Modules are exported from here as they are built.
// Relative imports end in .js, so the Windows shell's Node16 type check reads them too (REGA-09).
export {
  MIGRATIONS,
  MigrationError,
  SCHEMA_MIGRATION_TABLE,
  checksum,
  pendingMigrations,
  type Applied,
  type Migration,
  type MigrationProblem,
} from "./store/migrations.js";
export { sha256Hex } from "./store/sha256.js";
