# infra

docker compose for the local stack, the staging stack with Caddy (`infra/staging/`), CI scripts (`infra/ci/`) and deploy scripts.

## Local stack (SET-08)

Docker Desktop must be running. From the repository root:

```sh
docker compose -f infra/docker-compose.yml up -d     # start; the first run downloads the images
docker compose -f infra/docker-compose.yml ps        # postgres and s3 should say "healthy"
./backend/gradlew -p backend bootRun                 # the backend's local profile connects to it
```

| Service    | What it is                        | Address                                              | Login                                                           |
| ---------- | --------------------------------- | ---------------------------------------------------- | --------------------------------------------------------------- |
| `postgres` | PostgreSQL 18                     | `localhost:5432`, database `retailos`                | `retailos` / `retailos`                                         |
| `s3`       | S3-compatible storage (SeaweedFS) | `http://localhost:8333`, bucket `retailos-local`     | access key `retailos-local`, secret key `retailos-local-secret` |
| `mailpit`  | Catches every e-mail              | SMTP `localhost:1025`, inbox `http://localhost:8025` | none                                                            |

- `s3-init` runs once after `s3` is healthy, creates the bucket if needed and exits.
- Every port listens on `127.0.0.1` only.
- The data survives `down` and restarts. `docker compose -f infra/docker-compose.yml down -v` deletes it.
- To change a port or a login, copy `infra/.env.example` to `infra/.env` and edit it. `.env` is never
  committed. If you change the database login, set `DB_URL`, `DB_USER` or `DB_PASSWORD` for the backend too.
- These logins only exist on your computer. Staging and production get their own from the host's
  secret store (see `../Doc/deployment.html#configuration`).
- `pg_stat_statements` is preloaded, as in every environment; the migrations create the extensions.
- The migrations create the database roles `retailos_app` and `retailos_reporting` (DB-02), without a
  login. Locally the backend connects as `retailos`, the owner, and runs the migrations on start; staging
  and production run them as their own step first and the backend connects as `retailos_app` (DEPL-03).

## Staging (DEPL-01)

One VM with Docker Compose: Caddy (automatic HTTPS), the backend image and PostgreSQL 18, in
`infra/staging/`. Full walk-through: `../Doc/deployment.html#staging`.

| File           | What it is                                                                                                                                                                                                                                                                                                           |
| -------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `compose.yml`  | The stack. A one-shot `migrate` service applies the migrations as the owner `retailos_migrator` and gives `retailos_app` its login before the backend starts (DEPL-03). Only Caddy publishes ports (80, 443); the backend, Caddy and the file storage (SeaweedFS, CATL-07) run read-only, without Linux capabilities |
| `Caddyfile`    | `api.<STAGING_DOMAIN>` to the backend, only while its readiness check is UP; `admin.<STAGING_DOMAIN>` serves the admin app from `/opt/retailos/admin`; `files.<STAGING_DOMAIN>` to the file storage, for signed links                                                                                                |
| `bootstrap.sh` | Run once as root on a fresh Ubuntu 24.04 VM: Docker, firewall, automatic security updates, the deploy user `retailos`, and `/opt/retailos/.env` with new passwords for the owner and the application and a file storage key                                                                                          |
| `deploy.sh`    | Copies the stack to the VM, starts a backend image by digest (`--image`) and/or a new admin build (`--admin`), waits until it is healthy (or goes back to the previous image), checks HTTPS. CI runs it after every merge (DEPL-02)                                                                                  |
| `.env.example` | What `/opt/retailos/.env` holds. The real one stays on the VM                                                                                                                                                                                                                                                        |

```sh
# once: point api.<domain>, admin.<domain> and files.<domain> at the VM in DNS, then
scp infra/staging/bootstrap.sh root@<vm>: && ssh root@<vm> bash bootstrap.sh <domain>
# every deploy: the digest is in the CI job summary of the image push on main
infra/staging/deploy.sh retailos@<vm> --image ghcr.io/devcity-contact/retailos-backend@sha256:<digest> --admin apps/admin/dist
```

CI runs the same stack on every backend change (`infra/ci/staging-test.sh`), with `STAGING_DOMAIN=localhost`,
and `deploy.sh` itself against a stand-in VM when these files change (`infra/ci/deploy-test.sh`).

### Deploy on merge (DEPL-02)

The **Deploy to staging** job in `.github/workflows/ci.yml` runs after every push to `main` whose CI passed,
and deploys what that push built: the new backend image (by digest) and the new admin build. It stays off
until the VM exists. To turn it on, once:

```sh
# 1. a key only for CI deploys; its public half goes to the VM's deploy user
ssh-keygen -t ed25519 -N "" -C retailos-staging-ci -f staging_ci
ssh retailos@<vm> 'cat >> ~/.ssh/authorized_keys' < staging_ci.pub
# 2. the VM's host key, so CI talks only to that machine
ssh-keyscan -t ed25519 <vm> > staging_known_hosts
# 3. the secrets in the staging environment, then the variable that turns the job on
gh secret set STAGING_SSH_KEY --env staging < staging_ci
gh secret set STAGING_SSH_KNOWN_HOSTS --env staging < staging_known_hosts
gh variable set STAGING_SSH_TARGET --body retailos@<vm>
rm staging_ci staging_ci.pub staging_known_hosts
```

To turn it off again: `gh variable delete STAGING_SSH_TARGET`.
