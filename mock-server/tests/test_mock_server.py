from __future__ import annotations

import json

import httpx
import pytest

from app.config import Settings
from app.main import app
from app.stalker import mock_server
from app.stalker.client import (
    StalkerClient,
    StalkerConfig,
    StalkerError,
    clean_stream_cmd,
    normalize_portal_endpoint,
)
from app.stalker.mock_catalog import (
    LIVE_CHANNELS,
    LIVE_GENRES,
    SERIES_CATEGORIES,
    SERIES_ITEMS,
    VOD_CATEGORIES,
    VOD_MOVIES,
)

MOCK_PORTAL_URL = "http://127.0.0.1:8000/mock/stalker_portal"
MOCK_LOAD_PATH = "/mock/stalker_portal/server/load.php"
DEFAULT_MAC = "00:1A:79:00:00:01"
DEFAULT_SN = "MOCK000000001"


# ---------------------------------------------------------------------------
# Unit Tests: clean_stream_cmd & normalize_portal_endpoint
# ---------------------------------------------------------------------------


@pytest.mark.parametrize(
    ("raw_cmd", "expected"),
    [
        ("ffmpeg http://stream.example.com/live/101.ts", "http://stream.example.com/live/101.ts"),
        ("ffrt http://stream.example.com/live/102.m3u8", "http://stream.example.com/live/102.m3u8"),
        ("ffrt2 https://cdn.example.com/vod/movie.mp4", "https://cdn.example.com/vod/movie.mp4"),
        ("auto https://cdn.example.com/hls/master.m3u8", "https://cdn.example.com/hls/master.m3u8"),
        ("FFMPEG   auto  ffrt  https://cdn.example.com/a.m3u8  ", "https://cdn.example.com/a.m3u8"),
        ('"ffmpeg http://stream.example.com/quoted.ts"', "http://stream.example.com/quoted.ts"),
        ("'ffrt http://stream.example.com/single.ts'", "http://stream.example.com/single.ts"),
        (
            "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
            "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
        ),
        ("", ""),
        ("   ", ""),
    ],
)
def test_clean_stream_cmd(raw_cmd: str, expected: str) -> None:
    assert clean_stream_cmd(raw_cmd) == expected


def test_normalize_portal_endpoint_variants() -> None:
    # Bare domain without scheme
    bare = normalize_portal_endpoint("portal.example.com")
    assert bare == [
        "http://portal.example.com/server/load.php",
        "http://portal.example.com/stalker_portal/server/load.php",
        "http://portal.example.com/portal.php",
    ]

    # /c/ client entrypoint with trailing slash
    with_c = normalize_portal_endpoint("http://portal.example.com/c/")
    assert with_c == [
        "http://portal.example.com/server/load.php",
        "http://portal.example.com/stalker_portal/server/load.php",
        "http://portal.example.com/portal.php",
    ]

    # /c/index.html on HTTPS
    with_index = normalize_portal_endpoint("https://portal.example.com/c/index.html")
    assert with_index[0] == "https://portal.example.com/server/load.php"
    assert "https://portal.example.com/stalker_portal/server/load.php" in with_index
    assert all("/c/" not in candidate for candidate in with_index)

    # /stalker_portal/c/ with nested subpath and trailing slashes
    nested = normalize_portal_endpoint("http://127.0.0.1:8000/mock/stalker_portal/c///")
    assert nested[0] == "http://127.0.0.1:8000/mock/stalker_portal/server/load.php"
    assert "http://127.0.0.1:8000/mock/server/load.php" in nested
    assert "http://127.0.0.1:8000/mock/portal.php" in nested
    assert "http://127.0.0.1:8000/server/load.php" in nested
    assert len(nested) == len(set(nested))
    assert all("//server" not in c and "//portal" not in c for c in nested)

    # Direct PHP entrypoints remain first candidate
    direct_load = normalize_portal_endpoint("http://portal.test/stalker_portal/server/load.php")
    assert direct_load[0] == "http://portal.test/stalker_portal/server/load.php"

    direct_portal = normalize_portal_endpoint("http://portal.test/portal.php")
    assert direct_portal[0] == "http://portal.test/portal.php"

    # Empty / blank URLs
    assert normalize_portal_endpoint("") == []
    assert normalize_portal_endpoint("   ") == []


# ---------------------------------------------------------------------------
# Root, Health, CORS & Live /mock/config Endpoints
# ---------------------------------------------------------------------------


async def test_root_health_and_cors(mock_http_client: httpx.AsyncClient) -> None:
    root = await mock_http_client.get("/", headers={"Origin": "http://localhost:3000"})
    assert root.status_code == 200
    assert root.headers.get("access-control-allow-origin") == "*"
    root_data = root.json()
    assert root_data["status"] == "ok"
    assert root_data["endpoints"]["portal_base"] == "/mock/stalker_portal"
    assert root_data["endpoints"]["portal_api"] == MOCK_LOAD_PATH
    assert root_data["endpoints"]["config"] == "/mock/config"
    assert root_data["endpoints"]["health"] == "/health"
    assert root_data["enforce_sn"] is False
    assert root_data["expected_sn"] == DEFAULT_SN

    health = await mock_http_client.get("/health")
    assert health.status_code == 200
    health_data = health.json()
    assert health_data == {
        "status": "ok",
        "channels": len(LIVE_CHANNELS),
        "movies": len(VOD_MOVIES),
        "series": len(SERIES_ITEMS),
        "enforce_sn": False,
        "expected_sn": DEFAULT_SN,
    }


async def test_mock_config_get_and_post(mock_http_client: httpx.AsyncClient) -> None:
    initial = await mock_http_client.get("/mock/config")
    assert initial.status_code == 200
    assert initial.json() == {
        "enforce_sn": False,
        "expected_sn": DEFAULT_SN,
        "default_mac": DEFAULT_MAC,
        "scale_mode": False,
        "disable_all_channels": False,
        "fail_channels_midway": False,
        "epg_timeout_or_huge": False,
        "token_expire_after": 0,
        "create_link_error": "",
        "vod_is_series_mode": False,
        "redirect_handshake": False,
    }

    updated = await mock_http_client.post(
        "/mock/config",
        json={"enforce_sn": True, "expected_sn": "  MOCK999999999  "},
    )
    assert updated.status_code == 200
    assert updated.json() == {
        "ok": True,
        "enforce_sn": True,
        "expected_sn": "MOCK999999999",
        "default_mac": DEFAULT_MAC,
        "scale_mode": False,
        "disable_all_channels": False,
        "fail_channels_midway": False,
        "epg_timeout_or_huge": False,
        "token_expire_after": 0,
        "create_link_error": "",
        "vod_is_series_mode": False,
        "redirect_handshake": False,
    }

    # Verify /health and / reflect live toggle immediately
    health = (await mock_http_client.get("/health")).json()
    assert health["enforce_sn"] is True
    assert health["expected_sn"] == "MOCK999999999"

    root = (await mock_http_client.get("/")).json()
    assert root["enforce_sn"] is True
    assert root["expected_sn"] == "MOCK999999999"

    # Partial update preserves untouched field
    partial = await mock_http_client.post("/mock/config", json={"enforce_sn": False})
    assert partial.status_code == 200
    assert partial.json()["enforce_sn"] is False
    assert partial.json()["expected_sn"] == "MOCK999999999"


# ---------------------------------------------------------------------------
# Mock Stalker Full Protocol Flows
# ---------------------------------------------------------------------------


async def test_mock_stalker_full_protocol_flow(mock_http_client: httpx.AsyncClient) -> None:
    # Client shell HTML is served at /mock/stalker_portal/c/
    shell_resp = await mock_http_client.get("/mock/stalker_portal/c/")
    assert shell_resp.status_code == 200
    assert "Mock Stalker" in shell_resp.text

    cfg = StalkerConfig(
        portal_url=f"{MOCK_PORTAL_URL}/c/",
        mac=DEFAULT_MAC,
        sn=DEFAULT_SN,
    )
    stalker = StalkerClient(cfg, client=mock_http_client)

    # 1. Handshake
    token, rand_val = await stalker.handshake()
    assert token
    assert rand_val
    assert stalker.endpoint == f"http://127.0.0.1:8000{MOCK_LOAD_PATH}"

    # 2. Profile & account_info
    profile = await stalker.get_profile()
    assert profile["status"] == 0
    assert profile["mac"] == DEFAULT_MAC
    assert profile["stb_sn"] == DEFAULT_SN
    assert profile["stb_type"] == "MAG250"

    acct = await mock_http_client.get(
        MOCK_LOAD_PATH,
        params={"type": "account_info", "action": "get_main_info"},
        headers=stalker.build_headers(include_auth=True),
    )
    assert acct.status_code == 200
    assert acct.json()["js"]["mac"] == DEFAULT_MAC

    # 3. Live TV (ITV) genres, channels, EPG, create_link
    genres = await stalker.get_itv_genres()
    assert len(genres) == len(LIVE_GENRES)

    channels = await stalker.get_all_channels()
    assert len(channels) == len(LIVE_CHANNELS)

    epg_map = await stalker.get_epg_info(period=6)
    assert len(epg_map) == len(LIVE_CHANNELS)
    assert all(len(progs) > 0 for progs in epg_map.values())

    short_epg = await stalker.get_short_epg("101", size=5)
    assert 1 <= len(short_epg) <= 5
    assert all(p["ch_id"] == "101" for p in short_epg)

    live_url = await stalker.create_link("itv", channels[0]["cmd"])
    assert live_url.startswith("https://")
    assert ".m3u8" in live_url
    assert not live_url.lower().startswith("ffmpeg")

    # 4. VOD Movies categories, multi-page pagination, filtering, create_link
    vod_cats = await stalker.get_vod_categories()
    assert len(vod_cats) == len(VOD_CATEGORIES)

    movies = await stalker.get_vod_items(category="*", max_pages=5)
    assert len(movies) == len(VOD_MOVIES)  # Exercises >1 page (14 + 4 = 18)

    scifi_movies = await stalker.get_vod_items(category="2", max_pages=5)
    assert len(scifi_movies) > 0
    assert all(str(m["category_id"]) == "2" for m in scifi_movies)

    vod_url = await stalker.create_link("vod", movies[0]["cmd"])
    assert vod_url.startswith("https://")
    assert ".m3u8" in vod_url

    # 5. Series categories, items, seasons, episodes, create_link
    series_cats = await stalker.get_series_categories()
    assert len(series_cats) == len(SERIES_CATEGORIES)

    series_list = await stalker.get_series_items(category="*", max_pages=5)
    assert len(series_list) == len(SERIES_ITEMS)

    seasons = await stalker.get_series_seasons("2001")
    assert len(seasons) == 3

    episodes = await stalker.get_season_episodes("2001", "2001_s1")
    assert len(episodes) == 5
    assert episodes[0]["name"] == "Pilot"

    ep_url = await stalker.create_link("series", episodes[0]["cmd"], episode_num=1)
    assert ep_url.startswith("https://")
    assert ".m3u8" in ep_url


# ---------------------------------------------------------------------------
# Authorization Enforcement & Transparent Re-Auth
# ---------------------------------------------------------------------------


async def test_mock_missing_or_invalid_bearer_token(mock_http_client: httpx.AsyncClient) -> None:
    # Missing Authorization header
    resp_missing = await mock_http_client.get(
        MOCK_LOAD_PATH,
        params={"type": "stb", "action": "get_profile"},
    )
    assert resp_missing.status_code == 200
    assert resp_missing.text == "Authorization failed."

    # Invalid Bearer header
    resp_invalid = await mock_http_client.get(
        MOCK_LOAD_PATH,
        params={"type": "itv", "action": "get_all_channels"},
        headers={"Authorization": "Bearer DEADBEEF_INVALID_TOKEN"},
    )
    assert resp_invalid.status_code == 200
    assert resp_invalid.text == "Authorization failed."

    # Invalid token query param
    resp_query_invalid = await mock_http_client.get(
        MOCK_LOAD_PATH,
        params={"type": "vod", "action": "get_categories", "token": "WRONG"},
    )
    assert resp_query_invalid.status_code == 200
    assert resp_query_invalid.text == "Authorization failed."


async def test_stalker_client_reauthenticates_on_expired_token(
    mock_http_client: httpx.AsyncClient,
) -> None:
    cfg = StalkerConfig(portal_url=MOCK_PORTAL_URL, mac=DEFAULT_MAC, sn=DEFAULT_SN)
    stalker = StalkerClient(cfg, client=mock_http_client)
    first_token, _ = await stalker.handshake()
    await stalker.get_profile()

    # Simulate server-side session eviction
    mock_server._valid_tokens.clear()

    genres = await stalker.get_itv_genres()
    assert len(genres) == len(LIVE_GENRES)
    assert stalker.token is not None
    assert stalker.token != first_token


# ---------------------------------------------------------------------------
# SN1001 Serial Number Lock Enforcement via Live /mock/config Toggle
# ---------------------------------------------------------------------------


async def test_sn1001_enforcement_toggle_via_mock_config(
    mock_http_client: httpx.AsyncClient,
) -> None:
    # Enable SN enforcement via POST /mock/config
    toggle_on = await mock_http_client.post(
        "/mock/config",
        json={"enforce_sn": True, "expected_sn": DEFAULT_SN},
    )
    assert toggle_on.status_code == 200
    assert toggle_on.json()["enforce_sn"] is True

    # Wrong SN fails get_profile with SN1001
    bad_cfg = StalkerConfig(portal_url=MOCK_PORTAL_URL, mac=DEFAULT_MAC, sn="WRONG_SN_999")
    bad_client = StalkerClient(bad_cfg, client=mock_http_client)
    await bad_client.handshake()

    with pytest.raises(StalkerError) as exc_info:
        await bad_client.get_profile()

    err = exc_info.value
    assert err.code == "SN1001"
    assert err.block_msg is not None and "SN1001" in err.block_msg
    assert "Serial Number mismatch" in err.message

    bad_test = await bad_client.test_connection()
    assert bad_test["ok"] is False
    assert bad_test["handshake_ok"] is True
    assert bad_test["profile_ok"] is False
    assert bad_test["error_code"] == "SN1001"

    # Matching SN succeeds cleanly
    good_cfg = StalkerConfig(portal_url=MOCK_PORTAL_URL, mac=DEFAULT_MAC, sn=DEFAULT_SN)
    good_client = StalkerClient(good_cfg, client=mock_http_client)
    profile = await good_client.authenticate()
    assert profile["status"] == 0
    assert profile["stb_sn"] == DEFAULT_SN

    good_test = await good_client.test_connection()
    assert good_test["ok"] is True
    assert good_test["handshake_ok"] is True
    assert good_test["profile_ok"] is True
    assert good_test["error_code"] is None

    # Disabling SN enforcement via POST /mock/config lets the previous wrong SN authenticate
    toggle_off = await mock_http_client.post("/mock/config", json={"enforce_sn": False})
    assert toggle_off.status_code == 200
    assert toggle_off.json()["enforce_sn"] is False

    unlocked_profile = await bad_client.authenticate()
    assert unlocked_profile["status"] == 0
    assert unlocked_profile["stb_sn"] == "WRONG_SN_999"


# ---------------------------------------------------------------------------
# SVG Artwork Endpoints
# ---------------------------------------------------------------------------


async def test_svg_artwork_endpoints(mock_http_client: httpx.AsyncClient) -> None:
    # Known movie poster
    poster = await mock_http_client.get("/mock/artwork/poster/1001.svg")
    assert poster.status_code == 200
    assert poster.headers["content-type"].startswith("image/svg+xml")
    assert "<svg" in poster.text
    assert 'viewBox="0 0 400 600"' in poster.text
    assert "Inception" in poster.text

    # Known movie backdrop
    backdrop = await mock_http_client.get("/mock/artwork/backdrop/1001.svg")
    assert backdrop.status_code == 200
    assert backdrop.headers["content-type"].startswith("image/svg+xml")
    assert 'viewBox="0 0 1280 720"' in backdrop.text
    assert "Inception" in backdrop.text

    # Known channel logo
    logo = await mock_http_client.get("/mock/artwork/logo/101.svg")
    assert logo.status_code == 200
    assert logo.headers["content-type"].startswith("image/svg+xml")
    assert "AS1" in logo.text

    # Known episode still
    still = await mock_http_client.get("/mock/artwork/still/2001_s1_e1.svg")
    assert still.status_code == 200
    assert still.headers["content-type"].startswith("image/svg+xml")
    assert 'viewBox="0 0 640 360"' in still.text
    assert "Pilot" in still.text

    # Unknown item_id with .svg renders synthesized fallback SVG gracefully (including line wrap)
    fallback = await mock_http_client.get("/mock/artwork/poster/unknown_custom_id.svg")
    assert fallback.status_code == 200
    assert fallback.headers["content-type"].startswith("image/svg+xml")
    assert ">Unknown Custom</text>" in fallback.text
    assert ">Id</text>" in fallback.text
    assert "Stalker OTT Preview" in fallback.text

    # Missing .svg extension returns 404
    missing = await mock_http_client.get("/mock/artwork/poster/unknown_item_id")
    assert missing.status_code == 404


# ---------------------------------------------------------------------------
# Helpers for Scale & Chaos Tests
# ---------------------------------------------------------------------------


async def _issue_token_headers(client: httpx.AsyncClient) -> dict[str, str]:
    resp = await client.get(
        MOCK_LOAD_PATH,
        params={"type": "stb", "action": "handshake", "token": ""},
    )
    assert resp.status_code == 200
    token = resp.json()["js"]["token"]
    assert token
    return {"Authorization": f"Bearer {token}"}


# ---------------------------------------------------------------------------
# Deterministic Scale Mode (150 Genres / 15k Channels / 60k Movies / 10k Series)
# ---------------------------------------------------------------------------


def test_mock_scale_mode_env_var(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("MOCK_SCALE_MODE", "true")
    cfg = Settings(_env_file=None)
    assert cfg.mock_scale_mode is True

    monkeypatch.setenv("MOCK_SCALE_MODE", "false")
    cfg_off = Settings(_env_file=None)
    assert cfg_off.mock_scale_mode is False


async def test_scale_mode_genres_and_streamed_15k_channels(
    mock_http_client: httpx.AsyncClient,
) -> None:
    toggle = await mock_http_client.post("/mock/config", json={"scale_mode": True})
    assert toggle.status_code == 200
    assert toggle.json()["scale_mode"] is True

    health = (await mock_http_client.get("/health")).json()
    assert health["channels"] == 15_000
    assert health["movies"] == 60_000
    assert health["series"] == 10_000

    headers = await _issue_token_headers(mock_http_client)

    # 1. 150 Live TV genres including 5 censored="1" adult genres & realistic country/topic groups
    genres_resp = await mock_http_client.get(
        MOCK_LOAD_PATH,
        params={"type": "itv", "action": "get_genres"},
        headers=headers,
    )
    assert genres_resp.status_code == 200
    genres = genres_resp.json()["js"]
    concrete_genres = [g for g in genres if g["id"] != "*"]
    assert len(concrete_genres) == 150

    censored_genres = [g for g in concrete_genres if g["censored"] == "1"]
    assert len(censored_genres) == 5
    non_adult_genres = [g for g in concrete_genres if g["censored"] == "0"]
    assert len(non_adult_genres) == 145

    titles = {g["title"] for g in concrete_genres}
    for expected_title in (
        "US | Sports",
        "UK | News",
        "CA | Entertainment",
        "DE | Cinema",
        "IN | Live",
    ):
        assert expected_title in titles

    # 2. Streamed get_all_channels emits full 15,000-channel JSON (~10-15 MB) cleanly
    all_resp = await mock_http_client.get(
        MOCK_LOAD_PATH,
        params={"type": "itv", "action": "get_all_channels"},
        headers=headers,
    )
    assert all_resp.status_code == 200
    assert all_resp.headers["content-type"].startswith("application/json")
    raw_size = len(all_resp.content)
    assert 9_000_000 <= raw_size <= 18_000_000

    payload = all_resp.json()
    js = payload["js"]
    assert js["total_items"] == 15_000
    assert js["max_page_items"] == 15_000
    channels = js["data"]
    assert len(channels) == 15_000

    first_ch = channels[0]
    assert first_ch["id"] == "10001"
    assert first_ch["number"] == "1"
    assert first_ch["tv_genre_id"] == "1"
    assert first_ch["censored"] == "0"
    assert first_ch["cmd"].startswith("ffmpeg https://")
    assert first_ch["logo"] == "/mock/artwork/logo/10001.svg"

    # Adult channels belong to the 5 adult genres (5 * 100 = 500)
    adult_channels = [ch for ch in channels if ch["censored"] == "1"]
    assert len(adult_channels) == 500
    assert len({ch["tv_genre_id"] for ch in channels}) == 150

    # Reset scale_mode cleanly restores default counts
    reset = await mock_http_client.post("/mock/config", json={"scale_mode": False})
    assert reset.status_code == 200
    assert reset.json()["scale_mode"] is False
    health_after = (await mock_http_client.get("/health")).json()
    assert health_after["channels"] == len(LIVE_CHANNELS)


async def test_scale_mode_itv_genre_ordered_list_and_short_epg_and_artwork(
    mock_http_client: httpx.AsyncClient,
) -> None:
    await mock_http_client.post("/mock/config", json={"scale_mode": True})
    headers = await _issue_token_headers(mock_http_client)

    # All genres paginated (14 items/page out of 15,000)
    all_p1 = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={"type": "itv", "action": "get_ordered_list", "genre": "*", "p": 1},
            headers=headers,
        )
    ).json()["js"]
    assert all_p1["total_items"] == 15_000
    assert all_p1["max_page_items"] == 14
    assert all_p1["cur_page"] == 1
    assert len(all_p1["data"]) == 14

    # Genre-scoped pagination (100 channels/genre -> 7 full pages of 14 + 2 on page 8)
    g1_p1 = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={"type": "itv", "action": "get_ordered_list", "genre": "1", "p": 1},
            headers=headers,
        )
    ).json()["js"]
    assert g1_p1["total_items"] == 100
    assert g1_p1["max_page_items"] == 14
    assert len(g1_p1["data"]) == 14
    assert all(ch["tv_genre_id"] == "1" for ch in g1_p1["data"])

    g1_p8 = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={"type": "itv", "action": "get_ordered_list", "genre": "1", "p": 8},
            headers=headers,
        )
    ).json()["js"]
    assert g1_p8["total_items"] == 100
    assert len(g1_p8["data"]) == 2
    assert {ch["id"] for ch in g1_p1["data"]}.isdisjoint({ch["id"] for ch in g1_p8["data"]})

    # Adult genre returns censored="1" channels
    adult_p1 = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={"type": "itv", "action": "get_ordered_list", "genre": "146", "p": 1},
            headers=headers,
        )
    ).json()["js"]
    assert adult_p1["total_items"] == 100
    assert all(ch["censored"] == "1" for ch in adult_p1["data"])

    # Unknown genre returns empty page cleanly
    missing_g = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={"type": "itv", "action": "get_ordered_list", "genre": "999", "p": 1},
            headers=headers,
        )
    ).json()["js"]
    assert missing_g["total_items"] == 0
    assert missing_g["data"] == []

    # Scale get_short_epg works for any of the 15,000 scale channels
    short_epg = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={"type": "itv", "action": "get_short_epg", "ch_id": "25000", "size": 4},
            headers=headers,
        )
    ).json()["js"]
    assert len(short_epg) == 4
    assert all(p["ch_id"] == "25000" for p in short_epg)

    # Scale artwork renders crisp SVGs for scale channel, movie, series, and episode IDs
    for path in (
        "/mock/artwork/logo/10001.svg",
        "/mock/artwork/poster/100001.svg",
        "/mock/artwork/backdrop/200001.svg",
        "/mock/artwork/still/200001_s1_e1.svg",
    ):
        art = await mock_http_client.get(path)
        assert art.status_code == 200
        assert art.headers["content-type"].startswith("image/svg+xml")
        assert "<svg" in art.text


async def test_scale_mode_60k_movies_search_and_10k_series_drilldown(
    mock_http_client: httpx.AsyncClient,
) -> None:
    await mock_http_client.post("/mock/config", json={"scale_mode": True})
    headers = await _issue_token_headers(mock_http_client)

    # --- 60,000 Movies across 40 VOD categories ---
    vod_cats = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={"type": "vod", "action": "get_categories"},
            headers=headers,
        )
    ).json()["js"]
    assert len([c for c in vod_cats if c["id"] != "*"]) == 40

    movies_all = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={"type": "vod", "action": "get_ordered_list", "category": "*", "p": 1},
            headers=headers,
        )
    ).json()["js"]
    assert movies_all["total_items"] == 60_000
    assert movies_all["max_page_items"] == 14
    assert len(movies_all["data"]) == 14

    movies_cat7 = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={"type": "vod", "action": "get_ordered_list", "category": "7", "p": 2},
            headers=headers,
        )
    ).json()["js"]
    assert movies_cat7["total_items"] == 1_500
    assert len(movies_cat7["data"]) == 14
    assert all(str(m["category_id"]) == "7" for m in movies_cat7["data"])

    # Deterministic remote search across 60,000 movies (single token & multi-word exact title)
    search_quantum_1 = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={
                "type": "vod",
                "action": "get_ordered_list",
                "category": "*",
                "search": "Quantum",
                "p": 1,
            },
            headers=headers,
        )
    ).json()["js"]
    search_quantum_2 = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={
                "type": "vod",
                "action": "get_ordered_list",
                "category": "*",
                "search": "Quantum",
                "p": 1,
            },
            headers=headers,
        )
    ).json()["js"]
    assert search_quantum_1["total_items"] == 1_500
    assert len(search_quantum_1["data"]) == 14
    assert all("quantum" in m["name"].lower() for m in search_quantum_1["data"])
    assert [m["id"] for m in search_quantum_1["data"]] == [
        m["id"] for m in search_quantum_2["data"]
    ]

    exact_title = movies_all["data"][0]["name"]
    search_exact = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={
                "type": "vod",
                "action": "get_ordered_list",
                "category": "*",
                "search": exact_title,
                "p": 1,
            },
            headers=headers,
        )
    ).json()["js"]
    assert search_exact["total_items"] >= 1
    assert any(m["name"] == exact_title for m in search_exact["data"])

    search_empty = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={
                "type": "vod",
                "action": "get_ordered_list",
                "category": "*",
                "search": "zzznonexistentmovie999",
                "p": 1,
            },
            headers=headers,
        )
    ).json()["js"]
    assert search_empty["total_items"] == 0
    assert search_empty["data"] == []

    # --- 10,000 Series across 25 categories + on-demand seasons & episodes ---
    series_cats = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={"type": "series", "action": "get_categories"},
            headers=headers,
        )
    ).json()["js"]
    assert len([c for c in series_cats if c["id"] != "*"]) == 25

    series_all = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={"type": "series", "action": "get_ordered_list", "category": "*", "p": 1},
            headers=headers,
        )
    ).json()["js"]
    assert series_all["total_items"] == 10_000
    assert series_all["max_page_items"] == 14
    assert len(series_all["data"]) == 14

    series_cat4 = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={"type": "series", "action": "get_ordered_list", "category": "4", "p": 1},
            headers=headers,
        )
    ).json()["js"]
    assert series_cat4["total_items"] == 400
    assert all(str(s["category_id"]) == "4" for s in series_cat4["data"])

    # Series remote search
    series_search = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={
                "type": "series",
                "action": "get_ordered_list",
                "category": "*",
                "search": "Northern",
                "p": 1,
            },
            headers=headers,
        )
    ).json()["js"]
    assert series_search["total_items"] == 400
    assert all("northern" in s["name"].lower() for s in series_search["data"])

    # On-demand seasons & episodes for arbitrary scale movie_id (first & last series)
    for target_sid in ("200001", "210000"):
        seasons_js = (
            await mock_http_client.get(
                MOCK_LOAD_PATH,
                params={
                    "type": "series",
                    "action": "get_ordered_list",
                    "movie_id": target_sid,
                    "season_id": "0",
                    "p": 1,
                },
                headers=headers,
            )
        ).json()["js"]
        assert 2 <= seasons_js["total_items"] <= 5
        first_season = seasons_js["data"][0]
        assert first_season["id"] == f"{target_sid}_s1"
        assert first_season["is_season"] == 1

        episodes_js = (
            await mock_http_client.get(
                MOCK_LOAD_PATH,
                params={
                    "type": "series",
                    "action": "get_ordered_list",
                    "movie_id": target_sid,
                    "season_id": first_season["id"],
                    "p": 1,
                },
                headers=headers,
            )
        ).json()["js"]
        assert 6 <= episodes_js["total_items"] <= 10
        assert len(episodes_js["data"]) == episodes_js["total_items"]
        first_ep = episodes_js["data"][0]
        assert first_ep["series_id"] == target_sid
        assert first_ep["season_id"] == first_season["id"]
        assert first_ep["is_episode"] == 1
        assert first_ep["cmd"].startswith("ffmpeg https://")


# ---------------------------------------------------------------------------
# Real-World Portal Chaos Toggles & Watchdog
# ---------------------------------------------------------------------------


async def test_chaos_disable_all_channels_and_lazy_genre_fallback(
    mock_http_client: httpx.AsyncClient,
) -> None:
    headers = await _issue_token_headers(mock_http_client)

    on = await mock_http_client.post("/mock/config", json={"disable_all_channels": True})
    assert on.status_code == 200
    assert on.json()["disable_all_channels"] is True

    resp = await mock_http_client.get(
        MOCK_LOAD_PATH,
        params={"type": "itv", "action": "get_all_channels"},
        headers=headers,
    )
    assert resp.status_code == 200
    assert resp.json()["js"] is False

    # Per-genre fallback via itv get_ordered_list still works cleanly
    fallback = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={"type": "itv", "action": "get_ordered_list", "genre": "1", "p": 1},
            headers=headers,
        )
    ).json()["js"]
    assert fallback["total_items"] == 3
    assert all(ch["tv_genre_id"] == "1" for ch in fallback["data"])

    # Reset restores get_all_channels cleanly
    off = await mock_http_client.post("/mock/config", json={"disable_all_channels": False})
    assert off.json()["disable_all_channels"] is False
    restored = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={"type": "itv", "action": "get_all_channels"},
            headers=headers,
        )
    ).json()["js"]
    assert len(restored["data"]) == len(LIVE_CHANNELS)


async def test_chaos_fail_channels_midway_default_and_scale(
    mock_http_client: httpx.AsyncClient,
) -> None:
    headers = await _issue_token_headers(mock_http_client)

    # Default mode truncation (~50% mid-object)
    await mock_http_client.post("/mock/config", json={"fail_channels_midway": True})
    trunc_default = await mock_http_client.get(
        MOCK_LOAD_PATH,
        params={"type": "itv", "action": "get_all_channels"},
        headers=headers,
    )
    assert trunc_default.status_code == 200
    assert '"data":[' in trunc_default.text
    with pytest.raises(json.JSONDecodeError):
        json.loads(trunc_default.text)

    # StalkerClient raises INVALID_JSON on truncated channel payload
    cfg = StalkerConfig(portal_url=MOCK_PORTAL_URL, mac=DEFAULT_MAC, sn=DEFAULT_SN)
    stalker = StalkerClient(cfg, client=mock_http_client)
    with pytest.raises(StalkerError) as exc_info:
        await stalker.get_all_channels()
    assert exc_info.value.code == "INVALID_JSON"

    # Scale mode truncation (~50% of 15,000 channels -> ~5-9 MB, mid-object cut)
    await mock_http_client.post(
        "/mock/config",
        json={"scale_mode": True, "fail_channels_midway": True},
    )
    trunc_scale = await mock_http_client.get(
        MOCK_LOAD_PATH,
        params={"type": "itv", "action": "get_all_channels"},
        headers=headers,
    )
    assert trunc_scale.status_code == 200
    assert 4_000_000 <= len(trunc_scale.content) <= 9_500_000
    assert '"total_items":15000' in trunc_scale.text[:128]
    with pytest.raises(json.JSONDecodeError):
        json.loads(trunc_scale.text)

    # Reset restores clean full response
    await mock_http_client.post(
        "/mock/config",
        json={"scale_mode": False, "fail_channels_midway": False},
    )
    clean = await mock_http_client.get(
        MOCK_LOAD_PATH,
        params={"type": "itv", "action": "get_all_channels"},
        headers=headers,
    )
    assert len(clean.json()["js"]["data"]) == len(LIVE_CHANNELS)


async def test_chaos_epg_timeout_or_huge_preserves_short_epg(
    mock_http_client: httpx.AsyncClient,
) -> None:
    headers = await _issue_token_headers(mock_http_client)

    on = await mock_http_client.post("/mock/config", json={"epg_timeout_or_huge": True})
    assert on.json()["epg_timeout_or_huge"] is True

    huge_resp = await mock_http_client.get(
        MOCK_LOAD_PATH,
        params={"type": "itv", "action": "get_epg_info", "period": 6},
        headers=headers,
    )
    assert huge_resp.status_code == 200
    assert len(huge_resp.content) > 5 * 1024 * 1024
    parsed = huge_resp.json()
    assert isinstance(parsed["js"]["data"], dict)
    assert len(parsed["js"]["data"]) > 100

    # get_short_epg keeps working cleanly while bulk EPG is huge
    short_resp = await mock_http_client.get(
        MOCK_LOAD_PATH,
        params={"type": "itv", "action": "get_short_epg", "ch_id": "101", "size": 5},
        headers=headers,
    )
    assert short_resp.status_code == 200
    short_data = short_resp.json()["js"]
    assert len(short_data) == 5
    assert all(item["ch_id"] == "101" for item in short_data)

    # Reset restores normal compact bulk EPG
    off = await mock_http_client.post("/mock/config", json={"epg_timeout_or_huge": False})
    assert off.json()["epg_timeout_or_huge"] is False
    compact_resp = await mock_http_client.get(
        MOCK_LOAD_PATH,
        params={"type": "itv", "action": "get_epg_info", "period": 6},
        headers=headers,
    )
    assert len(compact_resp.content) < 500_000
    assert len(compact_resp.json()["js"]["data"]) == len(LIVE_CHANNELS)


async def test_chaos_token_expire_after_and_client_reauth(
    mock_http_client: httpx.AsyncClient,
) -> None:
    cfg_resp = await mock_http_client.post("/mock/config", json={"token_expire_after": 2})
    assert cfg_resp.status_code == 200
    assert cfg_resp.json()["token_expire_after"] == 2

    # Raw HTTP: exactly 2 authenticated requests succeed; 3rd returns "Authorization failed."
    headers = await _issue_token_headers(mock_http_client)
    r1 = await mock_http_client.get(
        MOCK_LOAD_PATH,
        params={"type": "watchdog", "action": "get_events"},
        headers=headers,
    )
    r2 = await mock_http_client.get(
        MOCK_LOAD_PATH,
        params={"type": "watchdog", "action": "get_events"},
        headers=headers,
    )
    r3 = await mock_http_client.get(
        MOCK_LOAD_PATH,
        params={"type": "watchdog", "action": "get_events"},
        headers=headers,
    )
    assert r1.json()["js"] == {"data": {"msgs": 0}}
    assert r2.json()["js"] == {"data": {"msgs": 0}}
    assert r3.text == "Authorization failed."

    # StalkerClient transparently re-authenticates when the token expires after 2 requests
    stalker = StalkerClient(
        StalkerConfig(portal_url=MOCK_PORTAL_URL, mac=DEFAULT_MAC, sn=DEFAULT_SN),
        client=mock_http_client,
    )
    await stalker.authenticate()  # req 1 (get_profile)
    first_token = stalker.token
    genres = await stalker.get_itv_genres()  # req 2
    assert len(genres) == len(LIVE_GENRES)

    # req 3 triggers "Authorization failed." -> single-flight re-auth -> retry succeeds
    vod_cats = await stalker.get_vod_categories()
    assert len(vod_cats) == len(VOD_CATEGORIES)
    assert stalker.token is not None
    assert stalker.token != first_token

    # Reset token_expire_after to 0 disables expiry
    await mock_http_client.post("/mock/config", json={"token_expire_after": 0})
    fresh_headers = await _issue_token_headers(mock_http_client)
    for _ in range(5):
        ok = await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={"type": "watchdog", "action": "get_events"},
            headers=fresh_headers,
        )
        assert ok.json()["js"] == {"data": {"msgs": 0}}


async def test_chaos_create_link_errors_and_reset(
    mock_http_client: httpx.AsyncClient,
) -> None:
    headers = await _issue_token_headers(mock_http_client)

    for stalker_type in ("itv", "vod", "series"):
        # "limit"
        await mock_http_client.post("/mock/config", json={"create_link_error": "limit"})
        res_limit = (
            await mock_http_client.get(
                MOCK_LOAD_PATH,
                params={"type": stalker_type, "action": "create_link", "cmd": "ffmpeg https://a.m3u8"},
                headers=headers,
            )
        ).json()["js"]
        assert res_limit["cmd"] == ""
        assert res_limit["error"] == "limit"

        # "nothing_to_play"
        await mock_http_client.post("/mock/config", json={"create_link_error": "nothing_to_play"})
        res_nothing = (
            await mock_http_client.get(
                MOCK_LOAD_PATH,
                params={"type": stalker_type, "action": "create_link", "cmd": "ffmpeg https://a.m3u8"},
                headers=headers,
            )
        ).json()["js"]
        assert res_nothing["cmd"] == ""
        assert res_nothing["error"] == "nothing_to_play"

        # "localhost"
        await mock_http_client.post("/mock/config", json={"create_link_error": "localhost"})
        res_local = (
            await mock_http_client.get(
                MOCK_LOAD_PATH,
                params={"type": stalker_type, "action": "create_link", "cmd": "ffmpeg https://a.m3u8"},
                headers=headers,
            )
        ).json()["js"]
        assert "http://localhost/" in res_local["cmd"]
        assert res_local["error"] == ""

    # Reset to "" restores normal playable stream link
    reset = await mock_http_client.post("/mock/config", json={"create_link_error": ""})
    assert reset.json()["create_link_error"] == ""
    normal = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={
                "type": "itv",
                "action": "create_link",
                "cmd": "ffmpeg https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
            },
            headers=headers,
        )
    ).json()["js"]
    assert normal["error"] == ""
    assert normal["cmd"] == "ffmpeg https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"


async def test_chaos_vod_is_series_mode_default_and_scale(
    mock_http_client: httpx.AsyncClient,
) -> None:
    headers = await _issue_token_headers(mock_http_client)

    on = await mock_http_client.post("/mock/config", json={"vod_is_series_mode": True})
    assert on.json()["vod_is_series_mode"] is True

    # type=series returns empty categories and empty ordered list
    series_cats = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={"type": "series", "action": "get_categories"},
            headers=headers,
        )
    ).json()["js"]
    assert series_cats == []

    series_items = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={"type": "series", "action": "get_ordered_list", "category": "*", "p": 1},
            headers=headers,
        )
    ).json()["js"]
    assert series_items["total_items"] == 0
    assert series_items["data"] == []

    # type=vod serves series with is_series=1 and series=[1,2,3,4,5,6]
    vod_p1 = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={"type": "vod", "action": "get_ordered_list", "category": "*", "p": 1},
            headers=headers,
        )
    ).json()["js"]
    vod_series = [item for item in vod_p1["data"] if item.get("is_series") == 1]
    assert len(vod_series) == len(SERIES_ITEMS)
    assert all(item["series"] == [1, 2, 3, 4, 5, 6] for item in vod_series)

    # Also works in scale mode
    await mock_http_client.post(
        "/mock/config",
        json={"scale_mode": True, "vod_is_series_mode": True},
    )
    scale_vod_p1 = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={"type": "vod", "action": "get_ordered_list", "category": "*", "p": 1},
            headers=headers,
        )
    ).json()["js"]
    scale_vod_series = [item for item in scale_vod_p1["data"] if item.get("is_series") == 1]
    assert len(scale_vod_series) >= 2
    assert all(item["series"] == [1, 2, 3, 4, 5, 6] for item in scale_vod_series)

    # Season drilldown via type=vod also works for old-style portals
    vod_seasons = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={
                "type": "vod",
                "action": "get_ordered_list",
                "movie_id": scale_vod_series[0]["id"],
                "season_id": "0",
            },
            headers=headers,
        )
    ).json()["js"]
    assert vod_seasons["total_items"] >= 2
    assert vod_seasons["data"][0]["series"] == [1, 2, 3, 4, 5, 6]

    # Reset restores type=series and normal VOD movies
    await mock_http_client.post(
        "/mock/config",
        json={"scale_mode": False, "vod_is_series_mode": False},
    )
    restored_series = (
        await mock_http_client.get(
            MOCK_LOAD_PATH,
            params={"type": "series", "action": "get_ordered_list", "category": "*", "p": 1},
            headers=headers,
        )
    ).json()["js"]
    assert restored_series["total_items"] == len(SERIES_ITEMS)


async def test_chaos_redirect_handshake_and_reset(
    mock_http_client: httpx.AsyncClient,
) -> None:
    redirect_path = "/mock/redirect/stalker_portal/server/load.php"
    handshake_params = {
        "type": "stb",
        "action": "handshake",
        "token": "",
        "JsHttpRequest": "1-xml",
    }

    # Disabled by default -> serves 200 directly without redirecting
    direct_resp = await mock_http_client.get(redirect_path, params=handshake_params)
    assert direct_resp.status_code == 200
    assert direct_resp.json()["js"]["token"]

    # Enable redirect_handshake -> returns 302 preserving query string
    on = await mock_http_client.post("/mock/config", json={"redirect_handshake": True})
    assert on.json()["redirect_handshake"] is True

    redir_resp = await mock_http_client.get(
        redirect_path,
        params=handshake_params,
        follow_redirects=False,
    )
    assert redir_resp.status_code == 302
    location = redir_resp.headers["location"]
    assert location.startswith("/mock/stalker_portal/server/load.php?")
    assert "type=stb" in location
    assert "action=handshake" in location

    # Following redirect completes handshake on /mock/stalker_portal/server/load.php
    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(
        transport=transport,
        base_url="http://127.0.0.1:8000",
        follow_redirects=True,
    ) as redirect_client:
        followed = await redirect_client.get(redirect_path, params=handshake_params)
        assert followed.status_code == 200
        assert followed.url.path == MOCK_LOAD_PATH
        assert followed.json()["js"]["token"]

    # Reset stops redirecting
    off = await mock_http_client.post("/mock/config", json={"redirect_handshake": False})
    assert off.json()["redirect_handshake"] is False
    after_reset = await mock_http_client.get(
        redirect_path,
        params=handshake_params,
        follow_redirects=False,
    )
    assert after_reset.status_code == 200
    assert after_reset.json()["js"]["token"]


async def test_watchdog_get_events(mock_http_client: httpx.AsyncClient) -> None:
    # Unauthenticated watchdog fails cleanly
    unauth = await mock_http_client.get(
        MOCK_LOAD_PATH,
        params={"type": "watchdog", "action": "get_events"},
    )
    assert unauth.status_code == 200
    assert unauth.text == "Authorization failed."

    # Authenticated watchdog returns {"js": {"data": {"msgs": 0}}}
    headers = await _issue_token_headers(mock_http_client)
    resp = await mock_http_client.get(
        MOCK_LOAD_PATH,
        params={"type": "watchdog", "action": "get_events"},
        headers=headers,
    )
    assert resp.status_code == 200
    assert resp.json()["js"] == {"data": {"msgs": 0}}

