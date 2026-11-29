# CI scripts (SET-10)

Each CI job is a plain script here, so the pipeline can move off GitHub Actions without a rewrite.
`.github/workflows/ci.yml` only installs the tools, caches them and calls these scripts.

| Script             | What it does                                                                                                       | Runs when                                          |
| ------------------ | ------------------------------------------------------------------------------------------------------------------ | -------------------------------------------------- |
| `changed-areas.sh` | Lists which areas a change touches                                                                                 | first, on every run                                |
| `backend.sh`       | `./gradlew build modulithVerify`: Spotless, `-Werror` compile, unit and Testcontainers tests, boundaries, ArchUnit | `backend/**` or `shared/test-vectors/**` changed   |
| `typescript.sh`    | `pnpm install --frozen-lockfile` and `pnpm check`: Prettier, ESLint, rule tests                                    | every run (formatting covers the whole repository) |

A change to `.github/workflows/` or `infra/ci/` runs everything.

The last job, **CI result**, passes only when every job that ran passed. It is the one check to
require before merging; jobs skipped by the path filters don't block it.

Run a script locally from the repository root, for example `bash infra/ci/backend.sh`.
