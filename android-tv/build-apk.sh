#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DIST_DIR="${SCRIPT_DIR}/dist"
APK_PATH="${DIST_DIR}/stalker-ott-firetv.apk"
IMAGE_TAG="stalker-ott-firetv-builder:latest"

BUILD_VARIANT="release"
FIRETV_IP="${FIRETV_IP:-}"
while [[ $# -gt 0 ]]; do
    case "$1" in
        --debug)
            BUILD_VARIANT="debug"
            shift
            ;;
        --release)
            BUILD_VARIANT="release"
            shift
            ;;
        --install)
            if [[ $# -lt 2 || -z "${2:-}" || "${2}" == -* ]]; then
                echo "Error: --install requires a Fire Stick IP address." >&2
                exit 1
            fi
            FIRETV_IP="$2"
            shift 2
            ;;
        -h|--help)
            cat <<EOF
Usage: $(basename "$0") [--debug] [--install <FIRE_STICK_IP>]

Runs JVM unit tests (testDebugUnitTest) and builds the R8-optimized release
Fire Stick 4K APK (by default) inside a container (zero Android Studio required),
writing it to:
  ${APK_PATH}

Container runtime auto-detection:
  - Uses Docker (DOCKER_BUILDKIT=1) when available and running
  - Falls back to Apple's \`container\` CLI on macOS 26+ if available
  - Override with CONTAINER_RUNTIME=docker|container

Options:
  --debug          Build the unminified debug APK instead of the default release APK
  --install <IP>   After building, sideload via adb connect <IP>:5555 && adb install -r
EOF
            exit 0
            ;;
        *)
            echo "Unknown option: $1" >&2
            exit 1
            ;;
    esac
done

detect_runtime() {
    if [[ -n "${CONTAINER_RUNTIME:-}" ]]; then
        echo "${CONTAINER_RUNTIME}"
        return 0
    fi
    if command -v docker >/dev/null 2>&1 && docker info >/dev/null 2>&1; then
        echo "docker"
        return 0
    fi
    if command -v container >/dev/null 2>&1; then
        echo "container"
        return 0
    fi
    if command -v docker >/dev/null 2>&1; then
        echo "docker-stopped"
        return 0
    fi
    echo "none"
}

RUNTIME="$(detect_runtime)"

case "${RUNTIME}" in
    docker)
        ;;
    container)
        echo "==> Docker not available; using Apple 'container' CLI (macOS 26+)..."
        ;;
    docker-stopped)
        echo "Error: Docker is installed, but the Docker daemon is not running." >&2
        echo "Start Docker Desktop / dockerd (or use Apple's 'container' CLI on macOS 26+) and retry." >&2
        exit 1
        ;;
    none)
        echo "Error: No supported container runtime found (checked 'docker' and Apple 'container' CLI)." >&2
        echo "Install Docker Desktop, use Apple's 'container' CLI on macOS 26+, or run the GitHub Actions workflow (.github/workflows/build-apk.yml)." >&2
        exit 1
        ;;
    *)
        echo "Error: Unsupported CONTAINER_RUNTIME='${RUNTIME}' (expected 'docker' or 'container')." >&2
        exit 1
        ;;
esac

mkdir -p "${DIST_DIR}"

# Persistent local signing keystore (stored outside repo so future `adb install -r` updates
# preserve portal profiles, settings, favorites, and watch progress on Fire TV / Android TV).
SIGNING_DIR="${OPENSTB_SIGNING_DIR:-${HOME}/.config/openstb}"
KEYSTORE_PATH="${RELEASE_STORE_FILE:-${SIGNING_DIR}/release.keystore}"
SIGNING_ENV_PATH="${SIGNING_DIR}/signing.env"
DOCKER_SECRET_ARGS=()

ensure_persistent_keystore() {
    mkdir -p "${SIGNING_DIR}"
    chmod 700 "${SIGNING_DIR}"

    if [[ -f "${KEYSTORE_PATH}" && -f "${SIGNING_ENV_PATH}" ]]; then
        return 0
    fi

    if [[ -f "${KEYSTORE_PATH}" && -n "${RELEASE_STORE_PASSWORD:-}" && -n "${RELEASE_KEY_ALIAS:-}" && -n "${RELEASE_KEY_PASSWORD:-}" ]]; then
        umask 077
        cat > "${SIGNING_ENV_PATH}" <<EOF
RELEASE_STORE_PASSWORD='${RELEASE_STORE_PASSWORD}'
RELEASE_KEY_ALIAS='${RELEASE_KEY_ALIAS}'
RELEASE_KEY_PASSWORD='${RELEASE_KEY_PASSWORD}'
EOF
        chmod 600 "${SIGNING_ENV_PATH}"
        return 0
    fi

    echo "==> Creating persistent OpenSTB release keystore at ${KEYSTORE_PATH} (one-time setup)..."
    local gen_pass
    if command -v openssl >/dev/null 2>&1; then
        gen_pass="$(openssl rand -hex 24)"
    else
        gen_pass="$(LC_ALL=C tr -dc 'A-Za-z0-9' </dev/urandom | head -c 32)"
    fi
    local key_alias="openstb"

    local generated=0
    if command -v keytool >/dev/null 2>&1 && keytool -help >/dev/null 2>&1; then
        keytool -genkeypair -v \
            -keystore "${KEYSTORE_PATH}" \
            -storetype PKCS12 \
            -alias "${key_alias}" \
            -keyalg RSA \
            -keysize 2048 \
            -validity 10000 \
            -storepass "${gen_pass}" \
            -keypass "${gen_pass}" \
            -dname "CN=OpenSTB Local Release, O=OpenSTB, L=Local, C=US" >/dev/null 2>&1 && generated=1
    fi
    if [[ "${generated}" -ne 1 && "${RUNTIME}" == "docker" ]]; then
        docker run --rm --platform linux/amd64 \
            -v "${SIGNING_DIR}:/keys" \
            eclipse-temurin:17-jdk-jammy \
            keytool -genkeypair -v \
            -keystore "/keys/$(basename "${KEYSTORE_PATH}")" \
            -storetype PKCS12 \
            -alias "${key_alias}" \
            -keyalg RSA \
            -keysize 2048 \
            -validity 10000 \
            -storepass "${gen_pass}" \
            -keypass "${gen_pass}" \
            -dname "CN=OpenSTB Local Release, O=OpenSTB, L=Local, C=US" >/dev/null 2>&1 && generated=1
    fi
    if [[ "${generated}" -ne 1 || ! -f "${KEYSTORE_PATH}" ]]; then
        echo "Warning: keytool unavailable; falling back to container debug keystore." >&2
        return 1
    fi

    chmod 600 "${KEYSTORE_PATH}"
    umask 077
    cat > "${SIGNING_ENV_PATH}" <<EOF
RELEASE_STORE_PASSWORD='${gen_pass}'
RELEASE_KEY_ALIAS='${key_alias}'
RELEASE_KEY_PASSWORD='${gen_pass}'
EOF
    chmod 600 "${SIGNING_ENV_PATH}"
    echo "==> Persistent keystore saved to ${KEYSTORE_PATH} (credentials: ${SIGNING_ENV_PATH}, chmod 600)"
}

if [[ "${BUILD_VARIANT}" == "release" && "${RUNTIME}" == "docker" ]]; then
    if ensure_persistent_keystore; then
        DOCKER_SECRET_ARGS=(
            --secret "id=release_keystore,src=${KEYSTORE_PATH}"
            --secret "id=release_signing_env,src=${SIGNING_ENV_PATH}"
        )
    fi
fi

echo "==> Running Kotlin JVM unit tests & building Stalker OTT Fire TV APK (${BUILD_VARIANT}) via ${RUNTIME} (JDK 17 + Android SDK 36 + Gradle 8.13)..."
if [[ "${RUNTIME}" == "docker" ]]; then
    if DOCKER_BUILDKIT=1 docker build \
        ${DOCKER_SECRET_ARGS[@]+"${DOCKER_SECRET_ARGS[@]}"} \
        --build-arg "BUILD_VARIANT=${BUILD_VARIANT}" \
        --target export \
        --output "type=local,dest=${DIST_DIR}" \
        -f "${SCRIPT_DIR}/Dockerfile.build" \
        "${SCRIPT_DIR}"; then
        true
    else
        echo "==> BuildKit --output unavailable; falling back to container artifact copy..."
        DOCKER_BUILDKIT=1 docker build \
            ${DOCKER_SECRET_ARGS[@]+"${DOCKER_SECRET_ARGS[@]}"} \
            --build-arg "BUILD_VARIANT=${BUILD_VARIANT}" \
            --target builder \
            -t "${IMAGE_TAG}" \
            -f "${SCRIPT_DIR}/Dockerfile.build" \
            "${SCRIPT_DIR}"
        CONTAINER_ID="$(docker create "${IMAGE_TAG}")"
        trap 'docker rm -f "${CONTAINER_ID}" >/dev/null 2>&1 || true' EXIT
        docker cp "${CONTAINER_ID}:/out/stalker-ott-firetv.apk" "${APK_PATH}"
    fi
else
    container build \
        --arch amd64 \
        --build-arg "BUILD_VARIANT=${BUILD_VARIANT}" \
        --target builder \
        -t "${IMAGE_TAG}" \
        -f "${SCRIPT_DIR}/Dockerfile.build" \
        "${SCRIPT_DIR}"
    container run --rm \
        --arch amd64 \
        -v "${DIST_DIR}:/out" \
        "${IMAGE_TAG}" \
        cp "/workspace/app/build/outputs/apk/${BUILD_VARIANT}/app-${BUILD_VARIANT}.apk" /out/stalker-ott-firetv.apk
fi

if [[ ! -f "${APK_PATH}" ]]; then
    echo "Error: Expected APK not found at ${APK_PATH}" >&2
    exit 1
fi

APK_BYTES="$(wc -c < "${APK_PATH}" | tr -d '[:space:]')"
APK_SIZE="$(awk -v b="${APK_BYTES}" 'BEGIN {
    if (b >= 1048576) printf "%.2f MB", b / 1048576;
    else if (b >= 1024) printf "%.1f KB", b / 1024;
    else printf "%d B", b;
}')"
VARIANT_LABEL="${BUILD_VARIANT}"
if [[ "${BUILD_VARIANT}" == "release" ]]; then
    VARIANT_LABEL="release (R8 minified + resource-shrunk)"
fi
echo ""
echo "================================================================"
echo "  SUCCESS! Fire Stick 4K APK built [${VARIANT_LABEL}]:"
echo "  Path: ${APK_PATH}"
echo "  Size: ${APK_SIZE} (${APK_BYTES} bytes)"
echo "================================================================"
echo ""
echo "Sideload onto your Fire Stick 4K:"
echo "  1. On Fire Stick: Settings -> My Fire TV -> Developer Options -> ADB Debugging: ON"
echo "  2. Run:"
echo "       adb connect <FIRE_STICK_IP>:5555"
echo "       adb install -r \"${APK_PATH}\""
echo ""

if [[ -n "${FIRETV_IP}" ]]; then
    if ! command -v adb >/dev/null 2>&1; then
        echo "Error: --install requested, but adb is not installed." >&2
        exit 1
    fi
    echo "==> Connecting to Fire Stick at ${FIRETV_IP}:5555..."
    adb connect "${FIRETV_IP}:5555"
    echo "==> Installing APK..."
    adb install -r "${APK_PATH}"
    echo "==> Installed! Launch 'OpenSTB' from Your Apps & Channels on Fire Stick."
fi
