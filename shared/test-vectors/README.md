# shared/test-vectors

JSON test cases for tax, pricing, rounding and GS1 parsing. Both the Java and the TypeScript
test suites read these files, so both sides compute the same answers (ADR-012).

| File                     | Cases                                                                                                                                                     | Read by                                                                                                                                       |
| ------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------- |
| `rounding.json`          | Money to 4 places and quantities to 3, line amounts, rounding to cents and to rupees: HALF_UP (BR-03, CORE-01)                                            | `MoneyTest`, `QuantityTest` (backend); `packages/register-core` with decimal.js from REGX-01                                                  |
| `business-date.json`     | The business date of a UTC moment in Asia/Colombo, and when a business date starts (INV-15, CORE-03)                                                      | `BusinessCalendarTest` (backend); `packages/register-core` with `@date-fns/tz`, which also works out `business_date` (PUSH-06)                |
| `permission-matrix.json` | Each built-in role's permissions, as the matrix on `../Doc/security.html#rbac` shows them: the page's cell text, empty for none (AUTZ-08)                 | `PermissionMatrixIT` (backend); `infra/ci/permission-matrix.py` against the page; `packages/register-core` when it checks permissions offline |
| `gs1.json`               | GS1 element strings (AIs 01, 10, 17, 21 and others; raw, prefixed or bracketed), whether a scan is one, and scale labels with a weight or price (CATL-06) | `Gs1VectorsTest` (backend); `packages/register-core` from REGC-04                                                                             |

Every decimal is a string, never a JSON number (INV-03); times are ISO-8601 strings. A change here reruns the backend tests.
