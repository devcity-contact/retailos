#!/usr/bin/env bash
# One-time set-up of a fresh Ubuntu 24.04 VM for staging (DEPL-01, ../Doc/deployment.html#staging).
# Run it as root on the VM, once, after DNS points api.<domain> and admin.<domain> at it:
#
#   scp infra/staging/bootstrap.sh root@<vm>:
#   ssh root@<vm> bash bootstrap.sh staging.example.lk
#
# It installs Docker Engine with the Compose plugin from Docker's apt repository, turns on automatic
# security updates and the firewall (SSH, HTTP, HTTPS only), creates the deploy user `retailos` with
# the SSH keys of the user who ran it, and writes /opt/retailos/.env with generated database
# passwords for the owner and the application. Running it again is safe: it never overwrites .env.
set -euo pipefail

domain="${1:?usage: bootstrap.sh <staging-domain>, e.g. staging.example.lk}"
[[ $EUID -eq 0 ]] || { echo "Run it as root (sudo bash bootstrap.sh ...)." >&2; exit 1; }
# shellcheck source=/dev/null
. /etc/os-release
[[ "${ID:-}" == ubuntu ]] || { echo "Written for Ubuntu 24.04; this is ${PRETTY_NAME:-unknown}." >&2; exit 1; }

export DEBIAN_FRONTEND=noninteractive
echo "== Packages and automatic security updates"
apt-get update -q
apt-get upgrade -yq
apt-get install -yq ca-certificates curl openssl ufw unattended-upgrades
dpkg-reconfigure -f noninteractive unattended-upgrades

echo "== Docker Engine and Compose, from Docker's apt repository"
install -m 0755 -d /etc/apt/keyrings
curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
chmod a+r /etc/apt/keyrings/docker.asc
echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu ${VERSION_CODENAME} stable" \
  >/etc/apt/sources.list.d/docker.list
apt-get update -q
apt-get install -yq docker-ce docker-ce-cli containerd.io docker-compose-plugin
systemctl enable --now docker

echo "== Firewall: SSH, HTTP and HTTPS only"
# Only Caddy publishes ports (80, 443); the backend and the database have none.
ufw allow OpenSSH
ufw allow 80/tcp
ufw allow 443/tcp
ufw allow 443/udp
ufw --force enable

echo "== Deploy user retailos, home /opt/retailos"
# Being in the docker group is as good as root on this VM: give its SSH login only to people who
# may deploy to staging.
id retailos >/dev/null 2>&1 ||
  useradd --system --create-home --home-dir /opt/retailos --shell /bin/bash retailos
usermod -aG docker retailos
install -d -o retailos -g retailos -m 750 /opt/retailos /opt/retailos/admin
keys="/root/.ssh/authorized_keys"
if [[ -n "${SUDO_USER:-}" ]]; then keys="$(getent passwd "$SUDO_USER" | cut -d: -f6)/.ssh/authorized_keys"; fi
if [[ ! -f /opt/retailos/.ssh/authorized_keys && -f "$keys" ]]; then
  install -d -o retailos -g retailos -m 700 /opt/retailos/.ssh
  install -o retailos -g retailos -m 600 "$keys" /opt/retailos/.ssh/authorized_keys
fi

echo "== Settings in /opt/retailos/.env"
if [[ -f /opt/retailos/.env ]]; then
  echo "/opt/retailos/.env exists; left as it is (it holds the database's passwords)."
  # A VM set up before file storage (CATL-07) gets its storage key added, once.
  if ! grep -q '^S3_SECRET_KEY=' /opt/retailos/.env; then
    echo "S3_SECRET_KEY=$(openssl rand -hex 32)" >>/opt/retailos/.env
    echo "Added a new file storage key (S3_SECRET_KEY, not shown)."
  fi
else
  # Half the VM's memory for the backend, at least 1 GB, at most 2 GB.
  memory_mb=$(awk '/MemTotal/ { print int($2 / 1024) }' /proc/meminfo)
  backend_memory=1g
  if ((memory_mb >= 3500)); then backend_memory=2g; fi
  (
    umask 077
    cat >/opt/retailos/.env <<EOF
# Staging settings (DEPL-01), written by bootstrap.sh. Keep this file on the VM only.
STAGING_DOMAIN=${domain}
DB_MIGRATION_PASSWORD=$(openssl rand -base64 32 | tr -d '/+=')
DB_PASSWORD=$(openssl rand -base64 32 | tr -d '/+=')
JWT_SIGNING_KEY=$(openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 | openssl pkcs8 -topk8 -nocrypt -outform DER | openssl base64 -A)
MFA_ENCRYPTION_KEY=$(openssl rand -base64 32)
S3_SECRET_KEY=$(openssl rand -hex 32)
BACKEND_MEMORY=${backend_memory}
EOF
  )
  chown retailos:retailos /opt/retailos/.env
  chmod 600 /opt/retailos/.env
  echo "Written, with new random database passwords, a new token signing key and a new file storage key (not shown)."
fi

cat <<EOF

Done. Next, from your computer, in the repository:
  infra/staging/deploy.sh retailos@<this VM> ghcr.io/devcity-contact/retailos-backend@sha256:<digest>
Then open https://api.${domain}/v3/api-docs/api
EOF
