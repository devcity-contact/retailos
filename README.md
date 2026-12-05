# RetailOS

Offline-first, multi-tenant POS for Sri Lankan general retail, pharmacy and grocery shops.
One private monorepo: backend, web admin, register UI and its Windows and Android shells.

The design, build order and endpoint list live in the documentation repository
(`POS-Doc`), checked out next to this one as `../Doc/`. Start with `../Doc/index.html`
and `../Doc/build-order.html`.

## Layout

| Folder                    | What it holds                                                      | Built with          |
| ------------------------- | ------------------------------------------------------------------ | ------------------- |
| `backend/`                | Spring Boot 4 / Java 25 modular monolith, Flyway migrations, tests | Gradle (Kotlin DSL) |
| `apps/admin/`             | Back-office web app                                                | pnpm + Vite         |
| `apps/register/`          | Register UI, shared by both shells                                 | pnpm + Vite         |
| `apps/register-electron/` | Windows shell                                                      | electron-builder    |
| `apps/register-android/`  | Android shell and Kotlin device plugin                             | Capacitor + Gradle  |
| `packages/`               | `register-core`, `api-client`, `ui`, `i18n`                        | pnpm workspaces     |
| `shared/test-vectors/`    | JSON cases read by both the Java and TypeScript tests              | —                   |
| `infra/`                  | docker compose, Caddy, CI and deploy scripts                       | —                   |

Whether the docs move into `docs/` here is still open (question Q-08 in the docs).

## Prerequisites

Git, Docker Desktop, Node 24 LTS (24.11 or newer) with Corepack, IntelliJ IDEA or VS Code.
Gradle downloads JDK 25 itself; `corepack enable` gives you the pnpm version pinned in `package.json`.

## Working here

- Trunk-based: `main` is always deployable; there is no `develop` branch.
- Branch names: `<type>/<module>/<ticket>-<short-name>`, e.g. `feat/iam/AUTN-09-refresh-rotation`, at most
  60 characters. CI checks them; `git config core.hooksPath .githooks` checks them before every push too.
- Commits and pull request titles: Conventional Commits, e.g. `feat(iam): rotate refresh tokens on every use (AUTN-09)`.
- Squash merge only, and only when the **CI result** check is green. A ruleset on `main` enforces it: every
  change goes through a pull request, and GitHub won't merge one until CI result passes. Details:
  `../Doc/branches.html` and `../Doc/repository.html`.
- Rules for AI coding assistants: `AGENTS.md`.

## TypeScript workspace (WEB-01)

pnpm workspaces (`pnpm-workspace.yaml`): every folder in `apps/` and `packages/` with a `package.json`.

| Package                   | Folder                    | Uses                                | TypeScript settings                   |
| ------------------------- | ------------------------- | ----------------------------------- | ------------------------------------- |
| `@retailos/admin`         | `apps/admin/`             | `ui`, `i18n`, `api-client`          | `tsconfig.browser.json`               |
| `@retailos/register`      | `apps/register/`          | `register-core`, `ui`, `api-client` | `tsconfig.browser.json`               |
| `@retailos/ui`            | `packages/ui/`            | `i18n`                              | `tsconfig.browser.json`               |
| `@retailos/api-client`    | `packages/api-client/`    | —                                   | `tsconfig.browser.json`               |
| `@retailos/i18n`          | `packages/i18n/`          | —                                   | `tsconfig.browser.json`               |
| `@retailos/register-core` | `packages/register-core/` | —                                   | `tsconfig.pure.json`: no DOM, no Node |

- One package uses another with `"@retailos/ui": "workspace:*"` and imports it as `@retailos/ui`. Packages
  export their TypeScript source (`src/index.ts`); Vite compiles it in the app, so there is no build step
  between packages.
- Strict TypeScript for all of them comes from `tsconfig.base.json`: `strict`, `noUncheckedIndexedAccess`,
  no unused code, explicit `override`, and `import type` for types. `pnpm typecheck` checks every package.
- `tools/typescript-rules.test.js` proves these settings still catch the mistakes they are there for.
- Versions that several packages use are in the `catalog:` of `pnpm-workspace.yaml`; a package asks for
  one with `"typescript": "catalog:"`.
- Run a script in one package by its short name: `pnpm --filter admin typecheck`, or start the admin app
  with `pnpm --filter admin dev` (`apps/admin/README.md`).
- `apps/register-electron` and `apps/register-android` join the workspace with their own tasks.

## Front-end tests (WEB-07)

| Kind               | Tool                                                   | Where                                           | Run                                                         |
| ------------------ | ------------------------------------------------------ | ----------------------------------------------- | ----------------------------------------------------------- |
| Unit and component | Vitest + Testing Library, in happy-dom                 | `*.test.ts(x)` next to the code in each package | `pnpm test`, or `pnpm --filter ui test`                     |
| End to end         | Playwright, on the production build, desktop and phone | `apps/admin/e2e/`                               | `pnpm --filter admin build`, then `pnpm --filter admin e2e` |

- Find elements the way a user does: by role and accessible name (`getByRole("button", { name: "Save" })`),
  not by class or test ID. A test that can't find a control by its name has found an accessibility bug.
- CI runs `pnpm test` on every pull request (Lint and unit tests) and the Playwright tests in the
  Admin job, with Playwright's own Chromium. On a failure the report and traces are a build artifact.
- Locally, Playwright can use a browser you already have: `PLAYWRIGHT_CHANNEL=msedge` (or `chrome`).
  Otherwise install its Chromium once: `pnpm --filter admin exec playwright install chromium`.

## Formatting and lint (SET-09)

Style is checked by the build, so it never comes up in review.

| What                                                                                                    | Check                                                                      | Fix                                          |
| ------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------- | -------------------------------------------- |
| Java, Gradle and resource files in `backend/` (Spotless, google-java-format)                            | `./backend/gradlew -p backend spotlessCheck` (part of `check` and `build`) | `./backend/gradlew -p backend spotlessApply` |
| Everything else: TypeScript, JSON, YAML, Markdown (Prettier)                                            | `pnpm format:check`                                                        | `pnpm format`                                |
| TypeScript rules (ESLint): no `any`, no number arithmetic on money (INV-03), `register-core` stays pure | `pnpm lint`                                                                | by hand                                      |

- `pnpm check` runs Prettier, ESLint, `pnpm typecheck`, `pnpm lint:rules` (proves the project's own
  ESLint rules, TypeScript settings, design tokens and translations still hold: `tools/*.test.js`) and
  `pnpm test`.
- Java compiles with `-Xlint:all -Werror`: a compiler warning fails the build.
- Wildcard imports fail `spotlessCheck`; `spotlessApply` can't fix them, so write the imports out.
- Install the tools once with `pnpm install` at the repository root.

Local setup commands are added as the build-order setup tasks (SET-02 onwards) land;
the target is `../Doc/dev-guide.html#setup`.
