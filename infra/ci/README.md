# CI and release scripts (SET-10 to SET-15, WEB-02, WEB-07, WEB-08, REGA-01)

Each CI job is a plain script here, so the pipeline can move off GitHub Actions without a rewrite.
`.github/workflows/ci.yml` only installs the tools, caches them and calls these scripts.

| Script                  | What it does                                                                                                                                                                                                                                                                                            | Fails on                                                                                                               | Runs when                                                              |
| ----------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------- |
| `changed-areas.sh`      | Lists which areas a change touches                                                                                                                                                                                                                                                                      | —                                                                                                                      | first, on every run                                                    |
| `branch-name.sh`        | Checks the pull request's branch name (SET-15), after `branch-name-test.sh` tests the check itself                                                                                                                                                                                                      | a name that breaks `../Doc/branches.html#check` or is longer than 60 characters                                        | pull requests only                                                     |
| `backend.sh`            | `./gradlew build modulithVerify`: Spotless, `-Werror` compile, unit and Testcontainers tests, boundaries, ArchUnit                                                                                                                                                                                      | any failure                                                                                                            | `backend/**`, `shared/test-vectors/**` or `infra/staging/**` changed   |
| `endpoint-list.sh`      | Compares the committed OpenAPI documents with the endpoint list behind `../Doc/endpoints.html` (`tools/build_endpoints.py` in POS-Doc, read from `main` without running it), after `endpoint-list-test.py` tests the check itself (CORE-15)                                                             | an endpoint in the code that isn't listed, or is listed as planned; an endpoint listed as built that isn't in the code | in the Backend job                                                     |
| `permission-matrix.sh`  | Compares the permission matrix on `../Doc/security.html#rbac` with `shared/test-vectors/permission-matrix.json`, which `PermissionMatrixIT` checks the built-in roles against, after `permission-matrix-test.py` tests the check itself (AUTZ-08)                                                       | a permission, role or cell that differs between the page and the file                                                  | in the Backend job                                                     |
| `admin.sh`              | `pnpm --filter admin build` (WEB-02), then checks the committed `routeTree.gen.ts` is up to date and the built `index.html` has no inline script, then the Playwright browser tests on the build, desktop and phone (WEB-07)                                                                            | a build error, a stale route tree, an inline script, a failing browser test                                            | `apps/admin/**`, `packages/**` or the workspace root files changed     |
| `android.sh`            | Builds the register UI, copies it into the Capacitor project and runs `./gradlew assembleDebug assembleRelease` (WEB-08); CI uploads the debug APK. `android-manifest.py`, tested first by `android-manifest-test.py`, checks the unsigned release build is hardened (REGA-08)                          | a build error; a debuggable release, cleartext, backups, or an exported component besides the launcher                 | `apps/register*/**`, `packages/**` or the workspace root files changed |
| `register-electron.sh`  | Builds the register UI and the Windows shell, then starts the shell with Playwright on Windows and checks the page is sandboxed, has no Node, gets only the bridge's functions, runs no inline script and can't leave the app or call other sites (REGA-01); the Electron download is cached by version | a build error, an inline script, a failing shell test                                                                  | `apps/register*/**`, `packages/**` or the workspace root files changed |
| `gradle-cache-ready.sh` | Stops the Gradle daemon and removes lock files, so Gradle User Home can be saved to the GitHub Actions cache. Each Gradle job (Backend, Android) has its own cache entry, keyed on its own build files; a changed key restores the job's previous entry                                                 | —                                                                                                                      | pushes to `main` and manual runs, when the job's cache key is new      |
| `typescript.sh`         | `pnpm install --frozen-lockfile` and `pnpm check`: Prettier, ESLint, type checks, rule tests, and every package's Vitest tests                                                                                                                                                                          | any failure                                                                                                            | every run (formatting covers the whole repository)                     |
| `secret-scan.sh`        | gitleaks over the whole git history                                                                                                                                                                                                                                                                     | any secret                                                                                                             | every run                                                              |
| `dependency-scan.sh`    | OSV-Scanner over every lockfile                                                                                                                                                                                                                                                                         | a critical vulnerability (CVSS 9.0 or more)                                                                            | every run                                                              |
| `static-analysis.sh`    | Semgrep's open-source Java, TypeScript, JavaScript and React rules                                                                                                                                                                                                                                      | an ERROR, HIGH or CRITICAL finding                                                                                     | every run                                                              |

A change to `.github/workflows/` or `infra/ci/` runs everything.

## Branch names (SET-15)

A branch is `<type>/<module>/<ticket>-<short-name>`, at most 60 characters, e.g.
`feat/iam/AUTN-09-refresh-rotation` (rules: `../Doc/branches.html#naming`). The **Branch name** job fails
a pull request whose branch doesn't follow it; the error says which part is wrong. Rename the branch with
`git branch -m <new-name>`, push it and open a new pull request, since GitHub can't move a pull request to
another branch. Release branches (`release/register-1.6`) pass, and so do Renovate's own `renovate/…` branches.

To catch a wrong name before pushing, turn on the hook in `.githooks/` once per clone:

```bash
git config core.hooksPath .githooks
```

`git push --no-verify` skips it once. Test the check after changing it: `bash infra/ci/branch-name-test.sh`.

## Endpoint list (CORE-15)

`../Doc/endpoints.html` lists every endpoint with its status. The **Backend** job checks it against the
code's OpenAPI documents, so the page stays true:

- A new endpoint gets its `E(...)` line in `../Doc/tools/build_endpoints.py` with `status="building"`,
  pushed to POS-Doc before or with the pull request that adds it; until then the check fails.
- An endpoint listed as `built` must be in the code; one listed as `building` may not be there yet.
- Path parameters match by position, so `{id}` and `{productId}` are the same.

Run it locally with `bash infra/ci/endpoint-list.sh`; it reads the sibling `../Doc` checkout when there is one.

## Backend container image (SET-12)

After the backend job passes, the **Backend image** job turns its tested jar into the image
(`backend/Dockerfile`) and runs these scripts in order. Any failure stops it.

| Script                | What it does                                                                                                                                                                           | Fails on                                                                                                                                                                                                                       |
| --------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `image-build.sh`      | Builds `retailos-backend:local` from the single jar in `backend/build/libs`: Spring Boot layers on a Temurin JRE 25 (Alpine), user `10001`                                             | no jar, or more than one                                                                                                                                                                                                       |
| `image-scan.sh`       | Trivy: vulnerabilities in the image's OS packages and Java libraries, and Dockerfile misconfigurations                                                                                 | a CRITICAL vulnerability; a HIGH or CRITICAL misconfiguration                                                                                                                                                                  |
| `image-smoke-test.sh` | Starts the image against a throwaway PostgreSQL with the staging profile, a read-only filesystem and no Linux capabilities                                                             | it doesn't start, doesn't answer HTTP, runs as root, doesn't turn healthy, or answers `/actuator/health` on the public port                                                                                                    |
| `staging-test.sh`     | Runs `infra/staging/compose.yml` with the image and `STAGING_DOMAIN=localhost` (DEPL-01), and checks through Caddy over HTTPS                                                          | the stack doesn't turn healthy; no API, no HTTP→HTTPS redirect, no admin app, or Actuator through Caddy; a port published by anything but Caddy; a writable filesystem                                                         |
| `deploy-test.sh`      | Runs `infra/staging/deploy.sh` against a stand-in VM (Docker-in-Docker with SSH) with the image (DEPL-02), then `infra/staging/reset.sh` (DEPL-04); only when `infra/staging/` changes | a first deploy without an image goes ahead; the stack or admin app doesn't come up; a broken image isn't rolled back; more than 3 admin releases kept; a reset that goes ahead unasked or doesn't leave exactly the demo shops |
| `image-push.sh`       | Pushes to `ghcr.io/devcity-contact/retailos-backend` with the tags `main` and `sha-<first 12 of the commit>`                                                                           | — (runs on `main` only)                                                                                                                                                                                                        |

Deploy by digest, which the push step writes to the job summary, not by the `main` tag.

To try it locally (needs Docker and about 1 GB free on Docker's disk):

```bash
./backend/gradlew -p backend bootJar
bash infra/ci/image-build.sh && bash infra/ci/image-smoke-test.sh && bash infra/ci/staging-test.sh
```

To accept an image vulnerability for a while, add its ID to `.trivyignore` at the repository root, with
a comment and an `exp:YYYY-MM-DD` date.

## Releases (SET-13)

Each app has its own version and tag: `backend-v1.4.0`, `admin-v1.3.0`, `register-v1.6.0` (semantic
versioning). Pushing a tag runs `.github/workflows/release.yml`:

1. `release-tag.sh` checks the tag's format and that it points to a commit on `main`.
2. The backend checks and the image steps above run again on the tagged commit. The image gets the
   version label and is pushed as `ghcr.io/devcity-contact/retailos-backend:<version>`.
3. `release-publish.sh` creates the GitHub Release: the image digest, then the commit subjects that
   changed `backend/` or `shared/test-vectors/` since the previous backend tag.

Only the backend has a release build so far; an `admin-v*` or `register-v*` tag fails until those apps
exist. To release, tag a commit on `main` whose **CI result** passed:

```bash
git switch main && git pull
git tag -a backend-v0.1.0 -m "Backend 0.1.0"
git push origin backend-v0.1.0
```

To preview the notes without creating a release: `RELEASE_DRY_RUN=1 bash infra/ci/release-publish.sh <tag> <digest>`.

The last job, **CI result**, passes only when every job that ran passed. It is the one check to
require before merging; jobs skipped by the path filters don't block it.

Run a script locally from the repository root, for example `bash infra/ci/backend.sh`.
The scan scripts need Docker: they run pinned scanner images from `lib.sh`.

## When a scan fails

- **Secret scan:** rotate the secret first; deleting it from the history doesn't make it safe again.
  For a false positive, add a `gitleaks:allow` comment on that line.
- **Dependency scan:** update the dependency. To accept a vulnerability for a while, add it to
  `osv-scanner.toml` with a reason and an `ignoreUntil` date. Vulnerabilities that don't block
  are still listed; fix high ones within 14 days (NFR-08).
- **Static analysis:** fix the code. For a false positive, add `// nosemgrep: <rule-id>` with a reason.
  Findings that don't block are listed in the job log.

## Dependency updates (Renovate)

`renovate.json` at the repository root. Renovate opens pull requests on Monday mornings (Sri Lanka time):

- one for all patch updates, which merges itself once **CI result** is green;
- one for all minor updates, reviewed by hand;
- one per major update, which is planned work;
- security fixes at any time, without waiting for Monday.

It also updates the action SHAs in `ci.yml` and the scanner images in `lib.sh`, and lists everything on
its Dependency Dashboard issue. It needs the Mend Renovate GitHub app installed on this repository.
