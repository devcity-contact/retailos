# Shared by the scan scripts (SET-11): the pinned scanner images and a helper to run them.
# Renovate keeps each image line up to date (see the customManagers entry in renovate.json):
# keep every "# renovate:" comment directly above its image line.

# renovate: datasource=docker depName=ghcr.io/gitleaks/gitleaks
GITLEAKS_IMAGE="ghcr.io/gitleaks/gitleaks:v8.30.1@sha256:c00b6bd0aeb3071cbcb79009cb16a60dd9e0a7c60e2be9ab65d25e6bc8abbb7f"
# renovate: datasource=docker depName=ghcr.io/google/osv-scanner
OSV_SCANNER_IMAGE="ghcr.io/google/osv-scanner:v2.7.1@sha256:a70ffffc2bfd33482953e5d6b64c6fcdb30239717a07b0f0d3ab2859ce3e4cde"
# renovate: datasource=docker depName=semgrep/semgrep
SEMGREP_IMAGE="semgrep/semgrep:1.185.0@sha256:67518c174185a2043fdbed16c70631b79209499b3671178e7194379b48295a0d"

REPO_ROOT="$(git rev-parse --show-toplevel)"

# run_in_repo <image> <args...>: runs a scanner with the repository mounted read-only at /src.
run_in_repo() {
  local image="$1" mount="$REPO_ROOT"
  shift
  # Git Bash on Windows: Docker needs a Windows path, and MSYS must not rewrite /src.
  if command -v cygpath >/dev/null 2>&1; then mount="$(cygpath -w "$REPO_ROOT")"; fi
  # /src is where the Semgrep image expects the code.
  # The checkout belongs to another user than the container's, so tell git it is safe to read.
  MSYS_NO_PATHCONV=1 docker run --rm \
    -e GIT_CONFIG_COUNT=1 -e GIT_CONFIG_KEY_0=safe.directory -e GIT_CONFIG_VALUE_0='*' \
    -v "$mount:/src:ro" -w /src "$image" "$@"
}

# python: python3 on Linux and macOS, python on Windows.
python_cmd() { command -v python3 || command -v python; }
