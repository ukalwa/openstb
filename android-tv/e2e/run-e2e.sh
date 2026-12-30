#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"

if [[ "${1:-}" == "-h" || "${1:-}" == "--help" ]]; then
    cat <<EOF
Usage: $(basename "$0") [--device <HOST:PORT|SERIAL>] [--bridge] [pytest args...]

Runs the Playwright-style OpenSTB Fire TV / Android TV D-pad focus & navigation E2E suite.

Examples:
  $(basename "$0") --device 192.168.0.81:5555
  $(basename "$0") --device 192.168.0.81:5555 --bridge -k live_tv
  FIRETV_DEVICE=emulator-5554 $(basename "$0")

Failure screenshots and UI hierarchy XML dumps are saved to:
  \${OPENSTB_E2E_ARTIFACTS:-/tmp/openstb_e2e_artifacts}
EOF
    exit 0
fi

PYTEST_BIN="${PYTEST_BIN:-}"
if [[ -z "${PYTEST_BIN}" ]]; then
    if [[ -x "${REPO_ROOT}/mock-server/.venv/bin/pytest" ]]; then
        PYTEST_BIN="${REPO_ROOT}/mock-server/.venv/bin/pytest"
    elif command -v pytest >/dev/null 2>&1; then
        PYTEST_BIN="$(command -v pytest)"
    else
        echo "Error: pytest not found. Install pytest or run via mock-server/.venv." >&2
        exit 1
    fi
fi

cd "${SCRIPT_DIR}"
exec "${PYTEST_BIN}" --rootdir="${SCRIPT_DIR}" -p no:asyncio -v -s "test_dpad_navigation.py" "$@"
