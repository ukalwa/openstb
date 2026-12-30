# Standard OCI multi-stage Dockerfile for Standalone Mock Stalker Server.
# Compatible with Docker, OrbStack, Colima, Podman, and Apple's `container` CLI.

# --- Stage 1: Install production dependencies cleanly via uv ---
FROM python:3.13-slim AS builder

COPY --from=ghcr.io/astral-sh/uv:latest /uv /usr/local/bin/uv

ENV UV_COMPILE_BYTECODE=1 \
    UV_LINK_MODE=copy \
    UV_PYTHON_DOWNLOADS=never \
    UV_PROJECT_ENVIRONMENT=/opt/venv

WORKDIR /app

COPY pyproject.toml uv.lock ./
RUN uv sync --frozen --no-dev --no-install-project


# --- Stage 2: Minimal Python 3.13-slim runtime ---
FROM python:3.13-slim AS runtime

LABEL org.opencontainers.image.title="stalker-ott-mock-server" \
      org.opencontainers.image.description="Standalone Mock Stalker/Ministra portal server for LAN development and Fire Stick 4K testing"

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PATH="/opt/venv/bin:${PATH}" \
    HOST="0.0.0.0" \
    PORT="8000"

WORKDIR /app

COPY --from=builder /opt/venv /opt/venv
COPY app ./app

EXPOSE 8000

HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
    CMD ["python", "-c", "import sys, urllib.request; r = urllib.request.urlopen('http://127.0.0.1:8000/health', timeout=3); sys.exit(0 if r.status == 200 else 1)"]

CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
