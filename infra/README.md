# infra

docker compose for the local stack, Caddy, CI scripts (`infra/ci/`) and deploy scripts.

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
- The database roles (owner, app, reporting) arrive with DB-02.
