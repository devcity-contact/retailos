# shared/test-vectors

JSON test cases for tax, pricing, rounding and GS1 parsing. Both the Java and the TypeScript
test suites read these files, so both sides compute the same answers (ADR-012).

| File            | Cases                                                                                                          | Read by                                                                                      |
| --------------- | -------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------- |
| `rounding.json` | Money to 4 places and quantities to 3, line amounts, rounding to cents and to rupees: HALF_UP (BR-03, CORE-01) | `MoneyTest`, `QuantityTest` (backend); `packages/register-core` with decimal.js from REGX-01 |

Every value is a decimal string, never a JSON number (INV-03). A change here reruns the backend tests.
