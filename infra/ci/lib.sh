# Shared by the CI scripts (SET-11, SET-12): the pinned tool images and helpers to run them.
# Renovate keeps each image line up to date (see the customManagers entry in renovate.json):
# keep every "# renovate:" comment directly above its image line.

# renovate: datasource=docker depName=ghcr.io/gitleaks/gitleaks
GITLEAKS_IMAGE="ghcr.io/gitleaks/gitleaks:v8.30.1@sha256:c00b6bd0aeb3071cbcb79009cb16a60dd9e0a7c60e2be9ab65d25e6bc8abbb7f"
# renovate: datasource=docker depName=ghcr.io/google/osv-scanner
OSV_SCANNER_IMAGE="ghcr.io/google/osv-scanner:v2.7.1@sha256:a70ffffc2bfd33482953e5d6b64c6fcdb30239717a07b0f0d3ab2859ce3e4cde"
# renovate: datasource=docker depName=semgrep/semgrep
SEMGREP_IMAGE="semgrep/semgrep:1.185.0@sha256:67518c174185a2043fdbed16c70631b79209499b3671178e7194379b48295a0d"
# renovate: datasource=docker depName=ghcr.io/aquasecurity/trivy
TRIVY_IMAGE="ghcr.io/aquasecurity/trivy:0.76.2@sha256:8f6bb947dbc528902e11f2f5be52f7b519f6a39d5d148f41166f2040499768fb"
# The database for the image smoke test; same major version as docker compose and Testcontainers.
# renovate: datasource=docker depName=postgres
POSTGRES_IMAGE="postgres:18-alpine@sha256:0115267ab5a509022df9319c77be365cef335adb71556c75f60f5360ee247e71"
# File storage for the image smoke test (CATL-07): the SeaweedFS of docker compose and staging.
# renovate: datasource=docker depName=chrislusf/seaweedfs
SEAWEEDFS_IMAGE="chrislusf/seaweedfs:4.55@sha256:7ca46aeae2f223b37e5d91593c17ab37738eec6df6ab69b48a0487f7643342b9"

# The stand-in staging VM for deploy-test.sh (DEPL-02): Docker-in-Docker, and a registry inside it.
# renovate: datasource=docker depName=docker
DIND_IMAGE="docker:29.10.2-dind@sha256:4dda1d83098d4c558ba4699e172b396c85b8c1f93e2f7bd8ad58ab266d902b34"
# renovate: datasource=docker depName=registry
REGISTRY_IMAGE="registry:3.1.4@sha256:66d78699d82f4e3d727920a71d4eea2fca96629a9179a92e3e5374c93283fdf5"

# The backend image built by image-build.sh and checked by the other image-*.sh scripts.
BACKEND_IMAGE="${BACKEND_IMAGE:-retailos-backend:local}"

REPO_ROOT="$(git rev-parse --show-toplevel)"

# Git Bash on Windows: MSYS must not rewrite container paths like /src in Docker's arguments, so
# Docker gets host paths through host_path. Other programs (python) keep the usual path conversion.
docker() { MSYS_NO_PATHCONV=1 command docker "$@"; }
host_path() { if command -v cygpath >/dev/null 2>&1; then cygpath -w "$1"; else echo "$1"; fi; }

# Extra `docker run` options for the next run_in_repo call, e.g. EXTRA_DOCKER_ARGS=(-v cache:/cache).
EXTRA_DOCKER_ARGS=()

# run_in_repo <image> <args...>: runs a tool with the repository mounted read-only at /src.
run_in_repo() {
  local image="$1"
  shift
  # /src is where the Semgrep image expects the code.
  # The checkout belongs to another user than the container's, so tell git it is safe to read.
  docker run --rm \
    -e GIT_CONFIG_COUNT=1 -e GIT_CONFIG_KEY_0=safe.directory -e GIT_CONFIG_VALUE_0='*' \
    -v "$(host_path "$REPO_ROOT"):/src:ro" -w /src "${EXTRA_DOCKER_ARGS[@]}" "$image" "$@"
}

# python: python3 on Linux and macOS, python on Windows.
python_cmd() { command -v python3 || command -v python; }
