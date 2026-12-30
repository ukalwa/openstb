from __future__ import annotations

from typing import Any

from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field

from app.config import settings
from app.stalker import mock_router, mock_state
from app.stalker.mock_server import (
    get_catalog_counts,
    get_config_snapshot,
    reset_token_request_counts,
)


class MockConfigUpdate(BaseModel):
    enforce_sn: bool | None = None
    expected_sn: str | None = None
    scale_mode: bool | None = None
    disable_all_channels: bool | None = None
    fail_channels_midway: bool | None = None
    epg_timeout_or_huge: bool | None = None
    token_expire_after: int | None = Field(default=None, ge=0)
    create_link_error: str | None = None
    vod_is_series_mode: bool | None = None
    redirect_handshake: bool | None = None


app = FastAPI(
    title="Stalker OTT Mock Server",
    version="0.1.0",
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=False,
    allow_methods=["*"],
    allow_headers=["*"],
)

app.include_router(mock_router)


@app.get("/")
async def root_info() -> dict[str, Any]:
    return {
        "name": "Stalker OTT Mock Server",
        "status": "ok",
        "endpoints": {
            "portal_base": "/mock/stalker_portal",
            "portal_client": "/mock/stalker_portal/c/",
            "portal_api": "/mock/stalker_portal/server/load.php",
            "portal_redirect_api": "/mock/redirect/stalker_portal/server/load.php",
            "artwork": "/mock/artwork/{kind}/{item_id}.svg",
            "config": "/mock/config",
            "health": "/health",
        },
        "enforce_sn": bool(mock_state.get("enforce_sn", False)),
        "expected_sn": str(mock_state.get("expected_sn", "")),
        "scale_mode": bool(mock_state.get("scale_mode", False)),
    }


@app.get("/health")
async def health() -> dict[str, Any]:
    channels_count, movies_count, series_count = get_catalog_counts()
    return {
        "status": "ok",
        "channels": channels_count,
        "movies": movies_count,
        "series": series_count,
        "enforce_sn": bool(mock_state.get("enforce_sn", False)),
        "expected_sn": str(mock_state.get("expected_sn", "")),
    }


@app.get("/mock/config")
async def get_mock_config() -> dict[str, Any]:
    return get_config_snapshot()


@app.post("/mock/config")
async def update_mock_config(payload: MockConfigUpdate) -> dict[str, Any]:
    if payload.enforce_sn is not None:
        mock_state["enforce_sn"] = bool(payload.enforce_sn)
    if payload.expected_sn is not None:
        mock_state["expected_sn"] = payload.expected_sn.strip()
    if payload.scale_mode is not None:
        mock_state["scale_mode"] = bool(payload.scale_mode)
    if payload.disable_all_channels is not None:
        mock_state["disable_all_channels"] = bool(payload.disable_all_channels)
    if payload.fail_channels_midway is not None:
        mock_state["fail_channels_midway"] = bool(payload.fail_channels_midway)
    if payload.epg_timeout_or_huge is not None:
        mock_state["epg_timeout_or_huge"] = bool(payload.epg_timeout_or_huge)
    if payload.token_expire_after is not None:
        mock_state["token_expire_after"] = max(0, int(payload.token_expire_after))
        reset_token_request_counts()
    if payload.create_link_error is not None:
        mock_state["create_link_error"] = payload.create_link_error.strip().lower()
    if payload.vod_is_series_mode is not None:
        mock_state["vod_is_series_mode"] = bool(payload.vod_is_series_mode)
    if payload.redirect_handshake is not None:
        mock_state["redirect_handshake"] = bool(payload.redirect_handshake)
    return {
        "ok": True,
        **get_config_snapshot(),
    }


if __name__ == "__main__":
    import uvicorn

    uvicorn.run("app.main:app", host=settings.host, port=settings.port)
