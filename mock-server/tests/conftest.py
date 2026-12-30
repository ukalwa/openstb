from __future__ import annotations

from collections.abc import AsyncIterator, Iterator

import httpx
import pytest
import pytest_asyncio

from app.config import settings
from app.main import app
from app.stalker import mock_server

DEFAULT_MAC = "00:1A:79:00:00:01"
DEFAULT_SN = "MOCK000000001"


@pytest.fixture(autouse=True)
def isolated_runtime_defaults(monkeypatch: pytest.MonkeyPatch) -> Iterator[None]:
    """Keep settings, mock_state, and issued tokens isolated across every test."""
    monkeypatch.setattr(settings, "mock_enforce_sn", False)
    monkeypatch.setattr(settings, "mock_expected_sn", DEFAULT_SN)
    monkeypatch.setattr(settings, "mock_portal_mac", DEFAULT_MAC)
    monkeypatch.setattr(settings, "mock_scale_mode", False)
    monkeypatch.setattr(settings, "mock_disable_all_channels", False)
    monkeypatch.setattr(settings, "mock_fail_channels_midway", False)
    monkeypatch.setattr(settings, "mock_epg_timeout_or_huge", False)
    monkeypatch.setattr(settings, "mock_token_expire_after", 0)
    monkeypatch.setattr(settings, "mock_create_link_error", "")
    monkeypatch.setattr(settings, "mock_vod_is_series_mode", False)
    monkeypatch.setattr(settings, "mock_redirect_handshake", False)

    mock_server.reset_mock_state()

    try:
        yield
    finally:
        mock_server.reset_mock_state()


@pytest_asyncio.fixture
async def mock_http_client() -> AsyncIterator[httpx.AsyncClient]:
    """ASGI HTTP client wired directly to the FastAPI mock server."""
    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport,
        base_url="http://127.0.0.1:8000",
    ) as async_client:
        yield async_client
