from __future__ import annotations

import json
import secrets
import textwrap
import time
from collections.abc import Iterator
from typing import Any
from urllib.parse import unquote
from xml.sax.saxutils import escape

from fastapi import APIRouter, Query, Request
from fastapi.responses import (
    HTMLResponse,
    JSONResponse,
    PlainTextResponse,
    RedirectResponse,
    Response,
    StreamingResponse,
)

from app.config import settings
from app.stalker.client import clean_stream_cmd
from app.stalker.mock_catalog import (
    CHANNEL_BY_ID,
    EPISODES_BY_SEASON_ID,
    LIVE_CHANNELS,
    LIVE_GENRES,
    PUBLIC_HLS_STREAMS,
    SEASONS_BY_SERIES_ID,
    SERIES_CATEGORIES,
    SERIES_ITEMS,
    VOD_CATEGORIES,
    VOD_MOVIES,
    generate_epg_map,
    get_short_epg_for_channel,
    lookup_artwork_meta,
)
from app.stalker.scale_catalog import (
    SCALE_CHANNEL_COUNT,
    SCALE_MOVIE_COUNT,
    SCALE_SERIES_COUNT,
    generate_scale_epg_map,
    get_scale_channels_page,
    get_scale_live_genres,
    get_scale_movies_page,
    get_scale_season_episodes,
    get_scale_series_categories,
    get_scale_series_page,
    get_scale_series_seasons,
    get_scale_short_epg,
    get_scale_vod_categories,
    iter_huge_epg_json,
    iter_scale_all_channels_json,
    lookup_scale_artwork_meta,
)

router = APIRouter(prefix="/mock", tags=["mock-stalker"])

# Mutable runtime state so /mock/config endpoints or tests can toggle SN1001, scale mode, and chaos live.
mock_state: dict[str, Any] = {
    "enforce_sn": settings.mock_enforce_sn,
    "expected_sn": settings.mock_expected_sn,
    "scale_mode": settings.mock_scale_mode,
    "disable_all_channels": settings.mock_disable_all_channels,
    "fail_channels_midway": settings.mock_fail_channels_midway,
    "epg_timeout_or_huge": settings.mock_epg_timeout_or_huge,
    "token_expire_after": max(0, int(settings.mock_token_expire_after)),
    "create_link_error": settings.mock_create_link_error.strip().lower(),
    "vod_is_series_mode": settings.mock_vod_is_series_mode,
    "redirect_handshake": settings.mock_redirect_handshake,
}

# Token registry mimicking real Stalker session tokens issued via handshake.
_valid_tokens: dict[str, dict[str, Any]] = {}
_MAX_TOKENS = 512


def get_config_snapshot() -> dict[str, Any]:
    return {
        "enforce_sn": bool(mock_state.get("enforce_sn", False)),
        "expected_sn": str(mock_state.get("expected_sn", "")),
        "default_mac": settings.mock_portal_mac,
        "scale_mode": bool(mock_state.get("scale_mode", False)),
        "disable_all_channels": bool(mock_state.get("disable_all_channels", False)),
        "fail_channels_midway": bool(mock_state.get("fail_channels_midway", False)),
        "epg_timeout_or_huge": bool(mock_state.get("epg_timeout_or_huge", False)),
        "token_expire_after": max(0, int(mock_state.get("token_expire_after", 0) or 0)),
        "create_link_error": str(mock_state.get("create_link_error", "") or "").strip().lower(),
        "vod_is_series_mode": bool(mock_state.get("vod_is_series_mode", False)),
        "redirect_handshake": bool(mock_state.get("redirect_handshake", False)),
    }


def reset_token_request_counts() -> None:
    for session in _valid_tokens.values():
        session["request_count"] = 0


def reset_mock_state() -> None:
    mock_state["enforce_sn"] = bool(settings.mock_enforce_sn)
    mock_state["expected_sn"] = str(settings.mock_expected_sn)
    mock_state["scale_mode"] = bool(settings.mock_scale_mode)
    mock_state["disable_all_channels"] = bool(settings.mock_disable_all_channels)
    mock_state["fail_channels_midway"] = bool(settings.mock_fail_channels_midway)
    mock_state["epg_timeout_or_huge"] = bool(settings.mock_epg_timeout_or_huge)
    mock_state["token_expire_after"] = max(0, int(settings.mock_token_expire_after))
    mock_state["create_link_error"] = str(settings.mock_create_link_error or "").strip().lower()
    mock_state["vod_is_series_mode"] = bool(settings.mock_vod_is_series_mode)
    mock_state["redirect_handshake"] = bool(settings.mock_redirect_handshake)
    _valid_tokens.clear()


def get_catalog_counts() -> tuple[int, int, int]:
    if bool(mock_state.get("scale_mode", False)):
        return SCALE_CHANNEL_COUNT, SCALE_MOVIE_COUNT, SCALE_SERIES_COUNT
    return len(LIVE_CHANNELS), len(VOD_MOVIES), len(SERIES_ITEMS)


def _extract_mac_from_request(request: Request) -> str:
    cookie_header = request.headers.get("cookie", "")
    for part in cookie_header.split(";"):
        if "=" not in part:
            continue
        k, v = part.split("=", 1)
        if k.strip().lower() == "mac":
            return unquote(v.strip())
    return settings.mock_portal_mac


def _extract_bearer_token(request: Request, query_token: str = "") -> str:
    auth = request.headers.get("authorization", "")
    if auth.lower().startswith("bearer "):
        return auth[7:].strip()
    return (query_token or "").strip()


def _validate_token(request: Request, query_token: str = "") -> dict[str, Any] | None:
    token = _extract_bearer_token(request, query_token)
    if not token:
        return None
    session = _valid_tokens.get(token)
    if session is None:
        return None
    expire_after = max(0, int(mock_state.get("token_expire_after", 0) or 0))
    if expire_after > 0:
        req_count = int(session.get("request_count", 0))
        if req_count >= expire_after:
            _valid_tokens.pop(token, None)
            return None
        session["request_count"] = req_count + 1
    return session


def _stalker_json(js_payload: Any, text: str = "") -> JSONResponse:
    return JSONResponse({"js": js_payload, "text": text})


def _paginate(items: list[dict[str, Any]], page: int, per_page: int = 14) -> dict[str, Any]:
    safe_page = max(1, page)
    total = len(items)
    start = (safe_page - 1) * per_page
    end = start + per_page
    return {
        "total_items": total,
        "max_page_items": per_page,
        "selected_item": 0,
        "cur_page": safe_page,
        "data": items[start:end],
    }


def _resolve_mock_stream_url(cmd: str, episode_num: str = "") -> str:
    cleaned = clean_stream_cmd(cmd)
    if cleaned.startswith(("http://", "https://")):
        return cleaned
    # Support channel IDs or synthetic paths gracefully.
    for ch_id, ch in CHANNEL_BY_ID.items():
        if ch_id in cleaned:
            return clean_stream_cmd(ch["cmd"])
    ep_idx = int(episode_num) if episode_num.isdigit() else 0
    return PUBLIC_HLS_STREAMS[ep_idx % len(PUBLIC_HLS_STREAMS)]


def _build_create_link_response(
    stalker_type: str,
    cmd: str,
    *,
    episode_num: str = "",
) -> JSONResponse:
    err_mode = str(mock_state.get("create_link_error", "") or "").strip().lower()
    if err_mode == "limit":
        return _stalker_json(
            {
                "id": "1",
                "cmd": "",
                "streamer_id": 0,
                "link_id": 0,
                "load": 0,
                "error": "limit",
            },
            text="Playback limit reached",
        )
    if err_mode == "nothing_to_play":
        return _stalker_json(
            {
                "id": "1",
                "cmd": "",
                "streamer_id": 0,
                "link_id": 0,
                "load": 0,
                "error": "nothing_to_play",
            },
            text="Nothing to play",
        )
    if err_mode == "localhost":
        localhost_paths = {
            "itv": "http://localhost/stalker_portal/live/stream.m3u8",
            "vod": "http://localhost/stalker_portal/movies/stream.mp4",
            "series": "http://localhost/stalker_portal/series/episode.mp4",
        }
        localhost_url = localhost_paths.get(
            stalker_type, "http://localhost/stalker_portal/stream.m3u8"
        )
        return _stalker_json(
            {
                "id": "1",
                "cmd": f"ffmpeg {localhost_url}",
                "streamer_id": 1,
                "link_id": 1,
                "load": 0,
                "error": "",
            }
        )
    if err_mode:
        return _stalker_json(
            {
                "id": "1",
                "cmd": "",
                "streamer_id": 0,
                "link_id": 0,
                "load": 0,
                "error": err_mode,
            },
            text=err_mode,
        )

    stream_url = _resolve_mock_stream_url(cmd, episode_num=episode_num)
    if stalker_type == "itv":
        return _stalker_json(
            {
                "id": "1",
                "cmd": f"ffmpeg {stream_url}",
                "streamer_id": 1,
                "link_id": 1,
                "load": 0,
                "error": "",
            }
        )
    return _stalker_json({"id": "1", "cmd": f"ffmpeg {stream_url}", "error": ""})


def _iter_default_all_channels_truncated() -> Iterator[bytes]:
    header = (
        f'{{"js":{{"total_items":{len(LIVE_CHANNELS)},'
        f'"max_page_items":{len(LIVE_CHANNELS)},"data":['
    )
    yield header.encode("utf-8")
    cutoff = max(1, len(LIVE_CHANNELS) // 2)
    parts: list[str] = []
    for idx in range(cutoff):
        prefix = "" if idx == 0 else ","
        parts.append(prefix + json.dumps(LIVE_CHANNELS[idx], separators=(",", ":")))
    yield "".join(parts).encode("utf-8")
    partial_obj = json.dumps(LIVE_CHANNELS[cutoff], separators=(",", ":"))
    cut_pos = max(8, len(partial_obj) // 2)
    yield ("," + partial_obj[:cut_pos]).encode("utf-8")


@router.get("/stalker_portal/c/", response_class=HTMLResponse)
@router.get("/stalker_portal/c/index.html", response_class=HTMLResponse)
async def mock_portal_client_shell() -> HTMLResponse:
    html = """<!DOCTYPE html>
<html lang="en">
<head><meta charset="utf-8"><title>Stalker Portal (Mock MAG STB)</title></head>
<body style="background:#0b0b0f;color:#e5e7eb;font-family:sans-serif;padding:2rem;">
  <h1>Mock Stalker / Ministra Portal</h1>
  <p>API Endpoint: <code>/mock/stalker_portal/server/load.php</code></p>
  <p>Use a MAG STB client or StalkerClient to authenticate via handshake and get_profile.</p>
</body>
</html>"""
    return HTMLResponse(html)


@router.get("/redirect/stalker_portal/c/", response_class=HTMLResponse)
@router.get("/redirect/stalker_portal/c/index.html", response_class=HTMLResponse)
async def mock_redirect_portal_client_shell() -> Response:
    if bool(mock_state.get("redirect_handshake", False)):
        return RedirectResponse(url="/mock/stalker_portal/c/", status_code=302)
    return await mock_portal_client_shell()


@router.api_route("/redirect/stalker_portal/server/load.php", methods=["GET", "POST"])
async def mock_redirect_stalker_load(
    request: Request,
    type: str = Query(default=""),
    action: str = Query(default=""),
    token: str = Query(default=""),
    sn: str = Query(default=""),
    stb_type: str = Query(default="MAG250"),
    category: str = Query(default="*"),
    genre: str = Query(default=""),
    search: str = Query(default=""),
    sortby: str = Query(default="added"),
    p: int = Query(default=1),
    movie_id: str = Query(default=""),
    season_id: str = Query(default=""),
    episode_id: str = Query(default=""),
    cmd: str = Query(default=""),
    series: str = Query(default=""),
    ch_id: str = Query(default=""),
    period: int = Query(default=6),
    size: int = Query(default=10),
) -> Response:
    if bool(mock_state.get("redirect_handshake", False)):
        query = request.url.query
        target = "/mock/stalker_portal/server/load.php"
        if query:
            target = f"{target}?{query}"
        return RedirectResponse(url=target, status_code=302)
    return await mock_stalker_load(
        request=request,
        type=type,
        action=action,
        token=token,
        sn=sn,
        stb_type=stb_type,
        category=category,
        genre=genre,
        search=search,
        sortby=sortby,
        p=p,
        movie_id=movie_id,
        season_id=season_id,
        episode_id=episode_id,
        cmd=cmd,
        series=series,
        ch_id=ch_id,
        period=period,
        size=size,
    )


@router.api_route("/stalker_portal/server/load.php", methods=["GET", "POST"])
async def mock_stalker_load(
    request: Request,
    type: str = Query(default=""),
    action: str = Query(default=""),
    token: str = Query(default=""),
    sn: str = Query(default=""),
    stb_type: str = Query(default="MAG250"),
    category: str = Query(default="*"),
    genre: str = Query(default=""),
    search: str = Query(default=""),
    sortby: str = Query(default="added"),
    p: int = Query(default=1),
    movie_id: str = Query(default=""),
    season_id: str = Query(default=""),
    episode_id: str = Query(default=""),
    cmd: str = Query(default=""),
    series: str = Query(default=""),
    ch_id: str = Query(default=""),
    period: int = Query(default=6),
    size: int = Query(default=10),
) -> Response:
    req_type = type.strip().lower()
    req_action = action.strip().lower()
    mac = _extract_mac_from_request(request)
    is_scale = bool(mock_state.get("scale_mode", False))
    vod_is_series = bool(mock_state.get("vod_is_series_mode", False))

    # --- STB Handshake (public, issues Bearer token) ---
    if req_type == "stb" and req_action == "handshake":
        new_token = secrets.token_hex(16).upper()
        rand_val = secrets.token_hex(20)
        if len(_valid_tokens) >= _MAX_TOKENS:
            oldest_key = next(iter(_valid_tokens))
            _valid_tokens.pop(oldest_key, None)
        _valid_tokens[new_token] = {
            "random": rand_val,
            "mac": mac,
            "created_at": int(time.time()),
            "request_count": 0,
        }
        return _stalker_json({"token": new_token, "random": rand_val})

    # All other endpoints require a valid Bearer token from handshake.
    session = _validate_token(request, token)
    if session is None:
        return PlainTextResponse("Authorization failed.", status_code=200)

    # --- Watchdog Keepalive ---
    if req_type == "watchdog":
        if req_action == "get_events":
            return _stalker_json({"data": {"msgs": 0}})
        return _stalker_json({})

    # --- STB Profile & Auth ---
    if req_type == "stb":
        if req_action == "get_profile":
            enforce = bool(mock_state.get("enforce_sn", False))
            expected_sn = str(mock_state.get("expected_sn", "") or "").strip()
            incoming_sn = (sn or "").strip()
            if enforce and incoming_sn != expected_sn:
                return _stalker_json(
                    {
                        "status": 1,
                        "msg": "Device conflict - Serial Number mismatch",
                        "block_msg": "Please contact your provider<br>to register this device.(SN1001)",
                    }
                )
            return _stalker_json(
                {
                    "id": "10482",
                    "name": "Home 4K Subscriber",
                    "fname": "Home 4K Subscriber",
                    "sname": "",
                    "mac": mac,
                    "stb_sn": incoming_sn or expected_sn,
                    "stb_type": stb_type,
                    "status": 0,
                    "tariff_plan_id": "1",
                    "tariff_plan_name": "4K Ultra OTT Pack",
                    "expire_billing_date": "2027-12-31 23:59:59",
                    "playback_limit": 2,
                    "default_timezone": "GMT",
                    "default_locale": "en_GB.utf8",
                    "ver": "5.6.10",
                    "block_msg": "",
                }
            )
        if req_action == "do_auth":
            return _stalker_json(True)
        return _stalker_json({})

    # --- Account Info ---
    if req_type == "account_info":
        if req_action == "get_main_info":
            return _stalker_json(
                {
                    "mac": mac,
                    "phone": "2027-12-31",
                    "tariff_plan": "4K Ultra OTT Pack",
                    "account_balance": "0.00",
                    "end_date": "2027-12-31 23:59:59",
                    "fname": "Home 4K Subscriber",
                }
            )
        return _stalker_json({})

    # --- Live TV (ITV) ---
    if req_type == "itv":
        if req_action == "get_genres":
            if is_scale:
                return _stalker_json(get_scale_live_genres())
            return _stalker_json(LIVE_GENRES)
        if req_action == "get_all_channels":
            if bool(mock_state.get("disable_all_channels", False)):
                return _stalker_json(False, text="Action disabled by portal")
            fail_midway = bool(mock_state.get("fail_channels_midway", False))
            if is_scale:
                return StreamingResponse(
                    iter_scale_all_channels_json(truncate_midway=fail_midway),
                    media_type="application/json",
                )
            if fail_midway:
                return StreamingResponse(
                    _iter_default_all_channels_truncated(),
                    media_type="application/json",
                )
            return _stalker_json(
                {
                    "total_items": len(LIVE_CHANNELS),
                    "max_page_items": len(LIVE_CHANNELS),
                    "data": LIVE_CHANNELS,
                }
            )
        if req_action == "get_ordered_list":
            effective_genre = (genre or "").strip() or (category or "*").strip()
            if is_scale:
                return _stalker_json(
                    get_scale_channels_page(
                        genre=effective_genre,
                        page=p,
                        per_page=14,
                        sortby=sortby,
                        search=search,
                    )
                )
            items = list(LIVE_CHANNELS)
            if effective_genre not in ("", "*", "all"):
                items = [c for c in items if str(c["tv_genre_id"]) == str(effective_genre)]
            q = (search or "").strip().lower()
            if q:
                items = [
                    c
                    for c in items
                    if q in str(c.get("name", "")).lower() or q == str(c.get("number", ""))
                ]
            if sortby == "name":
                items.sort(key=lambda x: str(x.get("name", "")).lower())
            else:
                items.sort(key=lambda x: int(str(x.get("number", "0")) or 0))
            return _stalker_json(_paginate(items, page=p, per_page=14))
        if req_action == "get_epg_info":
            if bool(mock_state.get("epg_timeout_or_huge", False)):
                return StreamingResponse(
                    iter_huge_epg_json(),
                    media_type="application/json",
                )
            if is_scale:
                return _stalker_json({"data": generate_scale_epg_map(period=period)})
            return _stalker_json({"data": generate_epg_map(period=period)})
        if req_action == "get_short_epg":
            epg_entries = get_short_epg_for_channel(ch_id, size=size)
            if not epg_entries:
                epg_entries = get_scale_short_epg(ch_id, size=size)
            return _stalker_json(epg_entries)
        if req_action == "create_link":
            return _build_create_link_response("itv", cmd)
        return _stalker_json({})

    # --- VOD Movies ---
    if req_type == "vod":
        if req_action == "get_categories":
            if is_scale:
                return _stalker_json(get_scale_vod_categories())
            return _stalker_json(VOD_CATEGORIES)
        if req_action == "get_ordered_list":
            has_movie = bool(movie_id and movie_id != "0")
            has_season = bool(season_id and season_id != "0")
            if vod_is_series and has_movie:
                if is_scale:
                    if has_season:
                        return _stalker_json(
                            get_scale_season_episodes(
                                movie_id,
                                season_id,
                                page=p,
                                per_page=20,
                                vod_is_series_mode=True,
                            )
                        )
                    return _stalker_json(
                        get_scale_series_seasons(
                            movie_id,
                            page=p,
                            per_page=20,
                            vod_is_series_mode=True,
                        )
                    )
                if has_season:
                    episodes = EPISODES_BY_SEASON_ID.get(season_id, [])
                    return _stalker_json(_paginate(episodes, page=p, per_page=20))
                seasons = SEASONS_BY_SERIES_ID.get(movie_id, [])
                return _stalker_json(_paginate(seasons, page=p, per_page=20))

            if is_scale:
                return _stalker_json(
                    get_scale_movies_page(
                        category=category,
                        page=p,
                        per_page=14,
                        sortby=sortby,
                        search=search,
                        vod_is_series_mode=vod_is_series,
                    )
                )

            if vod_is_series:
                newest_ts = max(int(m.get("added_ts") or 0) for m in VOD_MOVIES)
                vod_series_items: list[dict[str, Any]] = []
                for idx, s in enumerate(SERIES_ITEMS):
                    entry = dict(s)
                    entry["is_series"] = 1
                    entry["series"] = [1, 2, 3, 4, 5, 6]
                    entry["added_ts"] = newest_ts + 86400 * (len(SERIES_ITEMS) - idx)
                    vod_series_items.append(entry)
                items = vod_series_items + list(VOD_MOVIES)
            else:
                items = list(VOD_MOVIES)

            if category and category != "*":
                items = [m for m in items if str(m["category_id"]) == str(category)]
            q = (search or "").strip().lower()
            if q:
                items = [
                    m
                    for m in items
                    if q in str(m.get("name", "")).lower()
                    or q in str(m.get("o_name", "")).lower()
                    or q in str(m.get("description", "")).lower()
                ]
            if sortby == "rating":
                items.sort(key=lambda x: float(x.get("rating_imdb") or 0), reverse=True)
            elif sortby == "name":
                items.sort(key=lambda x: str(x.get("name", "")).lower())
            elif sortby == "year":
                items.sort(key=lambda x: int(x.get("year") or 0), reverse=True)
            else:
                items.sort(key=lambda x: int(x.get("added_ts") or 0), reverse=True)
            return _stalker_json(_paginate(items, page=p, per_page=14))
        if req_action == "create_link":
            return _build_create_link_response("vod", cmd, episode_num=series)
        return _stalker_json({})

    # --- TV Series ---
    if req_type == "series":
        if vod_is_series:
            if req_action == "get_categories":
                return _stalker_json([])
            if req_action == "get_ordered_list":
                return _stalker_json(_paginate([], page=p, per_page=14))
            if req_action == "create_link":
                return _build_create_link_response("series", cmd, episode_num=series)
            return _stalker_json({})

        if req_action == "get_categories":
            if is_scale:
                return _stalker_json(get_scale_series_categories())
            return _stalker_json(SERIES_CATEGORIES)
        if req_action == "get_ordered_list":
            has_movie = bool(movie_id and movie_id != "0")
            has_season = bool(season_id and season_id != "0")
            if is_scale:
                if has_movie and has_season:
                    return _stalker_json(
                        get_scale_season_episodes(movie_id, season_id, page=p, per_page=20)
                    )
                if has_movie:
                    return _stalker_json(
                        get_scale_series_seasons(movie_id, page=p, per_page=20)
                    )
                return _stalker_json(
                    get_scale_series_page(
                        category=category,
                        page=p,
                        per_page=14,
                        sortby=sortby,
                        search=search,
                    )
                )

            if has_movie and has_season:
                episodes = EPISODES_BY_SEASON_ID.get(season_id, [])
                return _stalker_json(_paginate(episodes, page=p, per_page=20))
            if has_movie:
                seasons = SEASONS_BY_SERIES_ID.get(movie_id, [])
                return _stalker_json(_paginate(seasons, page=p, per_page=20))

            items = list(SERIES_ITEMS)
            if category and category != "*":
                items = [s for s in items if str(s["category_id"]) == str(category)]
            q = (search or "").strip().lower()
            if q:
                items = [
                    s
                    for s in items
                    if q in str(s.get("name", "")).lower()
                    or q in str(s.get("o_name", "")).lower()
                    or q in str(s.get("description", "")).lower()
                ]
            if sortby == "rating":
                items.sort(key=lambda x: float(x.get("rating_imdb") or 0), reverse=True)
            elif sortby == "name":
                items.sort(key=lambda x: str(x.get("name", "")).lower())
            else:
                items.sort(key=lambda x: int(x.get("added_ts") or 0), reverse=True)
            return _stalker_json(_paginate(items, page=p, per_page=14))
        if req_action == "create_link":
            return _build_create_link_response("series", cmd, episode_num=series)
        return _stalker_json({})

    return _stalker_json({})


# ---------------------------------------------------------------------------
# Cinematic Offline SVG Artwork Generator (Poster / Backdrop / Still / Logo)
# ---------------------------------------------------------------------------

_FONT_STACK = "Inter, -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Helvetica, Arial, sans-serif"


def _wrap_title(title: str, max_chars: int, max_lines: int) -> list[str]:
    lines = textwrap.wrap(title, width=max_chars, break_long_words=False)
    if len(lines) <= max_lines:
        return lines or [title]
    truncated = lines[:max_lines]
    if len(truncated[-1]) > max_chars - 1:
        truncated[-1] = truncated[-1][: max_chars - 1].rstrip() + "…"
    else:
        truncated[-1] = truncated[-1].rstrip() + "…"
    return truncated


def _render_poster_svg(meta: dict[str, Any]) -> str:
    c1, c2, accent = meta["palette"]
    title_lines = _wrap_title(meta["title"], max_chars=15, max_lines=3)
    font_size = 42 if len(title_lines) <= 2 else 34
    line_height = int(font_size * 1.16)
    base_y = 435 - (len(title_lines) - 1) * line_height

    title_tspans = "".join(
        f'<text x="32" y="{base_y + idx * line_height}" fill="#FFFFFF" '
        f'font-family="{_FONT_STACK}" font-size="{font_size}" font-weight="800" '
        f'letter-spacing="-0.8">{escape(line)}</text>'
        for idx, line in enumerate(title_lines)
    )

    genre = escape(meta["genre"].upper())
    year = escape(meta["year"])
    rating = escape(meta["rating"])
    extra = escape(meta["extra"])
    subtitle = escape(meta["subtitle"])
    badge = escape(meta["badge"])
    initial = escape(meta["title"][:1].upper() if meta["title"] else "S")

    return f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 400 600" width="400" height="600">
  <defs>
    <linearGradient id="bg" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0%" stop-color="{c1}"/>
      <stop offset="55%" stop-color="{c2}"/>
      <stop offset="100%" stop-color="#07070A"/>
    </linearGradient>
    <radialGradient id="glow" cx="78%" cy="22%" r="65%">
      <stop offset="0%" stop-color="{accent}" stop-opacity="0.48"/>
      <stop offset="60%" stop-color="{accent}" stop-opacity="0.10"/>
      <stop offset="100%" stop-color="{accent}" stop-opacity="0"/>
    </radialGradient>
    <linearGradient id="vignette" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0%" stop-color="#000000" stop-opacity="0.15"/>
      <stop offset="48%" stop-color="#000000" stop-opacity="0.08"/>
      <stop offset="100%" stop-color="#050508" stop-opacity="0.94"/>
    </linearGradient>
  </defs>
  <rect width="400" height="600" fill="url(#bg)"/>
  <rect width="400" height="600" fill="url(#glow)"/>
  <circle cx="330" cy="115" r="145" fill="none" stroke="{accent}" stroke-opacity="0.18" stroke-width="2"/>
  <circle cx="330" cy="115" r="98" fill="none" stroke="#FFFFFF" stroke-opacity="0.08" stroke-width="1"/>
  <text x="265" y="255" text-anchor="middle" fill="#FFFFFF" fill-opacity="0.07"
        font-family="{_FONT_STACK}" font-size="250" font-weight="900">{initial}</text>
  <rect width="400" height="600" fill="url(#vignette)"/>
  <rect x="0" y="0" width="400" height="5" fill="{accent}"/>

  <!-- Top badges -->
  <rect x="28" y="28" width="128" height="28" rx="6" fill="#000000" fill-opacity="0.55" stroke="{accent}" stroke-opacity="0.6"/>
  <text x="92" y="47" text-anchor="middle" fill="#F8FAFC" font-family="{_FONT_STACK}" font-size="11" font-weight="700" letter-spacing="1.2">{genre}</text>

  <rect x="296" y="28" width="76" height="28" rx="14" fill="#E50914"/>
  <text x="334" y="47" text-anchor="middle" fill="#FFFFFF" font-family="{_FONT_STACK}" font-size="12" font-weight="800">&#9733; {rating}</text>

  <!-- Accent divider -->
  <rect x="32" y="{base_y - 54}" width="44" height="4" rx="2" fill="{accent}"/>
  <text x="86" y="{base_y - 47}" fill="{accent}" font-family="{_FONT_STACK}" font-size="11" font-weight="700" letter-spacing="1.6">{badge}</text>

  <!-- Title -->
  {title_tspans}

  <!-- Metadata footer -->
  <text x="32" y="538" fill="#CBD5E1" font-family="{_FONT_STACK}" font-size="13" font-weight="500">{subtitle}</text>
  <rect x="32" y="554" width="60" height="24" rx="4" fill="#FFFFFF" fill-opacity="0.12"/>
  <text x="62" y="570" text-anchor="middle" fill="#F8FAFC" font-family="{_FONT_STACK}" font-size="12" font-weight="700">{year}</text>
  <rect x="102" y="554" width="84" height="24" rx="4" fill="#FFFFFF" fill-opacity="0.12"/>
  <text x="144" y="570" text-anchor="middle" fill="#E2E8F0" font-family="{_FONT_STACK}" font-size="12" font-weight="600">{extra}</text>
</svg>"""


def _render_backdrop_svg(meta: dict[str, Any], width: int = 1280, height: int = 720) -> str:
    c1, c2, accent = meta["palette"]
    is_still = width < 800
    max_chars = 24 if is_still else 28
    title_lines = _wrap_title(meta["title"], max_chars=max_chars, max_lines=2)
    font_size = 40 if is_still else 72
    line_height = int(font_size * 1.14)
    scale = width / 1280.0
    pad_x = int(76 * scale)
    base_y = int((475 if len(title_lines) == 1 else 435) * scale)

    title_tspans = "".join(
        f'<text x="{pad_x}" y="{base_y + idx * line_height}" fill="#FFFFFF" '
        f'font-family="{_FONT_STACK}" font-size="{font_size}" font-weight="900" '
        f'letter-spacing="-1.5">{escape(line)}</text>'
        for idx, line in enumerate(title_lines)
    )

    genre = escape(meta["genre"].upper())
    year = escape(meta["year"])
    rating = escape(meta["rating"])
    extra = escape(meta["extra"])
    subtitle = escape(meta["subtitle"])
    badge = escape(meta["badge"])
    initial = escape(meta["title"][:1].upper() if meta["title"] else "S")

    sub_font = max(14, int(24 * scale))
    pill_font = max(12, int(18 * scale))
    badge_y = int(base_y - 68 * scale)
    sub_y = int(base_y + len(title_lines) * line_height + 16 * scale)
    pill_y = int(sub_y + 28 * scale)

    return f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {width} {height}" width="{width}" height="{height}">
  <defs>
    <linearGradient id="bg" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0%" stop-color="#07070B"/>
      <stop offset="48%" stop-color="{c1}"/>
      <stop offset="100%" stop-color="{c2}"/>
    </linearGradient>
    <radialGradient id="spot" cx="76%" cy="32%" r="60%">
      <stop offset="0%" stop-color="{accent}" stop-opacity="0.46"/>
      <stop offset="55%" stop-color="{accent}" stop-opacity="0.12"/>
      <stop offset="100%" stop-color="{accent}" stop-opacity="0"/>
    </radialGradient>
    <linearGradient id="leftFade" x1="0" y1="0" x2="1" y2="0">
      <stop offset="0%" stop-color="#050508" stop-opacity="0.95"/>
      <stop offset="52%" stop-color="#050508" stop-opacity="0.62"/>
      <stop offset="100%" stop-color="#050508" stop-opacity="0.10"/>
    </linearGradient>
    <linearGradient id="bottomFade" x1="0" y1="0" x2="0" y2="1">
      <stop offset="60%" stop-color="#050508" stop-opacity="0"/>
      <stop offset="100%" stop-color="#050508" stop-opacity="0.92"/>
    </linearGradient>
  </defs>
  <rect width="{width}" height="{height}" fill="url(#bg)"/>
  <rect width="{width}" height="{height}" fill="url(#spot)"/>

  <!-- Atmospheric cinema geometry on right side -->
  <circle cx="{int(980 * scale)}" cy="{int(260 * scale)}" r="{int(260 * scale)}" fill="none" stroke="{accent}" stroke-opacity="0.20" stroke-width="{max(1, int(3 * scale))}"/>
  <circle cx="{int(980 * scale)}" cy="{int(260 * scale)}" r="{int(180 * scale)}" fill="none" stroke="#FFFFFF" stroke-opacity="0.09" stroke-width="{max(1, int(2 * scale))}"/>
  <text x="{int(980 * scale)}" y="{int(430 * scale)}" text-anchor="middle" fill="#FFFFFF" fill-opacity="0.07"
        font-family="{_FONT_STACK}" font-size="{int(420 * scale)}" font-weight="900">{initial}</text>

  <rect width="{width}" height="{height}" fill="url(#leftFade)"/>
  <rect width="{width}" height="{height}" fill="url(#bottomFade)"/>

  <!-- Left cinematic accent bar & badge -->
  <rect x="{pad_x}" y="{badge_y}" width="{int(56 * scale)}" height="{max(3, int(6 * scale))}" rx="3" fill="#E50914"/>
  <text x="{pad_x + int(72 * scale)}" y="{badge_y + int(10 * scale)}" fill="{accent}"
        font-family="{_FONT_STACK}" font-size="{pill_font}" font-weight="800" letter-spacing="2">{badge} &#8226; {genre}</text>

  <!-- Title -->
  {title_tspans}

  <!-- Subtitle & Metadata Pills -->
  <text x="{pad_x}" y="{sub_y}" fill="#CBD5E1" font-family="{_FONT_STACK}" font-size="{sub_font}" font-weight="500">{subtitle}</text>

  <rect x="{pad_x}" y="{pill_y}" width="{int(110 * scale)}" height="{int(38 * scale)}" rx="{int(19 * scale)}" fill="#E50914"/>
  <text x="{pad_x + int(55 * scale)}" y="{pill_y + int(25 * scale)}" text-anchor="middle" fill="#FFFFFF"
        font-family="{_FONT_STACK}" font-size="{pill_font}" font-weight="800">&#9733; {rating}</text>

  <rect x="{pad_x + int(124 * scale)}" y="{pill_y}" width="{int(96 * scale)}" height="{int(38 * scale)}" rx="{int(8 * scale)}" fill="#FFFFFF" fill-opacity="0.14"/>
  <text x="{pad_x + int(172 * scale)}" y="{pill_y + int(25 * scale)}" text-anchor="middle" fill="#F8FAFC"
        font-family="{_FONT_STACK}" font-size="{pill_font}" font-weight="700">{year}</text>

  <rect x="{pad_x + int(234 * scale)}" y="{pill_y}" width="{int(134 * scale)}" height="{int(38 * scale)}" rx="{int(8 * scale)}" fill="#FFFFFF" fill-opacity="0.14"/>
  <text x="{pad_x + int(301 * scale)}" y="{pill_y + int(25 * scale)}" text-anchor="middle" fill="#E2E8F0"
        font-family="{_FONT_STACK}" font-size="{pill_font}" font-weight="600">{extra}</text>
</svg>"""


def _render_logo_svg(meta: dict[str, Any]) -> str:
    c1, c2, accent = meta["palette"]
    badge = escape(meta["badge"][:6])
    title = escape(meta["title"][:24])
    quality = escape(meta["rating"])
    ch_num = escape(meta["extra"])

    return f"""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 240 140" width="240" height="140">
  <defs>
    <linearGradient id="lbg" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0%" stop-color="{c1}"/>
      <stop offset="100%" stop-color="{c2}"/>
    </linearGradient>
  </defs>
  <rect width="240" height="140" rx="16" fill="url(#lbg)"/>
  <rect x="2" y="2" width="236" height="136" rx="14" fill="none" stroke="{accent}" stroke-opacity="0.45" stroke-width="2"/>
  <rect x="16" y="16" width="52" height="22" rx="6" fill="#000000" fill-opacity="0.45"/>
  <text x="42" y="31" text-anchor="middle" fill="#E2E8F0" font-family="{_FONT_STACK}" font-size="11" font-weight="700">{ch_num}</text>
  <rect x="184" y="16" width="40" height="22" rx="6" fill="{accent}"/>
  <text x="204" y="31" text-anchor="middle" fill="#09090B" font-family="{_FONT_STACK}" font-size="11" font-weight="900">{quality}</text>
  <text x="120" y="84" text-anchor="middle" fill="#FFFFFF" font-family="{_FONT_STACK}" font-size="40" font-weight="900" letter-spacing="1.5">{badge}</text>
  <text x="120" y="118" text-anchor="middle" fill="#CBD5E1" font-family="{_FONT_STACK}" font-size="12" font-weight="600">{title}</text>
</svg>"""


@router.get("/artwork/{kind}/{item_id}.svg")
async def mock_artwork_svg(kind: str, item_id: str) -> Response:
    meta = lookup_artwork_meta(item_id)
    if meta is None:
        meta = lookup_scale_artwork_meta(item_id)
    if meta is None:
        safe_label = item_id.replace("_", " ").replace("-", " ").title() or "Stalker OTT"
        meta = {
            "kind": kind,
            "title": safe_label,
            "subtitle": "Stalker OTT Preview",
            "year": "2025",
            "genre": "Featured",
            "rating": "8.4",
            "extra": "HD",
            "palette": ("#0F172A", "#312E81", "#E50914"),
            "badge": "OTT",
        }

    norm_kind = kind.strip().lower()
    if norm_kind == "logo":
        svg = _render_logo_svg(meta)
    elif norm_kind == "backdrop":
        svg = _render_backdrop_svg(meta, width=1280, height=720)
    elif norm_kind == "still":
        svg = _render_backdrop_svg(meta, width=640, height=360)
    else:
        svg = _render_poster_svg(meta)

    return Response(
        content=svg,
        media_type="image/svg+xml",
        headers={"Cache-Control": "public, max-age=86400"},
    )
