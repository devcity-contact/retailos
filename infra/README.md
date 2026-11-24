# infra

docker compose for the local stack (PostgreSQL 18, S3-compatible storage, Mailpit), Caddy,
CI scripts (`infra/ci/`) and deploy scripts. Local secrets go in `infra/.env` (never committed);
`infra/.env.example` lists the names.
