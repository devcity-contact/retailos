# RetailOS

Offline-first, multi-tenant POS for Sri Lankan general retail, pharmacy and grocery shops.
One private monorepo: backend, web admin, register UI and its Windows and Android shells.

The design, build order and endpoint list live in the documentation repository
(`POS-Doc`), checked out next to this one as `../Doc/`. Start with `../Doc/index.html`
and `../Doc/build-order.html`.

## Layout

| Folder | What it holds | Built with |
|---|---|---|
| `backend/` | Spring Boot 4 / Java 25 modular monolith, Flyway migrations, tests | Gradle (Kotlin DSL) |
| `apps/admin/` | Back-office web app | pnpm + Vite |
| `apps/register/` | Register UI, shared by both shells | pnpm + Vite |
| `apps/register-electron/` | Windows shell | electron-builder |
| `apps/register-android/` | Android shell and Kotlin device plugin | Capacitor + Gradle |
| `packages/` | `register-core`, `api-client`, `ui`, `i18n` | pnpm workspaces |
| `shared/test-vectors/` | JSON cases read by both the Java and TypeScript tests | — |
| `infra/` | docker compose, Caddy, CI and deploy scripts | — |

Whether the docs move into `docs/` here is still open (question Q-08 in the docs).

## Prerequisites

Git, Docker Desktop, JDK 25 (Temurin), Node 22 LTS + pnpm 9, IntelliJ IDEA or VS Code.

## Working here

- Trunk-based: `main` is always deployable; there is no `develop` branch.
- Branch names: `<type>/<module>/<ticket>-<short-name>`, e.g. `feat/iam/AUTN-09-refresh-rotation`.
- Commits and pull request titles: Conventional Commits, e.g. `feat(iam): rotate refresh tokens on every use (AUTN-09)`.
- Squash merge only. Details: `../Doc/branches.html` and `../Doc/repository.html`.
- Rules for AI coding assistants: `AGENTS.md`.

Local setup commands are added as the build-order setup tasks (SET-02 onwards) land;
the target is `../Doc/dev-guide.html#setup`.
