from __future__ import annotations

import asyncio
import hashlib
import json
import re
import time
from dataclasses import dataclass
from typing import Any
from urllib.parse import quote, urlparse

import httpx

MAG_USER_AGENT = (
    "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 "
    "(KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"
)

MAG_STB_VER = (
    "ImageDescription: 0.2.18-r14-pub-250; ImageDate: Fri Jan 15 15:20:44 EET 2016; "
    "PORTAL version: 5.1.0; API Version: JS API version: 328; "
    "STB API version: 134; Player Engine version: 0x566"
)

_CMD_PREFIX_RE = re.compile(r"^(?:(?:ffmpeg|ffrt\d*|auto)\s+)+", re.IGNORECASE)
_PLAYABLE_SCHEME_RE = re.compile(r"^(?:https?|rtmps?|rtsp|mms|udp|rtp)://", re.IGNORECASE)
_PAREN_CODE_RE = re.compile(r"\(([A-Z]{2,8}\d{2,6})\)")
_SN_CODE_RE = re.compile(r"\b(SN\d{3,6})\b", re.IGNORECASE)
_BR_TAG_RE = re.compile(r"<br\s*/?>", re.IGNORECASE)
_HTML_TAG_RE = re.compile(r"<[^>]+>")


@dataclass
class StalkerConfig:
    portal_url: str
    mac: str
    sn: str = ""
    stb_model: str = "MAG250"
    device_id: str = ""
    device_id2: str = ""
    signature: str = ""
    timeout: float = 15.0


class StalkerError(Exception):
    def __init__(
        self,
        message: str,
        code: str | None = None,
        block_msg: str | None = None,
        raw_data: Any = None,
    ) -> None:
        super().__init__(message)
        self.message = message
        self.code = code
        self.block_msg = block_msg
        self.raw_data = raw_data


def clean_stream_cmd(cmd: str) -> str:
    """Strip Stalker player prefixes like 'ffmpeg ', 'ffrt ', 'auto ' from a stream cmd."""
    if not cmd:
        return ""
    cleaned = cmd.strip().strip('"').strip("'").strip()
    cleaned = _CMD_PREFIX_RE.sub("", cleaned).strip()
    return cleaned


def _is_playable_url(value: str) -> bool:
    return bool(_PLAYABLE_SCHEME_RE.match(value.strip()))


def normalize_portal_endpoint(portal_url: str) -> list[str]:
    """Return ordered candidate Stalker API endpoints for a given portal URL."""
    raw = (portal_url or "").strip()
    if not raw:
        return []
    if not re.match(r"^https?://", raw, re.IGNORECASE):
        raw = f"http://{raw}"

    parsed = urlparse(raw)
    if not parsed.netloc:
        return []

    origin = f"{parsed.scheme}://{parsed.netloc}"
    path = parsed.path.rstrip("/")

    candidates: list[str] = []

    def _add(url: str) -> None:
        if url not in candidates:
            candidates.append(url)

    lower_path = path.lower()

    # If the caller already gave a direct PHP entrypoint, try it first.
    if lower_path.endswith("/server/load.php"):
        _add(f"{origin}{path}")
        base_path = path[: -len("/server/load.php")]
    elif lower_path.endswith("/load.php"):
        _add(f"{origin}{path}")
        base_path = path.rsplit("/", 1)[0]
    elif lower_path.endswith("/portal.php"):
        _add(f"{origin}{path}")
        base_path = path[: -len("/portal.php")]
    else:
        base_path = path

    # Strip trailing client entrypoint suffixes like /c or /c/index.html.
    if base_path.lower().endswith("/c/index.html"):
        base_path = base_path[: -len("/c/index.html")]
    elif base_path.lower().endswith("/c"):
        base_path = base_path[: -len("/c")]
    base_path = base_path.rstrip("/")

    base_url = f"{origin}{base_path}"

    if base_path.lower().endswith("/stalker_portal"):
        parent_path = base_path[: -len("/stalker_portal")].rstrip("/")
        parent_url = f"{origin}{parent_path}"
        _add(f"{base_url}/server/load.php")
        _add(f"{parent_url}/server/load.php")
        _add(f"{parent_url}/portal.php")
        _add(f"{base_url}/portal.php")
    else:
        _add(f"{base_url}/server/load.php")
        _add(f"{base_url}/stalker_portal/server/load.php")
        _add(f"{base_url}/portal.php")

    # Also include origin-level fallbacks when portal_url contained a subpath.
    if base_path:
        _add(f"{origin}/server/load.php")
        _add(f"{origin}/stalker_portal/server/load.php")
        _add(f"{origin}/portal.php")

    return candidates


def _derive_referer(endpoint_or_url: str) -> str:
    raw = (endpoint_or_url or "").strip()
    if not raw:
        return ""
    if not re.match(r"^https?://", raw, re.IGNORECASE):
        raw = f"http://{raw}"
    parsed = urlparse(raw)
    origin = f"{parsed.scheme}://{parsed.netloc}"
    path = parsed.path.rstrip("/")
    lower = path.lower()
    for suffix in ("/server/load.php", "/load.php", "/portal.php", "/c/index.html", "/c"):
        if lower.endswith(suffix):
            path = path[: -len(suffix)]
            break
    path = path.rstrip("/")
    return f"{origin}{path}/c/"


def _strip_html(text: str) -> str:
    without_br = _BR_TAG_RE.sub(" ", text)
    without_tags = _HTML_TAG_RE.sub("", without_br)
    return re.sub(r"\s+", " ", without_tags).strip()


def _extract_error_code(text: str) -> str | None:
    if not text:
        return None
    m = _PAREN_CODE_RE.search(text)
    if m:
        return m.group(1).upper()
    m = _SN_CODE_RE.search(text)
    if m:
        return m.group(1).upper()
    return None


def _parse_stalker_json(resp: httpx.Response) -> dict[str, Any]:
    text = (resp.text or "").strip()
    if not text:
        raise StalkerError("Empty response from Stalker portal", code="EMPTY_RESPONSE")
    if "authorization failed" in text.lower():
        raise StalkerError("Authorization failed.", code="AUTH_FAILED")
    try:
        data = json.loads(text)
    except json.JSONDecodeError as exc:
        snippet = text[:200]
        raise StalkerError(
            f"Invalid JSON from Stalker portal (HTTP {resp.status_code}): {snippet}",
            code="INVALID_JSON",
        ) from exc
    if not isinstance(data, dict):
        raise StalkerError("Unexpected non-object JSON payload from Stalker portal", code="INVALID_PAYLOAD")
    return data


class StalkerClient:
    """Async Stalker / Ministra MAG STB protocol client."""

    def __init__(
        self,
        config: StalkerConfig,
        client: httpx.AsyncClient | None = None,
    ) -> None:
        self.config = config
        self._client: httpx.AsyncClient | None = client
        self._owns_client: bool = client is None
        self.endpoint: str | None = None
        self.token: str | None = None
        self.random: str = ""
        self.profile: dict[str, Any] | None = None

    async def __aenter__(self) -> StalkerClient:
        self._ensure_client()
        return self

    async def __aexit__(self, exc_type: Any, exc: Any, tb: Any) -> None:
        await self.close()

    def _ensure_client(self) -> httpx.AsyncClient:
        if self._client is None:
            self._client = httpx.AsyncClient(
                timeout=self.config.timeout,
                follow_redirects=True,
                verify=False,
            )
            self._owns_client = True
        return self._client

    async def close(self) -> None:
        if self._client is not None and self._owns_client:
            await self._client.aclose()
            self._client = None

    def build_headers(
        self,
        *,
        include_auth: bool = True,
        endpoint: str | None = None,
    ) -> dict[str, str]:
        mac_encoded = quote(self.config.mac.strip(), safe="")
        referer = _derive_referer(endpoint or self.endpoint or self.config.portal_url)
        headers: dict[str, str] = {
            "User-Agent": MAG_USER_AGENT,
            "X-User-Agent": f"Model: {self.config.stb_model}; Link: WiFi",
            "Referer": referer,
            "Cookie": f"mac={mac_encoded}; stb_lang=en; timezone=GMT",
            "Accept": "*/*",
            "Connection": "Keep-Alive",
        }
        if include_auth and self.token:
            headers["Authorization"] = f"Bearer {self.token}"
        return headers

    def stream_headers(self) -> dict[str, str]:
        """Headers suitable for media players (ExoPlayer / VLC / hls.js) opening resolved URLs."""
        return {
            "User-Agent": MAG_USER_AGENT,
            "X-User-Agent": f"Model: {self.config.stb_model}; Link: WiFi",
            "Referer": _derive_referer(self.endpoint or self.config.portal_url),
        }

    async def handshake(self) -> tuple[str, str]:
        client = self._ensure_client()
        candidates = normalize_portal_endpoint(self.config.portal_url)
        if not candidates:
            raise StalkerError("Invalid portal_url: no candidate endpoints", code="INVALID_URL")
        if self.endpoint and self.endpoint in candidates:
            candidates = [self.endpoint] + [c for c in candidates if c != self.endpoint]

        params = {
            "type": "stb",
            "action": "handshake",
            "token": "",
            "JsHttpRequest": "1-xml",
        }

        last_err: str = "Unknown error"
        for candidate in candidates:
            try:
                resp = await client.get(
                    candidate,
                    params=params,
                    headers=self.build_headers(include_auth=False, endpoint=candidate),
                )
                if resp.status_code >= 400:
                    last_err = f"{candidate} returned HTTP {resp.status_code}"
                    continue
                payload = _parse_stalker_json(resp)
                js = payload.get("js")
                if isinstance(js, dict) and js.get("token"):
                    self.endpoint = candidate
                    self.token = str(js["token"])
                    self.random = str(js.get("random", ""))
                    return self.token, self.random
                last_err = f"{candidate} returned handshake without token"
            except StalkerError as exc:
                last_err = f"{candidate}: {exc.message}"
            except httpx.HTTPError as exc:
                last_err = f"{candidate}: {exc}"

        raise StalkerError(
            f"Stalker handshake failed for {self.config.portal_url}: {last_err}",
            code="HANDSHAKE_FAILED",
        )

    async def get_profile(self) -> dict[str, Any]:
        if not self.token or not self.endpoint:
            await self.handshake()

        client = self._ensure_client()
        metrics = json.dumps(
            {
                "mac": self.config.mac,
                "sn": self.config.sn,
                "model": self.config.stb_model,
                "type": "STB",
                "uid": "",
                "random": self.random,
            },
            separators=(",", ":"),
        )
        hw_version_2 = hashlib.sha1(self.config.mac.encode("utf-8")).hexdigest()
        params: dict[str, str] = {
            "type": "stb",
            "action": "get_profile",
            "hd": "1",
            "ver": MAG_STB_VER,
            "num_banks": "2",
            "sn": self.config.sn,
            "stb_type": self.config.stb_model,
            "image_version": "218",
            "video_out": "hdmi",
            "device_id": self.config.device_id,
            "device_id2": self.config.device_id2,
            "signature": self.config.signature,
            "auth_second_step": "1" if (self.config.sn or self.config.device_id or self.config.signature) else "0",
            "hw_version": "1.7-BD-00",
            "hw_version_2": hw_version_2,
            "not_valid_token": "0",
            "client_type": "STB",
            "timestamp": str(int(time.time())),
            "api_signature": "263",
            "metrics": metrics,
            "JsHttpRequest": "1-xml",
        }

        assert self.endpoint is not None
        try:
            resp = await client.get(
                self.endpoint,
                params=params,
                headers=self.build_headers(include_auth=True),
            )
            resp.raise_for_status()
        except httpx.HTTPError as exc:
            raise StalkerError(f"Profile request failed: {exc}", code="HTTP_ERROR") from exc

        payload = _parse_stalker_json(resp)
        js = payload.get("js")
        if not isinstance(js, dict) or not js:
            raise StalkerError(
                "Portal rejected device or returned empty profile",
                code="PROFILE_EMPTY",
                raw_data=js,
            )

        raw_block_msg = str(js.get("block_msg") or "").strip()
        raw_msg = str(js.get("msg") or "").strip()
        status_val = js.get("status")
        is_blocked_status = status_val == 1 or str(status_val).strip() == "1"
        combined_raw = f"{raw_msg} {raw_block_msg}".strip()
        extracted_code = _extract_error_code(combined_raw)

        if raw_block_msg or is_blocked_status or extracted_code == "SN1001":
            clean_block = _strip_html(raw_block_msg) if raw_block_msg else ""
            if raw_msg and clean_block and raw_msg.lower() not in clean_block.lower():
                err_message = f"{raw_msg}: {clean_block}"
            else:
                err_message = clean_block or raw_msg or "Device blocked by Stalker portal"
            raise StalkerError(
                err_message,
                code=extracted_code or ("PORTAL_BLOCKED" if is_blocked_status else None),
                block_msg=raw_block_msg or None,
                raw_data=js,
            )

        self.profile = js
        return js

    async def authenticate(self) -> dict[str, Any]:
        await self.handshake()
        return await self.get_profile()

    async def test_connection(self) -> dict[str, Any]:
        result: dict[str, Any] = {
            "ok": False,
            "portal_url": self.config.portal_url,
            "endpoint": self.endpoint,
            "handshake_ok": False,
            "profile_ok": False,
            "error_code": None,
            "error_msg": None,
            "raw_profile": None,
        }
        try:
            await self.handshake()
            result["endpoint"] = self.endpoint
            result["handshake_ok"] = True
        except StalkerError as exc:
            result["error_code"] = exc.code or "HANDSHAKE_FAILED"
            result["error_msg"] = exc.message
            return result
        except Exception as exc:
            result["error_code"] = "UNEXPECTED_ERROR"
            result["error_msg"] = str(exc)
            return result

        try:
            profile = await self.get_profile()
            result["profile_ok"] = True
            result["ok"] = True
            result["raw_profile"] = profile
        except StalkerError as exc:
            result["error_code"] = exc.code or "PROFILE_FAILED"
            result["error_msg"] = exc.message
            result["raw_profile"] = exc.raw_data
        except Exception as exc:
            result["error_code"] = "UNEXPECTED_ERROR"
            result["error_msg"] = str(exc)
        return result

    async def _request_js(
        self,
        params: dict[str, Any],
        *,
        retry_auth: bool = True,
    ) -> Any:
        if not self.token or not self.endpoint:
            await self.authenticate()

        client = self._ensure_client()
        full_params = dict(params)
        full_params.setdefault("JsHttpRequest", "1-xml")

        assert self.endpoint is not None
        try:
            resp = await client.get(
                self.endpoint,
                params=full_params,
                headers=self.build_headers(include_auth=True),
            )
            if resp.status_code in (401, 403) and retry_auth:
                self.token = None
                await self.authenticate()
                return await self._request_js(params, retry_auth=False)
            resp.raise_for_status()
            payload = _parse_stalker_json(resp)
        except StalkerError as exc:
            if exc.code == "AUTH_FAILED" and retry_auth:
                self.token = None
                await self.authenticate()
                return await self._request_js(params, retry_auth=False)
            raise
        except httpx.HTTPError as exc:
            raise StalkerError(f"Portal request failed: {exc}", code="HTTP_ERROR") from exc

        return payload.get("js")

    async def get_itv_genres(self) -> list[dict[str, Any]]:
        js = await self._request_js({"type": "itv", "action": "get_genres"})
        if isinstance(js, list):
            return [item for item in js if isinstance(item, dict)]
        if isinstance(js, dict) and isinstance(js.get("data"), list):
            return [item for item in js["data"] if isinstance(item, dict)]
        return []

    async def get_all_channels(self) -> list[dict[str, Any]]:
        js = await self._request_js(
            {
                "type": "itv",
                "action": "get_all_channels",
                "force_ch_link_check": "",
            }
        )
        if isinstance(js, dict) and isinstance(js.get("data"), list):
            return [item for item in js["data"] if isinstance(item, dict)]
        if isinstance(js, list):
            return [item for item in js if isinstance(item, dict)]
        return []

    async def get_short_epg(self, channel_id: str, size: int = 10) -> list[dict[str, Any]]:
        js = await self._request_js(
            {
                "type": "itv",
                "action": "get_short_epg",
                "ch_id": str(channel_id),
                "size": str(size),
            }
        )
        if isinstance(js, list):
            return [item for item in js if isinstance(item, dict)]
        if isinstance(js, dict) and isinstance(js.get("data"), list):
            return [item for item in js["data"] if isinstance(item, dict)]
        return []

    async def get_epg_info(
        self,
        period: int = 6,
        channel_ids: list[str] | None = None,
    ) -> dict[str, list[dict[str, Any]]]:
        epg_map: dict[str, list[dict[str, Any]]] = {}
        try:
            js = await self._request_js(
                {
                    "type": "itv",
                    "action": "get_epg_info",
                    "period": str(period),
                }
            )
            raw_data = js.get("data") if isinstance(js, dict) else js
            if isinstance(raw_data, dict):
                for ch_id, entries in raw_data.items():
                    if isinstance(entries, list):
                        valid = [e for e in entries if isinstance(e, dict)]
                        if valid:
                            epg_map[str(ch_id)] = valid
        except StalkerError:
            epg_map = {}

        if epg_map:
            return epg_map

        # Fallback to per-channel get_short_epg when bulk get_epg_info is unsupported/empty.
        target_ids = channel_ids
        if target_ids is None:
            try:
                channels = await self.get_all_channels()
                target_ids = [str(ch["id"]) for ch in channels[:50] if "id" in ch]
            except StalkerError:
                return {}

        sem = asyncio.Semaphore(6)

        async def _fetch_one(cid: str) -> tuple[str, list[dict[str, Any]]]:
            async with sem:
                try:
                    return cid, await self.get_short_epg(cid, size=10)
                except StalkerError:
                    return cid, []

        results = await asyncio.gather(*(_fetch_one(cid) for cid in target_ids))
        return {cid: items for cid, items in results if items}

    async def get_vod_categories(self) -> list[dict[str, Any]]:
        js = await self._request_js({"type": "vod", "action": "get_categories"})
        if isinstance(js, list):
            return [item for item in js if isinstance(item, dict)]
        if isinstance(js, dict) and isinstance(js.get("data"), list):
            return [item for item in js["data"] if isinstance(item, dict)]
        return []

    async def _paginate_ordered_list(
        self,
        stalker_type: str,
        extra_params: dict[str, Any],
        max_pages: int = 10,
    ) -> list[dict[str, Any]]:
        collected: list[dict[str, Any]] = []
        seen_ids: set[str] = set()

        for page in range(1, max(1, max_pages) + 1):
            params = {
                "type": stalker_type,
                "action": "get_ordered_list",
                "p": str(page),
                **extra_params,
            }
            js = await self._request_js(params)
            if not isinstance(js, dict):
                if isinstance(js, list):
                    collected.extend(item for item in js if isinstance(item, dict))
                break

            page_items = js.get("data")
            if not isinstance(page_items, list) or not page_items:
                break

            added_this_page = 0
            for item in page_items:
                if not isinstance(item, dict):
                    continue
                item_id = str(item.get("id", ""))
                if item_id and item_id in seen_ids:
                    continue
                if item_id:
                    seen_ids.add(item_id)
                collected.append(item)
                added_this_page += 1

            total_items = int(js.get("total_items") or 0)
            max_page_items = int(js.get("max_page_items") or len(page_items) or 14)

            if total_items > 0 and (len(collected) >= total_items or page * max_page_items >= total_items):
                break
            if added_this_page == 0 or len(page_items) < max_page_items:
                break

        return collected

    async def get_vod_items(
        self,
        category: str = "*",
        max_pages: int = 10,
    ) -> list[dict[str, Any]]:
        return await self._paginate_ordered_list(
            "vod",
            {"category": str(category), "sortby": "added"},
            max_pages=max_pages,
        )

    async def get_series_categories(self) -> list[dict[str, Any]]:
        try:
            js = await self._request_js({"type": "series", "action": "get_categories"})
        except StalkerError:
            return []
        if isinstance(js, list):
            return [item for item in js if isinstance(item, dict)]
        if isinstance(js, dict) and isinstance(js.get("data"), list):
            return [item for item in js["data"] if isinstance(item, dict)]
        return []

    async def get_series_items(
        self,
        category: str = "*",
        max_pages: int = 10,
    ) -> list[dict[str, Any]]:
        return await self._paginate_ordered_list(
            "series",
            {"category": str(category), "sortby": "added"},
            max_pages=max_pages,
        )

    async def get_series_seasons(self, series_id: str) -> list[dict[str, Any]]:
        return await self._paginate_ordered_list(
            "series",
            {
                "movie_id": str(series_id),
                "season_id": "0",
                "episode_id": "0",
                "sortby": "added",
            },
            max_pages=5,
        )

    async def get_season_episodes(
        self,
        series_id: str,
        season_id: str,
    ) -> list[dict[str, Any]]:
        items = await self._paginate_ordered_list(
            "series",
            {
                "movie_id": str(series_id),
                "season_id": str(season_id),
                "episode_id": "0",
                "sortby": "added",
            },
            max_pages=10,
        )

        # Some Stalker portals return a single season object with a `"series": [1, 2, ...]` list.
        if (
            len(items) == 1
            and isinstance(items[0].get("series"), list)
            and items[0]["series"]
            and not items[0].get("is_episode")
        ):
            season_obj = items[0]
            expanded: list[dict[str, Any]] = []
            for ep_num in season_obj["series"]:
                try:
                    ep_int = int(ep_num)
                except (TypeError, ValueError):
                    continue
                expanded.append(
                    {
                        "id": f"{series_id}_{season_id}_e{ep_int}",
                        "series_id": str(series_id),
                        "season_id": str(season_id),
                        "season_number": int(season_obj.get("season_number") or 1),
                        "episode_number": ep_int,
                        "series_number": ep_int,
                        "name": f"Episode {ep_int}",
                        "description": str(season_obj.get("description") or ""),
                        "cmd": str(season_obj.get("cmd") or ""),
                        "duration": int(season_obj.get("time") or 45),
                        "is_episode": 1,
                    }
                )
            return expanded

        return items

    async def create_link(
        self,
        stalker_type: str,
        cmd: str,
        episode_num: int | None = None,
    ) -> str:
        type_map = {
            "itv": "itv",
            "live": "itv",
            "vod": "vod",
            "movie": "vod",
            "series": "series",
            "episode": "series",
        }
        resolved_type = type_map.get(stalker_type.lower(), stalker_type.lower())
        cleaned_input = clean_stream_cmd(cmd)

        params: dict[str, Any] = {
            "type": resolved_type,
            "action": "create_link",
            "cmd": cmd,
            "forced_storage": "0",
            "disable_ad": "0",
            "download": "0",
            "force_ch_link_check": "0",
        }
        if episode_num is not None:
            params["series"] = str(episode_num)

        resolved_url = ""
        try:
            js = await self._request_js(params)
            if isinstance(js, dict):
                raw_link = js.get("cmd") or js.get("url") or ""
                resolved_url = clean_stream_cmd(str(raw_link))
            elif isinstance(js, str):
                resolved_url = clean_stream_cmd(js)
        except StalkerError as exc:
            # Propagate hard auth/portal block errors; fall back only if cmd is already playable.
            if exc.code in {"AUTH_FAILED", "HANDSHAKE_FAILED", "SN1001", "PORTAL_BLOCKED"}:
                raise
            if _is_playable_url(cleaned_input):
                return cleaned_input
            raise

        if resolved_url and _is_playable_url(resolved_url):
            return resolved_url
        if _is_playable_url(cleaned_input):
            return cleaned_input
        if resolved_url:
            return resolved_url

        raise StalkerError(
            f"Portal create_link returned empty stream URL for type={resolved_type}",
            code="LINK_EMPTY",
        )
