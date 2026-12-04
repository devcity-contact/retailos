# packages/api-client

`@retailos/api-client`: the TypeScript client for the backend.

- `src/generated/`: generated from the backend's OpenAPI document (openapi-typescript + openapi-fetch).
  Do not edit by hand.
- `src/problem.ts` (WEB-05): API errors. Every error response is RFC 9457 Problem Details with a stable
  `code` (`../../../Doc/api.html#errors`). `problemFrom(response)` reads one, checked with zod, and
  returns `null` for anything else (a proxy's HTML page, plain JSON). Throw `new ApiError(problem)` from
  a call; a `Form` from `@retailos/ui` shows a `VAL-001` problem's `errors` on the matching fields and
  any other problem above its buttons.

`tools/api-problem.test.js` runs `src/problem.ts` directly in Node (`pnpm lint:rules`).
