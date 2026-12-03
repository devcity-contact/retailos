<!--
Title: a Conventional Commit with the task ID, e.g. "feat(iam): rotate refresh tokens (AUTN-09)".
It becomes the one commit on main (squash merge), and the release notes are built from it.
-->

## What and why

Task: <!-- build-order ID, e.g. AUTN-09, or GH-<issue> -->
Requirements: <!-- F-xxx, BR-xx, NFR-xx -->

<!-- What changes, and why. Link the ../Doc/ page it implements. -->

## How it was tested

<!-- Commands you ran, what you checked by hand. For a screen: steps to try it, and screenshots. -->

## Security checklist

<!-- ../Doc/security.html#security-checklist. Tick each item, or write "n/a" next to it. -->

- [ ] New endpoint has `@PreAuthorize` with a specific permission, plus a test that a cashier token is refused.
- [ ] New table has `tenant_id`, an RLS policy and a row in `TenantIsolationIT`.
- [ ] No secrets, tokens, PINs or personal data in logs, errors or analytics.
- [ ] Money uses `BigDecimal` / `decimal.js`. Inputs are validated with limits (max quantity, max discount).
- [ ] Audit entry added for any action on money, stock, permissions or settings.
- [ ] New dependency checked for licence and maintenance status, and listed in `../Doc/tech-stack.html`.

## Before merging

- [ ] The matching `../Doc/` page is updated (and `tools/build_endpoints.py` if an endpoint changed).
- [ ] **CI result** is green. GitHub doesn't block the merge on the free plan, so this is a team rule.
