from __future__ import annotations

import json
import re
import time
from collections.abc import Iterator
from datetime import datetime, timezone
from typing import Any

from app.stalker.mock_catalog import PUBLIC_HLS_STREAMS, _EPG_SHOWS_BY_GENRE

# ---------------------------------------------------------------------------
# Deterministic Scale Mode Constants (Zero RAM Bloat — Generated On The Fly)
# ---------------------------------------------------------------------------

SCALE_GENRE_COUNT = 150
SCALE_ADULT_GENRE_COUNT = 5
SCALE_CHANNELS_PER_GENRE = 100
SCALE_CHANNEL_COUNT = SCALE_GENRE_COUNT * SCALE_CHANNELS_PER_GENRE  # 15,000

SCALE_VOD_CATEGORY_COUNT = 40
SCALE_MOVIES_PER_CATEGORY = 1_500
SCALE_MOVIE_COUNT = SCALE_VOD_CATEGORY_COUNT * SCALE_MOVIES_PER_CATEGORY  # 60,000

SCALE_SERIES_CATEGORY_COUNT = 25
SCALE_SERIES_PER_CATEGORY = 400
SCALE_SERIES_COUNT = SCALE_SERIES_CATEGORY_COUNT * SCALE_SERIES_PER_CATEGORY  # 10,000

SCALE_CHANNEL_ID_OFFSET = 10_000  # IDs "10001" .. "25000"
SCALE_MOVIE_ID_OFFSET = 100_000  # IDs "100001" .. "160000"
SCALE_SERIES_ID_OFFSET = 200_000  # IDs "200001" .. "210000"

# Fixed epoch anchor so deterministic timestamps stay stable across calls.
_BASE_ADDED_TS = 1_767_225_600  # 2026-01-01 00:00:00 UTC

# 29 regions x 5 topics = 145 non-adult genres + 5 adult genres = 150 Live TV genres.
_REGIONS: tuple[str, ...] = (
    "US",
    "UK",
    "CA",
    "DE",
    "IN",
    "FR",
    "ES",
    "IT",
    "AU",
    "NL",
    "SE",
    "NO",
    "DK",
    "FI",
    "PL",
    "PT",
    "BR",
    "MX",
    "AR",
    "JP",
    "KR",
    "AE",
    "SA",
    "TR",
    "GR",
    "IE",
    "CH",
    "AT",
    "BE",
)

_TOPICS: tuple[str, ...] = (
    "Sports",
    "News",
    "Entertainment",
    "Cinema",
    "Live",
)

_ADULT_GENRE_TITLES: tuple[str, ...] = (
    "Adult | Late Night 1",
    "Adult | Late Night 2",
    "Adult | After Dark HD",
    "Adult | VIP Channels",
    "Adult | Private Collection",
)

_CHANNEL_NETWORKS: tuple[str, ...] = (
    "Premier",
    "Apex",
    "Metro",
    "Global",
    "Horizon",
    "Pulse",
    "Prime",
    "Velocity",
    "Summit",
    "Arena",
    "Focus",
    "Spectrum",
    "Star",
    "Beacon",
    "Vision",
    "Crown",
    "Atlas",
    "Central",
    "Direct",
    "Signal",
)

_CHANNEL_QUALITIES: tuple[str, ...] = ("HD", "FHD", "UHD", "4K", "HD", "FHD", "SD", "HD")

_VOD_CATEGORY_TITLES: tuple[str, ...] = (
    "Action & Adventure",
    "Sci-Fi & Cyberpunk",
    "Crime & Thriller",
    "Comedy",
    "Drama",
    "Documentary",
    "Horror",
    "Animation",
    "Family",
    "Mystery",
    "Fantasy",
    "War & History",
    "Western",
    "Romance",
    "Music & Concert",
    "Sports Cinema",
    "Biography",
    "Classic Cinema",
    "4K UHD Releases",
    "New Releases",
    "Box Office Hits",
    "Festival Winners",
    "Indie Spotlight",
    "Martial Arts",
    "Spy & Espionage",
    "Heist & Noir",
    "Space Opera",
    "Disaster & Survival",
    "Courtroom & Legal",
    "Supernatural",
    "British Cinema",
    "French Cinema",
    "Nordic Noir",
    "Korean Cinema",
    "Japanese Cinema",
    "Indian Cinema",
    "Spanish Cinema",
    "Italian Cinema",
    "Stand-Up Specials",
    "Short Films",
)

# 40 * 50 * 30 = 60,000 unique deterministic movie titles.
_MOVIE_ADJECTIVES: tuple[str, ...] = (
    "Crimson",
    "Silent",
    "Midnight",
    "Quantum",
    "Shadow",
    "Golden",
    "Frozen",
    "Emerald",
    "Obsidian",
    "Shattered",
    "Velocity",
    "Nebula",
    "Iron",
    "Phantom",
    "Velvet",
    "Solar",
    "Electric",
    "Fallen",
    "Infinite",
    "Cobalt",
    "Apex",
    "Hollow",
    "Astral",
    "Broken",
    "Sovereign",
    "Rogue",
    "Silver",
    "Feral",
    "Neon",
    "Vortex",
    "Cinder",
    "Arctic",
    "Lunar",
    "Titan",
    "Scarlet",
    "Radiant",
    "Echo",
    "Sunken",
    "Wicked",
    "Noble",
)

_MOVIE_NOUNS: tuple[str, ...] = (
    "Horizon",
    "Protocol",
    "Citadel",
    "Odyssey",
    "Vanguard",
    "Mirage",
    "Eclipse",
    "Reckoning",
    "Labyrinth",
    "Sentinel",
    "Voyager",
    "Paradox",
    "Frontier",
    "Chronicle",
    "Dominion",
    "Tempest",
    "Sanctuary",
    "Catalyst",
    "Syndicate",
    "Meridian",
    "Legacy",
    "Requiem",
    "Ascension",
    "Bastion",
    "Vector",
    "Crucible",
    "Spectre",
    "Harbor",
    "Canyon",
    "Empire",
    "Outpost",
    "Cipher",
    "Verdict",
    "Artifact",
    "Rift",
    "Tribute",
    "Signal",
    "Pulse",
    "Vault",
    "Genesis",
    "Nomad",
    "Atlas",
    "Summit",
    "Beacon",
    "Drift",
    "Kingdom",
    "Matrix",
    "Orbit",
    "Covenant",
    "Legend",
)

_MOVIE_SUBTITLES: tuple[str, ...] = (
    "",
    "Returns",
    "Rising",
    "Origins",
    "Reloaded",
    "Unbound",
    "Redemption",
    "Aftermath",
    "Awakening",
    "Zero",
    "Final Cut",
    "Directors Cut",
    "Part II",
    "Part III",
    "Chronicles",
    "Endgame",
    "Incursion",
    "Infinity",
    "Resurgence",
    "Vengeance",
    "Ascendant",
    "Showdown",
    "Reborn",
    "Overdrive",
    "Bloodline",
    "Ultimatum",
    "Extinction",
    "Supremacy",
    "Revelations",
    "Breakout",
)

_MOVIE_ADJ_L: tuple[str, ...] = tuple(w.lower() for w in _MOVIE_ADJECTIVES)
_MOVIE_NOUN_L: tuple[str, ...] = tuple(w.lower() for w in _MOVIE_NOUNS)
_MOVIE_SUB_L: tuple[str, ...] = tuple(w.lower() for w in _MOVIE_SUBTITLES)

_SERIES_CATEGORY_TITLES: tuple[str, ...] = (
    "Drama",
    "Sci-Fi & Mystery",
    "Crime & Thriller",
    "Miniseries",
    "Comedy Series",
    "Action Series",
    "Docuseries",
    "Anime",
    "Kids & Family",
    "Fantasy",
    "Historical",
    "Medical Drama",
    "Legal & Political",
    "Horror Series",
    "Reality & Competition",
    "British Drama",
    "K-Drama",
    "Nordic Series",
    "Spanish Series",
    "True Crime",
    "Nature & Space",
    "Tech & Business",
    "Sports Docs",
    "Anthology",
    "Classic TV",
)

# 25 * 40 * 10 = 10,000 unique deterministic series titles.
_SERIES_PREFIXES: tuple[str, ...] = (
    "Northern",
    "Dark",
    "Broken",
    "Hidden",
    "Last",
    "Glass",
    "Red",
    "Cold",
    "Deep",
    "Black",
    "Blue",
    "Silver",
    "Bright",
    "Lost",
    "Wild",
    "High",
    "Inner",
    "Outer",
    "First",
    "Second",
    "Final",
    "Secret",
    "Silent",
    "True",
    "New",
)

_SERIES_THEMES: tuple[str, ...] = (
    "Precinct",
    "Harbor",
    "Station",
    "Archive",
    "District",
    "Bridge",
    "Valley",
    "Corridor",
    "Ward",
    "Exchange",
    "Bureau",
    "Division",
    "Summit",
    "Colony",
    "Creek",
    "Crossing",
    "Tower",
    "Terminal",
    "Estate",
    "Academy",
    "Agency",
    "Order",
    "Council",
    "Circuit",
    "Syndicate",
    "Network",
    "Kingdom",
    "Frontier",
    "Coast",
    "Border",
    "Square",
    "Avenue",
    "Lane",
    "Court",
    "House",
    "Hall",
    "Point",
    "Ridge",
    "Island",
    "Bay",
)

_SERIES_SUFFIXES: tuple[str, ...] = (
    "",
    "Files",
    "Chronicles",
    "Origins",
    "Confidential",
    "Diaries",
    "Stories",
    "Unit",
    "Watch",
    "Legacy",
)

_SERIES_PREFIX_L: tuple[str, ...] = tuple(w.lower() for w in _SERIES_PREFIXES)
_SERIES_THEME_L: tuple[str, ...] = tuple(w.lower() for w in _SERIES_THEMES)
_SERIES_SUFFIX_L: tuple[str, ...] = tuple(w.lower() for w in _SERIES_SUFFIXES)

_EPISODE_TITLES: tuple[str, ...] = (
    "Pilot",
    "First Contact",
    "Crossroads",
    "Turning Point",
    "Signal Lost",
    "Inside Job",
    "False Flag",
    "Dark Horse",
    "Breaking Point",
    "Endgame",
)

_DIRECTORS: tuple[str, ...] = (
    "Elena Vance",
    "Marcus Holloway",
    "Kenji Takahashi",
    "Sofia Lindqvist",
    "David Mercer",
    "Priya Nair",
    "Lucas Moretti",
    "Claire Moreau",
    "Tomasz Zielinski",
    "Hannah Brooks",
)

_PALETTES: tuple[tuple[str, str, str], ...] = (
    ("#0B132B", "#1C2541", "#38BDF8"),
    ("#18090C", "#7F1D1D", "#E50914"),
    ("#052E16", "#166534", "#84CC16"),
    ("#1E1B4B", "#581C87", "#C084FC"),
    ("#140C08", "#7C2D12", "#FB923C"),
    ("#061A23", "#0E4A5C", "#2DD4BF"),
    ("#0F172A", "#1E3A8A", "#60A5FA"),
    ("#1F172A", "#831843", "#F472B6"),
)

_SLUG_RE = re.compile(r"[^a-z0-9]+")
_SEASON_NUM_RE = re.compile(r"(?:_s|^s)?(\d+)$", re.IGNORECASE)
_EPISODE_ID_RE = re.compile(r"^(\d+)_s(\d+)_e(\d+)$", re.IGNORECASE)


def _slugify(value: str) -> str:
    return _SLUG_RE.sub("_", value.lower()).strip("_")


def _format_ts(ts: int) -> str:
    return datetime.fromtimestamp(ts, tz=timezone.utc).strftime("%Y-%m-%d %H:%M:%S")


# ---------------------------------------------------------------------------
# 150 Live TV Genres & 15,000 Live TV Channels
# ---------------------------------------------------------------------------


def _genre_info(genre_num: int) -> tuple[str, str, bool]:
    """Return (title, topic_key, is_adult) for 1-based genre_num in 1..150."""
    non_adult_count = SCALE_GENRE_COUNT - SCALE_ADULT_GENRE_COUNT  # 145
    if genre_num <= non_adult_count:
        idx = genre_num - 1
        region = _REGIONS[idx // len(_TOPICS)]
        topic = _TOPICS[idx % len(_TOPICS)]
        return f"{region} | {topic}", topic, False
    adult_idx = genre_num - non_adult_count - 1
    return _ADULT_GENRE_TITLES[adult_idx], "Adult", True


def get_scale_live_genres() -> list[dict[str, Any]]:
    """Return '*' + 150 Live TV genres (145 country/topic + 5 censored='1' adult)."""
    genres: list[dict[str, Any]] = [
        {"id": "*", "title": "All", "alias": "all", "number": 0, "censored": "0"}
    ]
    for genre_num in range(1, SCALE_GENRE_COUNT + 1):
        title, _, is_adult = _genre_info(genre_num)
        genres.append(
            {
                "id": str(genre_num),
                "title": title,
                "alias": _slugify(title),
                "number": genre_num,
                "censored": "1" if is_adult else "0",
            }
        )
    return genres


def build_scale_channel(index: int) -> dict[str, Any]:
    """Deterministically build 1 of 15,000 Live TV channels for 0 <= index < 15000."""
    ch_num = index + 1
    ch_id = str(SCALE_CHANNEL_ID_OFFSET + ch_num)
    genre_num = (index // SCALE_CHANNELS_PER_GENRE) + 1
    slot = (index % SCALE_CHANNELS_PER_GENRE) + 1
    genre_title, topic, is_adult = _genre_info(genre_num)

    network = _CHANNEL_NETWORKS[(index * 7 + genre_num) % len(_CHANNEL_NETWORKS)]
    quality = _CHANNEL_QUALITIES[index % len(_CHANNEL_QUALITIES)]
    hd = 0 if quality == "SD" else 1
    stream = PUBLIC_HLS_STREAMS[index % len(PUBLIC_HLS_STREAMS)]
    censored = "1" if is_adult else "0"
    name = f"{genre_title} - {network} {slot:02d} {quality}"

    return {
        "id": ch_id,
        "name": name,
        "number": str(ch_num),
        "tv_genre_id": str(genre_num),
        "cmd": f"ffmpeg {stream}",
        "cmds": [
            {
                "id": ch_id,
                "ch_id": ch_id,
                "url": f"ffmpeg {stream}",
                "status": 1,
                "use_http_tmp_link": 1,
                "use_load_balancing": 0,
            }
        ],
        "logo": f"/mock/artwork/logo/{ch_id}.svg",
        "hd": hd,
        "epg_id": f"epg_{ch_id}",
        "xmltv_id": f"ch.{ch_id}.scale.mock",
        "censored": censored,
        "status": 1,
        "archive": 1,
        "tv_archive": 1,
        "tv_archive_duration": 72,
        "use_http_tmp_link": 1,
        "cost": "0",
        "count": 0,
        "monitoring_status": "1",
        "enable_monitoring": "1",
        "enable_tv_archive": 1,
        "wowza_tmp_link": 0,
        "nginx_secure_link": 0,
        "mc_cmd": f"1 {stream}",
        "cur_playing": f"{topic} Live Showcase #{slot:02d}",
    }


def iter_scale_all_channels_json(
    *,
    truncate_midway: bool = False,
    chunk_size: int = 250,
) -> Iterator[bytes]:
    """Stream the full 15,000-channel Stalker JSON (~11 MB) with O(1) server RAM.

    When truncate_midway=True, abruptly cuts the stream mid-JSON-object at ~50%
    (after 7,500 channels) so streaming clients fail cleanly without silent EOF.
    """
    header = (
        f'{{"js":{{"total_items":{SCALE_CHANNEL_COUNT},'
        f'"max_page_items":{SCALE_CHANNEL_COUNT},"data":['
    )
    yield header.encode("utf-8")

    cutoff = SCALE_CHANNEL_COUNT // 2 if truncate_midway else SCALE_CHANNEL_COUNT
    buf: list[str] = []

    for idx in range(cutoff):
        prefix = "" if idx == 0 else ","
        buf.append(prefix + json.dumps(build_scale_channel(idx), separators=(",", ":")))
        if len(buf) >= chunk_size:
            yield "".join(buf).encode("utf-8")
            buf.clear()

    if buf:
        yield "".join(buf).encode("utf-8")
        buf.clear()

    if truncate_midway:
        # Emit half of the next channel object and stop abruptly without closing ]}
        partial_obj = json.dumps(build_scale_channel(cutoff), separators=(",", ":"))
        cut_pos = max(8, len(partial_obj) // 2)
        yield ("," + partial_obj[:cut_pos]).encode("utf-8")
        return

    yield b']},"text":""}'


def get_scale_channels_page(
    *,
    genre: str = "*",
    page: int = 1,
    per_page: int = 14,
    sortby: str = "number",
    search: str = "",
) -> dict[str, Any]:
    """Return a single page of Live TV channels (O(1) memory, genre-scoped)."""
    safe_page = max(1, page)
    norm_genre = (genre or "*").strip()
    if norm_genre in ("", "*", "all"):
        start_idx = 0
        end_idx = SCALE_CHANNEL_COUNT
    elif norm_genre.isdigit() and 1 <= int(norm_genre) <= SCALE_GENRE_COUNT:
        g_idx = int(norm_genre) - 1
        start_idx = g_idx * SCALE_CHANNELS_PER_GENRE
        end_idx = start_idx + SCALE_CHANNELS_PER_GENRE
    else:
        return {
            "total_items": 0,
            "max_page_items": per_page,
            "selected_item": 0,
            "cur_page": safe_page,
            "data": [],
        }

    q = (search or "").strip().lower()
    if not q:
        total = end_idx - start_idx
        slice_start = start_idx + (safe_page - 1) * per_page
        slice_end = min(end_idx, slice_start + per_page)
        if sortby == "name" and total <= SCALE_CHANNELS_PER_GENRE:
            all_genre = [build_scale_channel(i) for i in range(start_idx, end_idx)]
            all_genre.sort(key=lambda c: str(c["name"]).lower())
            p_start = (safe_page - 1) * per_page
            data = all_genre[p_start : p_start + per_page]
        else:
            data = (
                [build_scale_channel(i) for i in range(slice_start, slice_end)]
                if slice_start < end_idx
                else []
            )
        return {
            "total_items": total,
            "max_page_items": per_page,
            "selected_item": 0,
            "cur_page": safe_page,
            "data": data,
        }

    # Filtered search within the genre range (streaming count + single page materialization).
    page_start = (safe_page - 1) * per_page
    page_end = page_start + per_page
    matched = 0
    page_items: list[dict[str, Any]] = []
    for idx in range(start_idx, end_idx):
        ch = build_scale_channel(idx)
        if q in ch["name"].lower() or q == ch["number"] or q == ch["id"]:
            if page_start <= matched < page_end:
                page_items.append(ch)
            matched += 1
    return {
        "total_items": matched,
        "max_page_items": per_page,
        "selected_item": 0,
        "cur_page": safe_page,
        "data": page_items,
    }


# ---------------------------------------------------------------------------
# 40 VOD Categories & 60,000 Deterministic Movies (+ Fast Remote Search)
# ---------------------------------------------------------------------------


def get_scale_vod_categories() -> list[dict[str, Any]]:
    cats: list[dict[str, Any]] = [
        {"id": "*", "title": "All", "alias": "all", "censored": "0"}
    ]
    for idx, title in enumerate(_VOD_CATEGORY_TITLES, start=1):
        cats.append(
            {
                "id": str(idx),
                "title": title,
                "alias": _slugify(title),
                "censored": "0",
            }
        )
    return cats


def _movie_title_components(index: int) -> tuple[int, int, int]:
    """Bijective mapping 0..59999 -> (adj_idx, noun_idx, sub_idx) guaranteeing 60k unique titles."""
    # gcd(7919, 60000) == 1 so every index yields a unique triple.
    perm = (index * 7919 + 104729) % SCALE_MOVIE_COUNT
    adj_i = perm % len(_MOVIE_ADJECTIVES)
    noun_i = (perm // len(_MOVIE_ADJECTIVES)) % len(_MOVIE_NOUNS)
    sub_i = (perm // (len(_MOVIE_ADJECTIVES) * len(_MOVIE_NOUNS))) % len(_MOVIE_SUBTITLES)
    return adj_i, noun_i, sub_i


def _movie_title_for_index(index: int) -> str:
    adj_i, noun_i, sub_i = _movie_title_components(index)
    adj = _MOVIE_ADJECTIVES[adj_i]
    noun = _MOVIE_NOUNS[noun_i]
    sub = _MOVIE_SUBTITLES[sub_i]
    return f"{adj} {noun}: {sub}" if sub else f"{adj} {noun}"


def build_scale_movie(index: int, *, vod_is_series_mode: bool = False) -> dict[str, Any]:
    """Deterministically build 1 of 60,000 VOD movies for 0 <= index < 60000."""
    movie_num = index + 1
    movie_id = str(SCALE_MOVIE_ID_OFFSET + movie_num)
    cat_num = (index // SCALE_MOVIES_PER_CATEGORY) + 1
    cat_title = _VOD_CATEGORY_TITLES[cat_num - 1]

    title = _movie_title_for_index(index)
    year = 1985 + ((index * 13 + cat_num) % 42)  # 1985..2026
    runtime = 82 + ((index * 7) % 85)  # 82..166 min
    rating = round(5.5 + ((index * 17) % 41) * 0.1, 1)  # 5.5..9.5
    director = _DIRECTORS[index % len(_DIRECTORS)]
    stream = PUBLIC_HLS_STREAMS[index % len(PUBLIC_HLS_STREAMS)]
    added_ts = _BASE_ADDED_TS - index * 600

    record: dict[str, Any] = {
        "id": movie_id,
        "name": title,
        "o_name": title,
        "description": (
            f"{title} ({year}) — A gripping {cat_title.lower()} feature directed by {director}."
        ),
        "pic": f"/mock/artwork/poster/{movie_id}.svg",
        "screenshot_uri": f"/mock/artwork/poster/{movie_id}.svg",
        "backdrop": f"/mock/artwork/backdrop/{movie_id}.svg",
        "year": str(year),
        "time": str(runtime),
        "rating_imdb": f"{rating:.1f}",
        "rating_kinopoisk": f"{rating:.1f}",
        "genres_str": cat_title,
        "genres": [cat_title],
        "director": director,
        "actors": "Alex Mercer, Maya Lin, Julian Cole, Nadia Rostova",
        "category_id": str(cat_num),
        "cmd": f"ffmpeg {stream}",
        "added": _format_ts(added_ts),
        "added_ts": added_ts,
        "hd": 1,
        "is_series": 0,
    }

    if vod_is_series_mode and index % 6 == 0:
        record["is_series"] = 1
        record["series"] = [1, 2, 3, 4, 5, 6]

    return record


def get_scale_movies_page(
    *,
    category: str = "*",
    page: int = 1,
    per_page: int = 14,
    sortby: str = "added",
    search: str = "",
    vod_is_series_mode: bool = False,
) -> dict[str, Any]:
    """Return a single paginated slice of the 60,000-movie catalog with fast search."""
    safe_page = max(1, page)
    norm_cat = (category or "*").strip()
    if norm_cat in ("", "*", "all"):
        start_idx = 0
        end_idx = SCALE_MOVIE_COUNT
    elif norm_cat.isdigit() and 1 <= int(norm_cat) <= SCALE_VOD_CATEGORY_COUNT:
        c_idx = int(norm_cat) - 1
        start_idx = c_idx * SCALE_MOVIES_PER_CATEGORY
        end_idx = start_idx + SCALE_MOVIES_PER_CATEGORY
    else:
        return {
            "total_items": 0,
            "max_page_items": per_page,
            "selected_item": 0,
            "cur_page": safe_page,
            "data": [],
        }

    q = (search or "").strip().lower()
    if not q:
        total = end_idx - start_idx
        slice_start = start_idx + (safe_page - 1) * per_page
        slice_end = min(end_idx, slice_start + per_page)
        data = (
            [
                build_scale_movie(i, vod_is_series_mode=vod_is_series_mode)
                for i in range(slice_start, slice_end)
            ]
            if slice_start < end_idx
            else []
        )
        return {
            "total_items": total,
            "max_page_items": per_page,
            "selected_item": 0,
            "cur_page": safe_page,
            "data": data,
        }

    # Fast deterministic search across up to 60,000 movie titles without RAM bloat.
    page_start = (safe_page - 1) * per_page
    page_end = page_start + per_page
    matched = 0
    matched_indices: list[int] = []

    n_adj = len(_MOVIE_ADJECTIVES)
    n_noun = len(_MOVIE_NOUNS)
    n_sub = len(_MOVIE_SUBTITLES)
    adj_noun = n_adj * n_noun
    is_single_token = (" " not in q) and (":" not in q)

    if is_single_token:
        adj_hits = tuple(q in w for w in _MOVIE_ADJ_L)
        noun_hits = tuple(q in w for w in _MOVIE_NOUN_L)
        sub_hits = tuple(bool(w) and (q in w) for w in _MOVIE_SUB_L)
        exact_id_idx: int | None = None
        if q.isdigit():
            cand = int(q) - SCALE_MOVIE_ID_OFFSET - 1
            if start_idx <= cand < end_idx:
                exact_id_idx = cand

        for idx in range(start_idx, end_idx):
            perm = (idx * 7919 + 104729) % SCALE_MOVIE_COUNT
            if (
                adj_hits[perm % n_adj]
                or noun_hits[(perm // n_adj) % n_noun]
                or sub_hits[(perm // adj_noun) % n_sub]
                or idx == exact_id_idx
            ):
                if page_start <= matched < page_end:
                    matched_indices.append(idx)
                matched += 1
    else:
        for idx in range(start_idx, end_idx):
            perm = (idx * 7919 + 104729) % SCALE_MOVIE_COUNT
            a = _MOVIE_ADJ_L[perm % n_adj]
            n = _MOVIE_NOUN_L[(perm // n_adj) % n_noun]
            s = _MOVIE_SUB_L[(perm // adj_noun) % n_sub]
            title_l = f"{a} {n}: {s}" if s else f"{a} {n}"
            if q in title_l:
                if page_start <= matched < page_end:
                    matched_indices.append(idx)
                matched += 1

    return {
        "total_items": matched,
        "max_page_items": per_page,
        "selected_item": 0,
        "cur_page": safe_page,
        "data": [
            build_scale_movie(i, vod_is_series_mode=vod_is_series_mode)
            for i in matched_indices
        ],
    }


# ---------------------------------------------------------------------------
# 25 Series Categories, 10,000 Series, On-Demand Seasons & Episodes
# ---------------------------------------------------------------------------


def get_scale_series_categories() -> list[dict[str, Any]]:
    cats: list[dict[str, Any]] = [
        {"id": "*", "title": "All", "alias": "all", "censored": "0"}
    ]
    for idx, title in enumerate(_SERIES_CATEGORY_TITLES, start=1):
        cats.append(
            {
                "id": str(idx),
                "title": title,
                "alias": _slugify(title),
                "censored": "0",
            }
        )
    return cats


def _series_title_components(index: int) -> tuple[int, int, int]:
    """Bijective mapping 0..9999 -> (prefix_idx, theme_idx, suffix_idx) for 10k unique series."""
    # gcd(3571, 10000) == 1 so every index yields a unique triple.
    perm = (index * 3571 + 4999) % SCALE_SERIES_COUNT
    pref_i = perm % len(_SERIES_PREFIXES)
    theme_i = (perm // len(_SERIES_PREFIXES)) % len(_SERIES_THEMES)
    suf_i = (perm // (len(_SERIES_PREFIXES) * len(_SERIES_THEMES))) % len(_SERIES_SUFFIXES)
    return pref_i, theme_i, suf_i


def _series_title_for_index(index: int) -> str:
    pref_i, theme_i, suf_i = _series_title_components(index)
    pref = _SERIES_PREFIXES[pref_i]
    theme = _SERIES_THEMES[theme_i]
    suf = _SERIES_SUFFIXES[suf_i]
    return f"{pref} {theme}: {suf}" if suf else f"{pref} {theme}"


def build_scale_series(index: int) -> dict[str, Any]:
    """Deterministically build 1 of 10,000 Series items for 0 <= index < 10000."""
    series_num = index + 1
    series_id = str(SCALE_SERIES_ID_OFFSET + series_num)
    cat_num = (index // SCALE_SERIES_PER_CATEGORY) + 1
    cat_title = _SERIES_CATEGORY_TITLES[cat_num - 1]

    title = _series_title_for_index(index)
    year = 2000 + ((index * 11 + cat_num) % 27)  # 2000..2026
    rating = round(6.2 + ((index * 19) % 34) * 0.1, 1)  # 6.2..9.5
    director = _DIRECTORS[index % len(_DIRECTORS)]
    stream = PUBLIC_HLS_STREAMS[index % len(PUBLIC_HLS_STREAMS)]
    added_ts = _BASE_ADDED_TS - index * 1800

    return {
        "id": series_id,
        "name": title,
        "o_name": title,
        "description": (
            f"{title} ({year}) — Acclaimed {cat_title.lower()} series created by {director}."
        ),
        "pic": f"/mock/artwork/poster/{series_id}.svg",
        "screenshot_uri": f"/mock/artwork/poster/{series_id}.svg",
        "backdrop": f"/mock/artwork/backdrop/{series_id}.svg",
        "year": str(year),
        "time": "50",
        "rating_imdb": f"{rating:.1f}",
        "rating_kinopoisk": f"{rating:.1f}",
        "genres_str": cat_title,
        "genres": [cat_title],
        "director": director,
        "actors": "Elena Vance, Jonas Reed, Clara Chen, Omar Haddad",
        "category_id": str(cat_num),
        "cmd": f"ffmpeg {stream}",
        "added": _format_ts(added_ts),
        "added_ts": added_ts,
        "hd": 1,
        "is_series": 1,
    }


def get_scale_series_page(
    *,
    category: str = "*",
    page: int = 1,
    per_page: int = 14,
    sortby: str = "added",
    search: str = "",
) -> dict[str, Any]:
    """Return a single paginated slice of the 10,000-series catalog."""
    safe_page = max(1, page)
    norm_cat = (category or "*").strip()
    if norm_cat in ("", "*", "all"):
        start_idx = 0
        end_idx = SCALE_SERIES_COUNT
    elif norm_cat.isdigit() and 1 <= int(norm_cat) <= SCALE_SERIES_CATEGORY_COUNT:
        c_idx = int(norm_cat) - 1
        start_idx = c_idx * SCALE_SERIES_PER_CATEGORY
        end_idx = start_idx + SCALE_SERIES_PER_CATEGORY
    else:
        return {
            "total_items": 0,
            "max_page_items": per_page,
            "selected_item": 0,
            "cur_page": safe_page,
            "data": [],
        }

    q = (search or "").strip().lower()
    if not q:
        total = end_idx - start_idx
        slice_start = start_idx + (safe_page - 1) * per_page
        slice_end = min(end_idx, slice_start + per_page)
        data = (
            [build_scale_series(i) for i in range(slice_start, slice_end)]
            if slice_start < end_idx
            else []
        )
        return {
            "total_items": total,
            "max_page_items": per_page,
            "selected_item": 0,
            "cur_page": safe_page,
            "data": data,
        }

    page_start = (safe_page - 1) * per_page
    page_end = page_start + per_page
    matched = 0
    matched_indices: list[int] = []

    n_pref = len(_SERIES_PREFIXES)
    n_theme = len(_SERIES_THEMES)
    n_suf = len(_SERIES_SUFFIXES)
    pref_theme = n_pref * n_theme
    is_single_token = (" " not in q) and (":" not in q)

    if is_single_token:
        pref_hits = tuple(q in w for w in _SERIES_PREFIX_L)
        theme_hits = tuple(q in w for w in _SERIES_THEME_L)
        suf_hits = tuple(bool(w) and (q in w) for w in _SERIES_SUFFIX_L)
        exact_id_idx: int | None = None
        if q.isdigit():
            cand = int(q) - SCALE_SERIES_ID_OFFSET - 1
            if start_idx <= cand < end_idx:
                exact_id_idx = cand

        for idx in range(start_idx, end_idx):
            perm = (idx * 3571 + 4999) % SCALE_SERIES_COUNT
            if (
                pref_hits[perm % n_pref]
                or theme_hits[(perm // n_pref) % n_theme]
                or suf_hits[(perm // pref_theme) % n_suf]
                or idx == exact_id_idx
            ):
                if page_start <= matched < page_end:
                    matched_indices.append(idx)
                matched += 1
    else:
        for idx in range(start_idx, end_idx):
            perm = (idx * 3571 + 4999) % SCALE_SERIES_COUNT
            p = _SERIES_PREFIX_L[perm % n_pref]
            t = _SERIES_THEME_L[(perm // n_pref) % n_theme]
            s = _SERIES_SUFFIX_L[(perm // pref_theme) % n_suf]
            title_l = f"{p} {t}: {s}" if s else f"{p} {t}"
            if q in title_l:
                if page_start <= matched < page_end:
                    matched_indices.append(idx)
                matched += 1

    return {
        "total_items": matched,
        "max_page_items": per_page,
        "selected_item": 0,
        "cur_page": safe_page,
        "data": [build_scale_series(i) for i in matched_indices],
    }


def _resolve_series_seed_and_title(movie_id: str) -> tuple[int, str] | None:
    """Resolve deterministic seed and display title for a scale series or VOD-series ID."""
    raw = (movie_id or "").strip()
    if not raw.isdigit():
        return None
    num = int(raw)
    if SCALE_SERIES_ID_OFFSET < num <= SCALE_SERIES_ID_OFFSET + SCALE_SERIES_COUNT:
        idx = num - SCALE_SERIES_ID_OFFSET - 1
        return idx, _series_title_for_index(idx)
    if SCALE_MOVIE_ID_OFFSET < num <= SCALE_MOVIE_ID_OFFSET + SCALE_MOVIE_COUNT:
        idx = num - SCALE_MOVIE_ID_OFFSET - 1
        return idx, _movie_title_for_index(idx)
    return None


def get_scale_series_seasons(
    movie_id: str,
    *,
    page: int = 1,
    per_page: int = 20,
    vod_is_series_mode: bool = False,
) -> dict[str, Any]:
    """Generate deterministic seasons on demand for any scale movie_id."""
    safe_page = max(1, page)
    resolved = _resolve_series_seed_and_title(movie_id)
    if resolved is None:
        return {
            "total_items": 0,
            "max_page_items": per_page,
            "selected_item": 0,
            "cur_page": safe_page,
            "data": [],
        }
    seed, title = resolved
    season_count = 2 + (seed % 4)  # 2..5 seasons
    seasons: list[dict[str, Any]] = []
    for s_num in range(1, season_count + 1):
        ep_count = 6 if vod_is_series_mode else (6 + ((seed + s_num) % 5))  # 6..10 episodes
        stream = PUBLIC_HLS_STREAMS[(seed + s_num) % len(PUBLIC_HLS_STREAMS)]
        seasons.append(
            {
                "id": f"{movie_id}_s{s_num}",
                "video_id": str(movie_id),
                "name": f"Season {s_num}",
                "season_number": s_num,
                "episode_count": ep_count,
                "series": list(range(1, ep_count + 1)),
                "cmd": f"ffmpeg {stream}",
                "description": f"Season {s_num} of {title}.",
                "is_season": 1,
            }
        )

    start = (safe_page - 1) * per_page
    return {
        "total_items": len(seasons),
        "max_page_items": per_page,
        "selected_item": 0,
        "cur_page": safe_page,
        "data": seasons[start : start + per_page],
    }


def get_scale_season_episodes(
    movie_id: str,
    season_id: str,
    *,
    page: int = 1,
    per_page: int = 20,
    vod_is_series_mode: bool = False,
) -> dict[str, Any]:
    """Generate deterministic episodes on demand for any scale (movie_id, season_id)."""
    safe_page = max(1, page)
    resolved = _resolve_series_seed_and_title(movie_id)
    if resolved is None:
        return {
            "total_items": 0,
            "max_page_items": per_page,
            "selected_item": 0,
            "cur_page": safe_page,
            "data": [],
        }
    seed, title = resolved
    season_count = 2 + (seed % 4)
    match = _SEASON_NUM_RE.search((season_id or "").strip())
    season_num = int(match.group(1)) if match else 1
    if season_num < 1 or season_num > season_count:
        return {
            "total_items": 0,
            "max_page_items": per_page,
            "selected_item": 0,
            "cur_page": safe_page,
            "data": [],
        }

    ep_count = 6 if vod_is_series_mode else (6 + ((seed + season_num) % 5))
    episodes: list[dict[str, Any]] = []
    for ep_num in range(1, ep_count + 1):
        ep_id = f"{movie_id}_s{season_num}_e{ep_num}"
        ep_title = _EPISODE_TITLES[(seed + season_num + ep_num - 1) % len(_EPISODE_TITLES)]
        ep_dur = 42 + ((seed + season_num * 3 + ep_num * 5) % 24)
        ep_stream = PUBLIC_HLS_STREAMS[(seed + season_num + ep_num) % len(PUBLIC_HLS_STREAMS)]
        episodes.append(
            {
                "id": ep_id,
                "series_id": str(movie_id),
                "season_id": str(season_id),
                "season_number": season_num,
                "episode_number": ep_num,
                "series_number": ep_num,
                "name": f"Episode {ep_num}: {ep_title}",
                "description": f"{title} — Season {season_num}, Episode {ep_num}: {ep_title}.",
                "time": str(ep_dur),
                "duration": ep_dur,
                "cmd": f"ffmpeg {ep_stream}",
                "screenshot_uri": f"/mock/artwork/still/{ep_id}.svg",
                "still_url": f"/mock/artwork/still/{ep_id}.svg",
                "is_episode": 1,
            }
        )

    start = (safe_page - 1) * per_page
    return {
        "total_items": len(episodes),
        "max_page_items": per_page,
        "selected_item": 0,
        "cur_page": safe_page,
        "data": episodes[start : start + per_page],
    }


# ---------------------------------------------------------------------------
# Scale EPG & Huge (>5 MB) EPG Chaos Stream Generator
# ---------------------------------------------------------------------------


def _generate_epg_entries_for_id(
    ch_id: str,
    genre_bucket: str,
    window_start: int,
    window_end: int,
) -> list[dict[str, Any]]:
    shows = _EPG_SHOWS_BY_GENRE.get(genre_bucket, _EPG_SHOWS_BY_GENRE["3"])
    ch_seed = int(ch_id) if ch_id.isdigit() else sum(ord(c) for c in ch_id)
    first_day = (window_start // 86400) * 86400 - 86400
    last_day = (window_end // 86400) * 86400 + 86400

    programs: list[dict[str, Any]] = []
    day_ts = first_day
    while day_ts <= last_day:
        cursor = day_ts
        day_end = day_ts + 86400
        day_num = day_ts // 86400
        slot_idx = 0
        while cursor < day_end:
            show_idx = (ch_seed * 3 + day_num * 5 + slot_idx) % len(shows)
            title, duration_min, descr, category = shows[show_idx]
            stop_ts = min(cursor + duration_min * 60, day_end)
            if stop_ts > window_start and cursor < window_end:
                programs.append(
                    {
                        "id": f"epg_{ch_id}_{cursor}",
                        "ch_id": ch_id,
                        "time": _format_ts(cursor),
                        "time_to": _format_ts(stop_ts),
                        "duration": stop_ts - cursor,
                        "name": title,
                        "descr": descr,
                        "start_timestamp": cursor,
                        "stop_timestamp": stop_ts,
                        "category": category,
                        "mark_memo": 0,
                        "mark_archive": 1,
                    }
                )
            cursor = stop_ts
            slot_idx += 1
        day_ts += 86400
    return programs


def get_scale_short_epg(
    channel_id: str,
    *,
    size: int = 10,
    now_ts: int | None = None,
) -> list[dict[str, Any]]:
    raw = (channel_id or "").strip()
    if not raw.isdigit():
        return []
    num = int(raw)
    if not (SCALE_CHANNEL_ID_OFFSET < num <= SCALE_CHANNEL_ID_OFFSET + SCALE_CHANNEL_COUNT):
        return []
    idx = num - SCALE_CHANNEL_ID_OFFSET - 1
    genre_bucket = str(((idx // SCALE_CHANNELS_PER_GENRE) % 6) + 1)
    now = int(now_ts if now_ts is not None else time.time())
    programs = _generate_epg_entries_for_id(raw, genre_bucket, now - 1800, now + 18 * 3600)
    upcoming = [p for p in programs if p["stop_timestamp"] > now]
    return upcoming[: max(1, int(size or 10))]


def generate_scale_epg_map(
    *,
    period: int = 6,
    now_ts: int | None = None,
    channel_limit: int = 50,
) -> dict[str, list[dict[str, Any]]]:
    now = int(now_ts if now_ts is not None else time.time())
    lookahead_hours = max(12, int(period or 6))
    window_start = now - 2 * 3600
    window_end = now + lookahead_hours * 3600
    epg_map: dict[str, list[dict[str, Any]]] = {}
    for idx in range(min(channel_limit, SCALE_CHANNEL_COUNT)):
        ch_id = str(SCALE_CHANNEL_ID_OFFSET + idx + 1)
        genre_bucket = str(((idx // SCALE_CHANNELS_PER_GENRE) % 6) + 1)
        epg_map[ch_id] = _generate_epg_entries_for_id(
            ch_id, genre_bucket, window_start, window_end
        )
    return epg_map


def iter_huge_epg_json(
    *,
    target_bytes: int = 5_500_000,
    now_ts: int | None = None,
) -> Iterator[bytes]:
    """Stream a valid >5 MB Stalker get_epg_info JSON payload to exercise 4 MB client guards."""
    now = int(now_ts if now_ts is not None else time.time())
    base_slot = (now // 1800) * 1800
    header = b'{"js":{"data":{'
    yield header
    emitted = len(header)

    # Pre-encode a realistic 24-slot block per channel (~6.5 KB per channel -> ~860 channels > 5.5 MB).
    pad_descr = (
        "Extended HD broadcast coverage featuring live studio commentary, "
        "multi-camera replays, schedule metadata, and interactive viewer guide highlights."
    )
    ch_idx = 0
    buf: list[str] = []
    while emitted < target_bytes:
        ch_id = str(SCALE_CHANNEL_ID_OFFSET + ch_idx + 1)
        entries: list[dict[str, Any]] = []
        for slot in range(24):
            start_ts = base_slot + slot * 1800
            stop_ts = start_ts + 1800
            entries.append(
                {
                    "id": f"epg_{ch_id}_{start_ts}",
                    "ch_id": ch_id,
                    "time": _format_ts(start_ts),
                    "time_to": _format_ts(stop_ts),
                    "duration": 1800,
                    "name": f"Channel {ch_idx + 1} Program Slot {slot + 1}",
                    "descr": pad_descr,
                    "start_timestamp": start_ts,
                    "stop_timestamp": stop_ts,
                    "category": "Live",
                    "mark_memo": 0,
                    "mark_archive": 1,
                }
            )
        prefix = "" if ch_idx == 0 else ","
        fragment = f'{prefix}"{ch_id}":' + json.dumps(entries, separators=(",", ":"))
        buf.append(fragment)
        emitted += len(fragment)
        ch_idx += 1
        if len(buf) >= 16:
            yield "".join(buf).encode("utf-8")
            buf.clear()

    if buf:
        yield "".join(buf).encode("utf-8")
        buf.clear()

    yield b'}},"text":""}'


# ---------------------------------------------------------------------------
# Scale Artwork Metadata Lookup (Zero RAM Bloat)
# ---------------------------------------------------------------------------


def lookup_scale_artwork_meta(item_id: str) -> dict[str, Any] | None:
    """Resolve artwork metadata for any scale-mode channel, movie, series, or episode ID."""
    key = (item_id or "").strip()

    ep_match = _EPISODE_ID_RE.match(key)
    if ep_match:
        series_id, s_str, e_str = ep_match.groups()
        resolved = _resolve_series_seed_and_title(series_id)
        if resolved is not None:
            seed, series_title = resolved
            s_num, e_num = int(s_str), int(e_str)
            ep_title = _EPISODE_TITLES[(seed + s_num + e_num - 1) % len(_EPISODE_TITLES)]
            return {
                "kind": "episode",
                "title": f"Episode {e_num}: {ep_title}",
                "subtitle": f"{series_title} • S{s_num:02d}E{e_num:02d}",
                "year": str(2000 + (seed % 27)),
                "genre": f"S{s_num} E{e_num}",
                "rating": "8.4",
                "extra": f"{42 + ((seed + e_num) % 24)}m",
                "palette": _PALETTES[seed % len(_PALETTES)],
                "badge": "EPISODE",
            }
        return None

    if not key.isdigit():
        return None

    num = int(key)
    if SCALE_CHANNEL_ID_OFFSET < num <= SCALE_CHANNEL_ID_OFFSET + SCALE_CHANNEL_COUNT:
        idx = num - SCALE_CHANNEL_ID_OFFSET - 1
        ch = build_scale_channel(idx)
        genre_title, _, _ = _genre_info(int(ch["tv_genre_id"]))
        return {
            "kind": "channel",
            "title": ch["name"],
            "subtitle": f"CH {ch['number']} • {genre_title}",
            "year": "LIVE",
            "genre": genre_title,
            "rating": "HD" if ch["hd"] else "SD",
            "extra": f"CH {ch['number']}",
            "palette": _PALETTES[idx % len(_PALETTES)],
            "badge": f"CH{ch['number']}"[:6],
        }

    if SCALE_MOVIE_ID_OFFSET < num <= SCALE_MOVIE_ID_OFFSET + SCALE_MOVIE_COUNT:
        idx = num - SCALE_MOVIE_ID_OFFSET - 1
        m = build_scale_movie(idx)
        mins_total = int(m["time"])
        hours, mins = divmod(mins_total, 60)
        return {
            "kind": "movie",
            "title": m["name"],
            "subtitle": f"Directed by {m['director']}",
            "year": m["year"],
            "genre": m["genres"][0],
            "rating": m["rating_imdb"],
            "extra": f"{hours}h {mins}m" if hours else f"{mins}m",
            "palette": _PALETTES[idx % len(_PALETTES)],
            "badge": "4K ULTRA HD",
        }

    if SCALE_SERIES_ID_OFFSET < num <= SCALE_SERIES_ID_OFFSET + SCALE_SERIES_COUNT:
        idx = num - SCALE_SERIES_ID_OFFSET - 1
        s = build_scale_series(idx)
        season_count = 2 + (idx % 4)
        return {
            "kind": "series",
            "title": s["name"],
            "subtitle": f"Created by {s['director']}",
            "year": s["year"],
            "genre": s["genres"][0],
            "rating": s["rating_imdb"],
            "extra": f"{season_count} Seasons",
            "palette": _PALETTES[idx % len(_PALETTES)],
            "badge": "SERIES",
        }

    return None
