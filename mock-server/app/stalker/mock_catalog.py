from __future__ import annotations

import time
from datetime import datetime, timezone
from typing import Any

# Reliable, DRM-free public adaptive HLS test streams (ExoPlayer / hls.js / Apple / Mux / Unified).
STREAM_MUX_BBB = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
STREAM_APPLE_FMP4 = (
    "https://devstreaming-cdn.apple.com/videos/streaming/examples/"
    "img_bipbop_adv_example_fmp4/master.m3u8"
)
STREAM_APPLE_16X9 = (
    "https://devstreaming-cdn.apple.com/videos/streaming/examples/"
    "bipbop_16x9/bipbop_16x9_variant.m3u8"
)
STREAM_TEARS_OF_STEEL = (
    "https://demo.unified-streaming.com/k8s/features/stable/video/"
    "tears-of-steel/tears-of-steel.ism/.m3u8"
)
# Akamai's legacy bitdash sintel endpoint now returns 403; reuse Apple's 200 OK 16:9 HLS variant.
STREAM_SINTEL = STREAM_APPLE_16X9

PUBLIC_HLS_STREAMS = [
    STREAM_MUX_BBB,
    STREAM_TEARS_OF_STEEL,
    STREAM_SINTEL,
    STREAM_APPLE_FMP4,
    STREAM_APPLE_16X9,
]

# ---------------------------------------------------------------------------
# Live TV Categories & Channels
# ---------------------------------------------------------------------------

LIVE_GENRES: list[dict[str, Any]] = [
    {"id": "*", "title": "All", "alias": "all", "number": 0, "censored": 0},
    {"id": "1", "title": "Sports", "alias": "sports", "number": 1, "censored": 0},
    {"id": "2", "title": "News", "alias": "news", "number": 2, "censored": 0},
    {
        "id": "3",
        "title": "Movies & Entertainment",
        "alias": "movies_entertainment",
        "number": 3,
        "censored": 0,
    },
    {"id": "4", "title": "Kids", "alias": "kids", "number": 4, "censored": 0},
    {"id": "5", "title": "Documentaries", "alias": "documentaries", "number": 5, "censored": 0},
    {"id": "6", "title": "International", "alias": "international", "number": 6, "censored": 0},
]

_CHANNEL_SPECS: list[dict[str, Any]] = [
    {
        "id": "101",
        "number": "101",
        "name": "Apex Sports 1 HD",
        "tv_genre_id": "1",
        "hd": 1,
        "stream": STREAM_MUX_BBB,
        "palette": ("#0A192F", "#1B4332", "#10B981"),
        "badge": "AS1",
    },
    {
        "id": "102",
        "number": "102",
        "name": "Apex Sports 2 UHD",
        "tv_genre_id": "1",
        "hd": 1,
        "stream": STREAM_TEARS_OF_STEEL,
        "palette": ("#111827", "#065F46", "#34D399"),
        "badge": "AS2",
    },
    {
        "id": "103",
        "number": "103",
        "name": "Premier Matchday Live",
        "tv_genre_id": "1",
        "hd": 1,
        "stream": STREAM_APPLE_FMP4,
        "palette": ("#1E1B4B", "#312E81", "#818CF8"),
        "badge": "PML",
    },
    {
        "id": "201",
        "number": "201",
        "name": "Global News 24",
        "tv_genre_id": "2",
        "hd": 1,
        "stream": STREAM_APPLE_16X9,
        "palette": ("#18181B", "#7F1D1D", "#EF4444"),
        "badge": "GN24",
    },
    {
        "id": "202",
        "number": "202",
        "name": "Financial Pulse TV",
        "tv_genre_id": "2",
        "hd": 1,
        "stream": STREAM_APPLE_FMP4,
        "palette": ("#0F172A", "#1E3A8A", "#38BDF8"),
        "badge": "FPTV",
    },
    {
        "id": "203",
        "number": "203",
        "name": "Metro Headlines Live",
        "tv_genre_id": "2",
        "hd": 0,
        "stream": STREAM_MUX_BBB,
        "palette": ("#1F2937", "#374151", "#F59E0B"),
        "badge": "MHL",
    },
    {
        "id": "301",
        "number": "301",
        "name": "Cinema Premieres HD",
        "tv_genre_id": "3",
        "hd": 1,
        "stream": STREAM_TEARS_OF_STEEL,
        "palette": ("#18090C", "#7F1D1D", "#E50914"),
        "badge": "CPX",
    },
    {
        "id": "302",
        "number": "302",
        "name": "Action Box Office",
        "tv_genre_id": "3",
        "hd": 1,
        "stream": STREAM_SINTEL,
        "palette": ("#1C1917", "#7C2D12", "#F97316"),
        "badge": "ABO",
    },
    {
        "id": "303",
        "number": "303",
        "name": "Prestige Drama Network",
        "tv_genre_id": "3",
        "hd": 1,
        "stream": STREAM_MUX_BBB,
        "palette": ("#1E1B4B", "#581C87", "#C084FC"),
        "badge": "PDN",
    },
    {
        "id": "304",
        "number": "304",
        "name": "Comedy Stage HD",
        "tv_genre_id": "3",
        "hd": 1,
        "stream": STREAM_APPLE_16X9,
        "palette": ("#1F172A", "#831843", "#F472B6"),
        "badge": "CSH",
    },
    {
        "id": "401",
        "number": "401",
        "name": "WonderKids HD",
        "tv_genre_id": "4",
        "hd": 1,
        "stream": STREAM_MUX_BBB,
        "palette": ("#0C4A6E", "#0284C7", "#38BDF8"),
        "badge": "WK",
    },
    {
        "id": "402",
        "number": "402",
        "name": "ToonPlanet",
        "tv_genre_id": "4",
        "hd": 1,
        "stream": STREAM_SINTEL,
        "palette": ("#3B0764", "#9333EA", "#FACC15"),
        "badge": "TP",
    },
    {
        "id": "501",
        "number": "501",
        "name": "Earth & Cosmos HD",
        "tv_genre_id": "5",
        "hd": 1,
        "stream": STREAM_TEARS_OF_STEEL,
        "palette": ("#020617", "#155E75", "#22D3EE"),
        "badge": "E&C",
    },
    {
        "id": "502",
        "number": "502",
        "name": "Wild Horizons 4K",
        "tv_genre_id": "5",
        "hd": 1,
        "stream": STREAM_SINTEL,
        "palette": ("#052E16", "#166534", "#84CC16"),
        "badge": "WH4K",
    },
    {
        "id": "601",
        "number": "601",
        "name": "EuroVision World HD",
        "tv_genre_id": "6",
        "hd": 1,
        "stream": STREAM_APPLE_FMP4,
        "palette": ("#0F172A", "#1D4ED8", "#FBBF24"),
        "badge": "EVW",
    },
    {
        "id": "602",
        "number": "602",
        "name": "Asia Cinema & News",
        "tv_genre_id": "6",
        "hd": 1,
        "stream": STREAM_APPLE_16X9,
        "palette": ("#1C1917", "#991B1B", "#FB7185"),
        "badge": "ACN",
    },
]

LIVE_CHANNELS: list[dict[str, Any]] = [
    {
        "id": ch["id"],
        "name": ch["name"],
        "number": ch["number"],
        "tv_genre_id": ch["tv_genre_id"],
        "cmd": f"ffmpeg {ch['stream']}",
        "logo": f"/mock/artwork/logo/{ch['id']}.svg",
        "hd": ch["hd"],
        "epg_id": f"epg_{ch['id']}",
        "xmltv_id": f"ch.{ch['id']}.mock",
        "censored": 0,
        "status": 1,
        "archive": 1,
        "use_http_tmp_link": 1,
    }
    for ch in _CHANNEL_SPECS
]

CHANNEL_BY_ID: dict[str, dict[str, Any]] = {ch["id"]: ch for ch in LIVE_CHANNELS}
CHANNEL_META_BY_ID: dict[str, dict[str, Any]] = {ch["id"]: ch for ch in _CHANNEL_SPECS}

# ---------------------------------------------------------------------------
# Dynamic Rolling EPG Schedule Templates (24h deterministic blocks per genre)
# ---------------------------------------------------------------------------

_EPG_SHOWS_BY_GENRE: dict[str, list[tuple[str, int, str, str]]] = {
    "1": [
        ("Matchday Pre-Game Live", 30, "Tactical setups, lineups, and pitch-side interviews ahead of kickoff.", "Sports"),
        ("Champions Cup: Live Coverage", 90, "Full live match coverage with multi-angle 4K commentary and stats.", "Sports"),
        ("Post-Match Tactical Breakdown", 30, "In-depth analysis of key moments, xG trends, and manager reactions.", "Sports"),
        ("Motorsport Weekly: Qualifying", 60, "Grid battles, telemetry breakdowns, and pit-lane strategy reports.", "Sports"),
        ("Courtside Tonight", 60, "Live basketball studio show featuring highlights and playoff races.", "Sports"),
        ("Ringside Classics", 60, "Iconic championship bouts restored in high definition.", "Sports"),
        ("Global Sports Center", 30, "Round-the-clock scores, transfers, and breaking sports headlines.", "Sports"),
        ("Grand Slam Rally Highlights", 60, "Extended rally highlights and serve analytics from the tour.", "Sports"),
    ],
    "2": [
        ("World Briefing Live", 60, "Breaking international news with correspondents across five continents.", "News"),
        ("Markets Opening Bell", 30, "Live equity, bond, and currency action from global exchanges.", "Business"),
        ("Tech & AI Economy", 30, "Founders, semiconductors, and policy shaping tomorrow's economy.", "Business"),
        ("Capital Desk Report", 60, "In-depth political reporting, live press briefings, and expert panels.", "News"),
        ("Global Weather & Climate Watch", 30, "Radar tracking, aviation advisories, and extreme weather forecasts.", "News"),
        ("Prime Hour Investigation", 60, "Long-form investigative journalism on the biggest stories of the week.", "News"),
        ("Evening World Roundtable", 60, "Diplomats and analysts unpack geopolitics and trade headlines.", "News"),
        ("Overnight Headlines", 30, "Rapid-fire global news recap and morning market previews.", "News"),
    ],
    "3": [
        ("Prime Cinema Showcase", 90, "Critically acclaimed blockbuster cinema presented uncut in HD.", "Movies"),
        ("Behind the Lens: Directors", 30, "Cinematographers and directors break down iconic film sequences.", "Entertainment"),
        ("Late Night Studio Live", 60, "Celebrity interviews, stand-up comedy sets, and live musical guests.", "Entertainment"),
        ("Weekend Box Office Countdown", 30, "Trailers, critic reviews, and opening-weekend box office winners.", "Entertainment"),
        ("Prestige Drama Hour", 60, "Gripping serialized television from award-winning showrunners.", "Drama"),
        ("Action Double Feature", 90, "High-octane stunts, car chases, and classic thriller set pieces.", "Movies"),
        ("Stand-Up Spotlight", 30, "Rising comedians perform live sets from theaters around the world.", "Comedy"),
        ("Classic Cinema Restored", 90, "Timeless cinema masterpieces newly remastered in widescreen.", "Movies"),
    ],
    "4": [
        ("Starlight Explorers", 30, "Young astronauts solve puzzles across colorful alien moons.", "Kids"),
        ("Milo & the Clockwork Fox", 30, "A curious inventor builds whimsical contraptions with her best friend.", "Kids"),
        ("Junior Science Lab", 30, "Fun kitchen experiments exploring volcanoes, magnets, and rainbows.", "Education"),
        ("Dino Valley Adventures", 30, "Friendly dinosaurs team up to rescue lost hatchlings in the jungle.", "Kids"),
        ("Animated Feature Matinee", 60, "Family-friendly animated adventure full of humor and heart.", "Kids"),
        ("Super Sketch Studio", 30, "Step-by-step cartoon drawing challenges for budding artists.", "Kids"),
        ("Bedtime Cloud Tales", 30, "Gentle narrated stories and calming lullabies for winding down.", "Kids"),
        ("Ocean Squad Rescue", 30, "Submarine heroes protect coral reefs and playful sea creatures.", "Kids"),
    ],
    "5": [
        ("Deep Cosmos: Beyond the Rim", 60, "Webb telescope discoveries illuminate exoplanets and stellar nurseries.", "Science"),
        ("Secret Life of the Serengeti", 60, "Ultra-high-speed wildlife cinematography tracks seasonal migrations.", "Nature"),
        ("Megastructures Engineering", 60, "Inside the bridges, tunnels, and orbital habitats pushing physics.", "Documentary"),
        ("Ancient Empires Uncovered", 60, "LIDAR scans reveal hidden cities beneath dense rainforest canopies.", "History"),
        ("Ocean Abyss 4K", 60, "Deep-sea submersibles descend into bioluminescent hydrothermal vents.", "Nature"),
        ("Volcano Chasers", 30, "Geologists monitor active calderas to forecast eruptions.", "Science"),
        ("Arctic Frontline", 60, "Researchers spend winter aboard an icebreaker studying polar currents.", "Documentary"),
        ("Wild Peaks: Patagonia", 30, "Condors, pumas, and shifting glaciers at the southern tip of the Andes.", "Nature"),
    ],
    "6": [
        ("European Cinema Showcase", 90, "Festival favorites from Paris, Rome, Berlin, and Madrid with subtitles.", "International"),
        ("Tokyo Street Food Trails", 30, "Night-market chefs share generations-old ramen and izakaya craft.", "Culture"),
        ("World Football Magazine", 60, "Highlights and derby stories from top leagues across Europe and Asia.", "Sports"),
        ("Global Arts & Architecture", 30, "Contemporary museums, design studios, and urban renewal worldwide.", "Culture"),
        ("Seoul Cinema Night", 90, "Acclaimed Korean thrillers and dramas in crisp HD.", "International"),
        ("Mediterranean Voyages", 60, "Coastal villages, maritime history, and island kitchens.", "Travel"),
        ("World Press Review", 30, "Front pages and editorial perspectives from international newspapers.", "News"),
        ("Nordic Noir Hour", 60, "Atmospheric Scandinavian detective drama set in icy coastal towns.", "Drama"),
    ],
}


def _format_stalker_ts(ts: int) -> str:
    return datetime.fromtimestamp(ts, tz=timezone.utc).strftime("%Y-%m-%d %H:%M:%S")


def _generate_channel_epg(
    channel: dict[str, Any],
    window_start: int,
    window_end: int,
) -> list[dict[str, Any]]:
    ch_id = str(channel["id"])
    genre_id = str(channel.get("tv_genre_id", "3"))
    shows = _EPG_SHOWS_BY_GENRE.get(genre_id, _EPG_SHOWS_BY_GENRE["3"])
    ch_seed = int(ch_id) if ch_id.isdigit() else sum(ord(c) for c in ch_id)

    # Anchor schedules to UTC midnight so start/end boundaries are stable across repeated syncs.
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
            dur_sec = duration_min * 60
            stop_ts = min(cursor + dur_sec, day_end)
            actual_dur = stop_ts - cursor
            if stop_ts > window_start and cursor < window_end:
                programs.append(
                    {
                        "id": f"epg_{ch_id}_{cursor}",
                        "ch_id": ch_id,
                        "time": _format_stalker_ts(cursor),
                        "time_to": _format_stalker_ts(stop_ts),
                        "duration": actual_dur,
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


def generate_epg_map(period: int = 6, now_ts: int | None = None) -> dict[str, list[dict[str, Any]]]:
    """Generate rolling EPG for all mock channels covering [-2h, +max(12h, period)]."""
    now = int(now_ts if now_ts is not None else time.time())
    lookahead_hours = max(12, int(period or 6))
    window_start = now - 2 * 3600
    window_end = now + lookahead_hours * 3600
    return {
        ch["id"]: _generate_channel_epg(ch, window_start, window_end)
        for ch in LIVE_CHANNELS
    }


def get_short_epg_for_channel(
    channel_id: str,
    size: int = 10,
    now_ts: int | None = None,
) -> list[dict[str, Any]]:
    ch = CHANNEL_BY_ID.get(str(channel_id))
    if not ch:
        return []
    now = int(now_ts if now_ts is not None else time.time())
    programs = _generate_channel_epg(ch, now - 1800, now + 18 * 3600)
    current_and_upcoming = [p for p in programs if p["stop_timestamp"] > now]
    return current_and_upcoming[: max(1, int(size or 10))]


# ---------------------------------------------------------------------------
# VOD Movies Catalog (18 Real Iconic Movies across 6 Categories)
# ---------------------------------------------------------------------------

VOD_CATEGORIES: list[dict[str, Any]] = [
    {"id": "*", "title": "All", "alias": "all", "censored": 0},
    {"id": "1", "title": "Action", "alias": "action", "censored": 0},
    {"id": "2", "title": "Sci-Fi", "alias": "sci_fi", "censored": 0},
    {"id": "3", "title": "Thriller", "alias": "thriller", "censored": 0},
    {"id": "4", "title": "Comedy", "alias": "comedy", "censored": 0},
    {"id": "5", "title": "Drama", "alias": "drama", "censored": 0},
    {"id": "6", "title": "Documentary", "alias": "documentary", "censored": 0},
]

_MOVIE_SPECS: list[dict[str, Any]] = [
    {
        "id": "1001",
        "name": "Inception",
        "year": 2010,
        "category_id": "2",
        "rating": 8.8,
        "runtime": 148,
        "genres": ["Sci-Fi", "Action", "Thriller"],
        "director": "Christopher Nolan",
        "actors": "Leonardo DiCaprio, Joseph Gordon-Levitt, Elliot Page, Tom Hardy, Ken Watanabe",
        "overview": "A skilled thief who extracts secrets from the subconscious during the dream state is offered a chance to have his criminal history erased by planting an idea in a CEO's mind.",
        "stream": STREAM_TEARS_OF_STEEL,
        "palette": ("#0B132B", "#1C2541", "#38BDF8"),
        "days_ago": 2,
    },
    {
        "id": "1002",
        "name": "Interstellar",
        "year": 2014,
        "category_id": "2",
        "rating": 8.7,
        "runtime": 169,
        "genres": ["Sci-Fi", "Adventure", "Drama"],
        "director": "Christopher Nolan",
        "actors": "Matthew McConaughey, Anne Hathaway, Jessica Chastain, Michael Caine",
        "overview": "When Earth becomes uninhabitable in the future, a former NASA pilot leads a crew through a newly discovered wormhole in search of a new home for humanity.",
        "stream": STREAM_MUX_BBB,
        "palette": ("#030712", "#1E293B", "#F59E0B"),
        "days_ago": 4,
    },
    {
        "id": "1003",
        "name": "The Dark Knight",
        "year": 2008,
        "category_id": "1",
        "rating": 9.0,
        "runtime": 152,
        "genres": ["Action", "Crime", "Drama"],
        "director": "Christopher Nolan",
        "actors": "Christian Bale, Heath Ledger, Aaron Eckhart, Gary Oldman, Maggie Gyllenhaal",
        "overview": "Batman, Lieutenant Gordon, and District Attorney Harvey Dent dismantle Gotham's organized crime until an anarchic mastermind known as the Joker plunges the city into chaos.",
        "stream": STREAM_SINTEL,
        "palette": ("#09090B", "#1F2937", "#EF4444"),
        "days_ago": 1,
    },
    {
        "id": "1004",
        "name": "Dune",
        "year": 2021,
        "category_id": "2",
        "rating": 8.0,
        "runtime": 155,
        "genres": ["Sci-Fi", "Adventure", "Drama"],
        "director": "Denis Villeneuve",
        "actors": "Timothee Chalamet, Rebecca Ferguson, Oscar Isaac, Josh Brolin, Zendaya",
        "overview": "Paul Atreides, a gifted young man born into a great destiny, must travel to the most dangerous planet in the universe to ensure the future of his family and people.",
        "stream": STREAM_TEARS_OF_STEEL,
        "palette": ("#1C1208", "#78350F", "#F59E0B"),
        "days_ago": 3,
    },
    {
        "id": "1005",
        "name": "Blade Runner 2049",
        "year": 2017,
        "category_id": "2",
        "rating": 8.0,
        "runtime": 164,
        "genres": ["Sci-Fi", "Thriller", "Mystery"],
        "director": "Denis Villeneuve",
        "actors": "Ryan Gosling, Harrison Ford, Ana de Armas, Sylvia Hoeks, Jared Leto",
        "overview": "A young blade runner's discovery of a long-buried secret leads him to track down former blade runner Rick Deckard, who has been missing for thirty years.",
        "stream": STREAM_APPLE_FMP4,
        "palette": ("#1A0B1C", "#9A3412", "#FB923C"),
        "days_ago": 6,
    },
    {
        "id": "1006",
        "name": "Mad Max: Fury Road",
        "year": 2015,
        "category_id": "1",
        "rating": 8.1,
        "runtime": 120,
        "genres": ["Action", "Adventure", "Sci-Fi"],
        "director": "George Miller",
        "actors": "Tom Hardy, Charlize Theron, Nicholas Hoult, Hugh Keays-Byrne",
        "overview": "In a post-apocalyptic wasteland, a woman rebels against a tyrannical ruler in search of her homeland with the aid of a drifter named Max.",
        "stream": STREAM_SINTEL,
        "palette": ("#1C0F0A", "#B45309", "#F97316"),
        "days_ago": 8,
    },
    {
        "id": "1007",
        "name": "The Matrix",
        "year": 1999,
        "category_id": "2",
        "rating": 8.7,
        "runtime": 136,
        "genres": ["Sci-Fi", "Action"],
        "director": "Lana Wachowski, Lilly Wachowski",
        "actors": "Keanu Reeves, Laurence Fishburne, Carrie-Anne Moss, Hugo Weaving",
        "overview": "A computer hacker learns from mysterious rebels about the true nature of his reality and his role in the war against its machine controllers.",
        "stream": STREAM_TEARS_OF_STEEL,
        "palette": ("#031A0E", "#065F46", "#10B981"),
        "days_ago": 10,
    },
    {
        "id": "1008",
        "name": "Spider-Man: Into the Spider-Verse",
        "year": 2018,
        "category_id": "4",
        "rating": 8.4,
        "runtime": 117,
        "genres": ["Animation", "Action", "Comedy"],
        "director": "Bob Persichetti, Peter Ramsey, Rodney Rothman",
        "actors": "Shameik Moore, Jake Johnson, Hailee Steinfeld, Mahershala Ali",
        "overview": "Teen Miles Morales becomes the Spider-Man of his universe and must join five spider-powered individuals from other dimensions to stop a threat to all realities.",
        "stream": STREAM_MUX_BBB,
        "palette": ("#1E0A2E", "#BE123C", "#EC4899"),
        "days_ago": 5,
    },
    {
        "id": "1009",
        "name": "Arrival",
        "year": 2016,
        "category_id": "2",
        "rating": 7.9,
        "runtime": 116,
        "genres": ["Sci-Fi", "Drama", "Mystery"],
        "director": "Denis Villeneuve",
        "actors": "Amy Adams, Jeremy Renner, Forest Whitaker, Michael Stuhlbarg",
        "overview": "A linguist works with the military to communicate with alien lifeforms after twelve mysterious spacecraft appear around the world.",
        "stream": STREAM_APPLE_16X9,
        "palette": ("#0F172A", "#334155", "#94A3B8"),
        "days_ago": 12,
    },
    {
        "id": "1010",
        "name": "Parasite",
        "year": 2019,
        "category_id": "3",
        "rating": 8.5,
        "runtime": 132,
        "genres": ["Thriller", "Drama", "Comedy"],
        "director": "Bong Joon-ho",
        "actors": "Song Kang-ho, Lee Sun-kyun, Cho Yeo-jeong, Choi Woo-shik, Park So-dam",
        "overview": "Greed and class discrimination threaten the newly formed symbiotic relationship between the wealthy Park family and the destitute Kim clan.",
        "stream": STREAM_APPLE_FMP4,
        "palette": ("#0F1C15", "#1E3A2F", "#34D399"),
        "days_ago": 7,
    },
    {
        "id": "1011",
        "name": "John Wick",
        "year": 2014,
        "category_id": "1",
        "rating": 7.4,
        "runtime": 101,
        "genres": ["Action", "Thriller", "Crime"],
        "director": "Chad Stahelski",
        "actors": "Keanu Reeves, Michael Nyqvist, Alfie Allen, Willem Dafoe, Ian McShane",
        "overview": "An ex-hitman comes out of retirement to track down the gangsters who stole his car and took everything he had left.",
        "stream": STREAM_SINTEL,
        "palette": ("#0D071B", "#4C1D95", "#A855F7"),
        "days_ago": 9,
    },
    {
        "id": "1012",
        "name": "Oppenheimer",
        "year": 2023,
        "category_id": "5",
        "rating": 8.3,
        "runtime": 180,
        "genres": ["Drama", "History", "Biography"],
        "director": "Christopher Nolan",
        "actors": "Cillian Murphy, Emily Blunt, Matt Damon, Robert Downey Jr., Florence Pugh",
        "overview": "The story of American theoretical physicist J. Robert Oppenheimer and his pivotal role in the Manhattan Project during World War II.",
        "stream": STREAM_TEARS_OF_STEEL,
        "palette": ("#1A0A04", "#9A3412", "#F59E0B"),
        "days_ago": 1,
    },
    {
        "id": "1013",
        "name": "Sicario",
        "year": 2015,
        "category_id": "3",
        "rating": 7.7,
        "runtime": 121,
        "genres": ["Thriller", "Crime", "Action"],
        "director": "Denis Villeneuve",
        "actors": "Emily Blunt, Benicio del Toro, Josh Brolin, Victor Garber",
        "overview": "An idealistic FBI agent is enlisted by a government task force to aid in the escalating war against drug cartels along the U.S.-Mexico border.",
        "stream": STREAM_APPLE_16X9,
        "palette": ("#1C1917", "#713F12", "#EAB308"),
        "days_ago": 14,
    },
    {
        "id": "1014",
        "name": "Prisoners",
        "year": 2013,
        "category_id": "3",
        "rating": 8.2,
        "runtime": 153,
        "genres": ["Thriller", "Crime", "Drama"],
        "director": "Denis Villeneuve",
        "actors": "Hugh Jackman, Jake Gyllenhaal, Viola Davis, Paul Dano, Maria Bello",
        "overview": "When two young girls vanish in Pennsylvania, a desperate father takes matters into his own hands while a methodical detective uncovers dark secrets.",
        "stream": STREAM_MUX_BBB,
        "palette": ("#090D16", "#1E293B", "#60A5FA"),
        "days_ago": 16,
    },
    {
        "id": "1015",
        "name": "The Grand Budapest Hotel",
        "year": 2014,
        "category_id": "4",
        "rating": 8.1,
        "runtime": 99,
        "genres": ["Comedy", "Adventure", "Drama"],
        "director": "Wes Anderson",
        "actors": "Ralph Fiennes, Tony Revolori, F. Murray Abraham, Saoirse Ronan, Willem Dafoe",
        "overview": "A legendary concierge at a famous European hotel between the wars and his lobby boy become entangled in the theft of a priceless Renaissance painting.",
        "stream": STREAM_APPLE_FMP4,
        "palette": ("#2D0F23", "#9D174D", "#F472B6"),
        "days_ago": 11,
    },
    {
        "id": "1016",
        "name": "Knives Out",
        "year": 2019,
        "category_id": "4",
        "rating": 7.9,
        "runtime": 130,
        "genres": ["Comedy", "Mystery", "Crime"],
        "director": "Rian Johnson",
        "actors": "Daniel Craig, Ana de Armas, Chris Evans, Jamie Lee Curtis, Michael Shannon",
        "overview": "A sharp-witted detective investigates the mysterious death of an eccentric crime novelist surrounded by his fiercely dysfunctional family.",
        "stream": STREAM_SINTEL,
        "palette": ("#1E130C", "#7C2D12", "#FBBF24"),
        "days_ago": 13,
    },
    {
        "id": "1017",
        "name": "Whiplash",
        "year": 2014,
        "category_id": "5",
        "rating": 8.5,
        "runtime": 106,
        "genres": ["Drama", "Music"],
        "director": "Damien Chazelle",
        "actors": "Miles Teller, J.K. Simmons, Paul Reiser, Melissa Benoist",
        "overview": "A promising young jazz drummer enrolls at a cutthroat music conservatory where an uncompromising instructor pushes him to the brink of obsession.",
        "stream": STREAM_MUX_BBB,
        "palette": ("#140F05", "#854D0E", "#FACC15"),
        "days_ago": 15,
    },
    {
        "id": "1018",
        "name": "Free Solo",
        "year": 2018,
        "category_id": "6",
        "rating": 8.1,
        "runtime": 100,
        "genres": ["Documentary", "Adventure", "Sports"],
        "director": "Elizabeth Chai Vasarhelyi, Jimmy Chin",
        "actors": "Alex Honnold, Tommy Caldwell, Jimmy Chin, Sanni McCandless",
        "overview": "Follow climber Alex Honnold as he prepares to achieve his lifelong dream: scaling the 3,000-foot face of Yosemite's El Capitan without a rope.",
        "stream": STREAM_TEARS_OF_STEEL,
        "palette": ("#082F49", "#0369A1", "#38BDF8"),
        "days_ago": 18,
    },
]


def _build_movie_record(spec: dict[str, Any]) -> dict[str, Any]:
    added_ts = int(time.time()) - spec["days_ago"] * 86400
    return {
        "id": spec["id"],
        "name": spec["name"],
        "o_name": spec["name"],
        "description": spec["overview"],
        "pic": f"/mock/artwork/poster/{spec['id']}.svg",
        "screenshot_uri": f"/mock/artwork/poster/{spec['id']}.svg",
        "backdrop": f"/mock/artwork/backdrop/{spec['id']}.svg",
        "year": str(spec["year"]),
        "time": str(spec["runtime"]),
        "rating_imdb": str(spec["rating"]),
        "rating_kinopoisk": str(spec["rating"]),
        "genres_str": ", ".join(spec["genres"]),
        "genres": list(spec["genres"]),
        "director": spec["director"],
        "actors": spec["actors"],
        "category_id": spec["category_id"],
        "cmd": f"ffmpeg {spec['stream']}",
        "added": _format_stalker_ts(added_ts),
        "added_ts": added_ts,
        "hd": 1,
        "is_series": 0,
    }


VOD_MOVIES: list[dict[str, Any]] = [_build_movie_record(m) for m in _MOVIE_SPECS]
MOVIE_BY_ID: dict[str, dict[str, Any]] = {m["id"]: m for m in VOD_MOVIES}
MOVIE_META_BY_ID: dict[str, dict[str, Any]] = {m["id"]: m for m in _MOVIE_SPECS}

# ---------------------------------------------------------------------------
# TV Series Catalog (6 Iconic Series, 2-3 Seasons each, 4-5 Episodes/Season)
# ---------------------------------------------------------------------------

SERIES_CATEGORIES: list[dict[str, Any]] = [
    {"id": "*", "title": "All", "alias": "all", "censored": 0},
    {"id": "1", "title": "Drama", "alias": "drama", "censored": 0},
    {"id": "2", "title": "Sci-Fi & Mystery", "alias": "sci_fi_mystery", "censored": 0},
    {"id": "3", "title": "Crime & Thriller", "alias": "crime_thriller", "censored": 0},
    {"id": "4", "title": "Miniseries", "alias": "miniseries", "censored": 0},
]

_SERIES_SPECS: list[dict[str, Any]] = [
    {
        "id": "2001",
        "name": "Breaking Bad",
        "year": 2008,
        "category_id": "3",
        "rating": 9.5,
        "genres": ["Crime", "Drama", "Thriller"],
        "director": "Vince Gilligan",
        "actors": "Bryan Cranston, Aaron Paul, Anna Gunn, Dean Norris, Bob Odenkirk",
        "overview": "A high school chemistry teacher diagnosed with inoperable lung cancer turns to manufacturing and selling methamphetamine to secure his family's future.",
        "palette": ("#052E16", "#166534", "#84CC16"),
        "days_ago": 3,
        "seasons": [
            (
                1,
                [
                    ("Pilot", 58, "Diagnosed with terminal cancer, Walter White teams up with former student Jesse Pinkman in the New Mexico desert."),
                    ("Cat's in the Bag...", 48, "Walt and Jesse struggle to handle the chaotic aftermath of their very first cook."),
                    ("...And the Bag's in the River", 48, "Walt confronts an impossible moral dilemma in Jesse's basement while Skyler grows suspicious."),
                    ("Cancer Man", 48, "Walt shares his diagnosis with his family at a backyard barbecue as DEA heat intensifies."),
                    ("Crazy Handful of Nothin'", 48, "Walt adopts the Heisenberg persona to reclaim his product from an unpredictable distributor."),
                ],
            ),
            (
                2,
                [
                    ("Seven Thirty-Seven", 47, "Walt and Jesse realize Tuco's volatility makes him an existential threat."),
                    ("Grilled", 48, "Trapped in a remote desert shack, Walt and Jesse must outwit Tuco before Hank closes in."),
                    ("Better Call Saul", 47, "When Badger is arrested, Walt and Jesse hire a flamboyant criminal lawyer."),
                    ("4 Days Out", 47, "A marathon cook deep in the desert turns into a fight for survival when the RV battery dies."),
                    ("ABQ", 48, "Personal tragedies ripple outward, culminating in an unforgettable disaster over Albuquerque."),
                ],
            ),
            (
                3,
                [
                    ("No Mas", 47, "Albuquerque reels from the crash while Gus Fring makes Walt an extraordinary business offer."),
                    ("One Minute", 47, "Hank faces the consequences of his actions as two relentless cartel assassins close in."),
                    ("Fly", 47, "Walt becomes fixated on a single contaminant inside the superlab."),
                    ("Half Measures", 47, "Mike offers Walt a cautionary tale as Jesse heads toward a deadly confrontation."),
                    ("Full Measure", 47, "Cornered by Gus, Walt and Jesse execute a desperate gambit to stay alive."),
                ],
            ),
        ],
    },
    {
        "id": "2002",
        "name": "Severance",
        "year": 2022,
        "category_id": "2",
        "rating": 8.7,
        "genres": ["Sci-Fi", "Mystery", "Thriller"],
        "director": "Ben Stiller",
        "actors": "Adam Scott, Zach Cherry, Britt Lower, Tramell Tillman, John Turturro, Patricia Arquette",
        "overview": "Mark leads a team of office workers at Lumon Industries whose memories have been surgically divided between their work and personal lives.",
        "palette": ("#061A23", "#0E4A5C", "#2DD4BF"),
        "days_ago": 1,
        "seasons": [
            (
                1,
                [
                    ("Good News About Hell", 57, "Mark is promoted to lead Macrodata Refinement and must orient a rebellious new hire named Helly."),
                    ("Half Loop", 55, "The team trains Helly on mysterious number sorting while Mark encounters a figure from his past outside Lumon."),
                    ("In Perpetuity", 56, "Mark takes the team on a field trip to the unsettling Perpetuity Wing."),
                    ("Defiant Jazz", 49, "A reward party turns tense as the MDR team uncovers the Overtime Contingency protocol."),
                    ("The We We Are", 40, "The severed employees trigger their audacious plan to wake up in the outside world."),
                ],
            ),
            (
                2,
                [
                    ("Hello, Ms. Cobel", 52, "Mark returns to the severed floor to find startling changes across Lumon's departments."),
                    ("Goodbye, Mrs. Selvig", 54, "Milchick scrambles to contain the fallout of the Overtime Contingency in the outside world."),
                    ("Who Is Alive?", 56, "Mark and Helly venture down uncharted corridors searching for answers about Ms. Casey."),
                    ("Woe's Hollow", 50, "An off-site company retreat in the snow reveals hidden loyalties among the team."),
                    ("Cold Harbor", 60, "Mark faces a defining choice between his innie's life and his outie's grief."),
                ],
            ),
        ],
    },
    {
        "id": "2003",
        "name": "Dark",
        "year": 2017,
        "category_id": "2",
        "rating": 8.7,
        "genres": ["Sci-Fi", "Mystery", "Drama"],
        "director": "Baran bo Odar",
        "actors": "Louis Hofmann, Lisa Vicari, Andreas Pietschmann, Maja Schone, Oliver Masucci",
        "overview": "A missing child sets four families in a quiet German town on a frantic hunt for answers as they unearth a mind-bending mystery spanning three generations.",
        "palette": ("#090D16", "#1E293B", "#FACC15"),
        "days_ago": 5,
        "seasons": [
            (
                1,
                [
                    ("Secrets", 51, "In 2019 Winden, a boy's disappearance near the forest caves shakes four interconnected families."),
                    ("Lies", 44, "Ulrich demands access to the nuclear power plant while a stranger checks into the local hotel."),
                    ("Past and Present", 45, "In 1986, Ulrich's brother Mads has been missing for a month as strange power surges hit the town."),
                    ("Alpha and Omega", 57, "Jonas discovers the truth about the cave passage and the 33-year cycle binding Winden."),
                ],
            ),
            (
                2,
                [
                    ("Beginnings and Endings", 53, "Months after the disappearances, a task force arrives in Winden as Jonas awakens in 2053."),
                    ("Dark Matter", 54, "Clausen and Charlotte interview Regina while Jonas learns of the God Particle."),
                    ("An Endless Cycle", 55, "Jonas travels back to 2019 trying to prevent the tragedy that started everything."),
                    ("Endings and Beginnings", 58, "On the day of the apocalypse, timelines collide inside the Kahnwald house and the power plant."),
                ],
            ),
            (
                3,
                [
                    ("Deja-vu", 62, "Jonas arrives in a mirrored Winden where he never existed, yet the knot persists."),
                    ("The Survivors", 60, "Martha learns the true mechanics of the mirror worlds and the origin of the loop."),
                    ("Between the Time", 65, "The origins of Adam and Eva's decades-long war come into sharp focus."),
                    ("The Paradise", 73, "Claudia reveals the third world, giving Jonas and Martha one chance to untie the knot forever."),
                ],
            ),
        ],
    },
    {
        "id": "2004",
        "name": "Andor",
        "year": 2022,
        "category_id": "2",
        "rating": 8.4,
        "genres": ["Sci-Fi", "Action", "Thriller"],
        "director": "Tony Gilroy",
        "actors": "Diego Luna, Stellan Skarsgard, Genevieve O'Reilly, Adria Arjona, Denise Gough",
        "overview": "In an era filled with danger and intrigue, Cassian Andor embarks on a path that transforms a cynical thief into a cornerstone of the Rebellion.",
        "palette": ("#140C08", "#7C2D12", "#FB923C"),
        "days_ago": 2,
        "seasons": [
            (
                1,
                [
                    ("Kassa", 42, "Cassian's search for his missing sister on Morlana One triggers an incident that puts corporate security on his trail."),
                    ("Reckoning", 43, "Luthen Rael arrives on Ferrix to recruit Cassian just as corporate tactical teams descend."),
                    ("The Eye", 54, "Beneath a blazing celestial meteor shower, the Aldhani heist team executes their daring raid on an Imperial garrison."),
                    ("One Way Out", 57, "Trapped inside the Narkina 5 prison facility, Cassian and Kino Loy rally the floors for a desperate escape."),
                    ("Rix Road", 57, "Sparks ignite on Ferrix as Imperial forces, Rebel agents, and citizens converge at Maarva's funeral."),
                ],
            ),
            (
                2,
                [
                    ("One Year Later", 49, "Cassian infiltrates an Imperial test facility while Mon Mothma navigates treacherous Coruscant politics."),
                    ("Harvest", 51, "Imperial audits close in on Mina-Rau, forcing Bix and Brasso into a perilous evacuation."),
                    ("Ghorman", 53, "The ISB orchestrates a covert propaganda campaign as local resistance takes root on Ghorman."),
                    ("Welcome to the Rebellion", 56, "Mon Mothma makes an irreversible stand on the Senate floor as Luthen's network fractures."),
                    ("Jedha Bound", 58, "With intelligence about a secret Imperial superweapon, Cassian departs Yavin on a pivotal mission."),
                ],
            ),
        ],
    },
    {
        "id": "2005",
        "name": "Chernobyl",
        "year": 2019,
        "category_id": "4",
        "rating": 9.3,
        "genres": ["Drama", "History", "Thriller"],
        "director": "Johan Renck",
        "actors": "Jared Harris, Stellan Skarsgard, Emily Watson, Paul Ritter, Jessie Buckley",
        "overview": "In April 1986, a catastrophic explosion at the Chernobyl Nuclear Power Plant in Soviet Ukraine unleashes a race against time to save Europe from unimaginable disaster.",
        "palette": ("#0D1B1E", "#1B4332", "#A3E635"),
        "days_ago": 6,
        "seasons": [
            (
                1,
                [
                    ("1:23:45", 59, "Plant workers and firefighters risk their lives in the first chaotic hours after Reactor 4 explodes."),
                    ("Please Remain Calm", 65, "Nuclear physicist Ulana Khomyuk and Valery Legasov race to warn Moscow of a potential second explosion."),
                    ("Open Wide, O Earth", 65, "Legasov and Shcherbina devise a containment plan while coal miners tunnel beneath the burning core."),
                    ("The Happiness of All Mankind", 67, "Liquidators clear highly radioactive graphite from the roof as Khomyuk uncovers the suppressed truth."),
                    ("Vichnaya Pamyat", 72, "At the trial in Chernobyl, Legasov risks everything to explain how secrecy and design flaws doomed Reactor 4."),
                ],
            ),
            (
                2,
                [
                    ("Inside the Exclusion Zone", 44, "Companion documentary exploring the archival blueprints and real locations of Pripyat."),
                    ("Voices of the Liquidators", 48, "Firsthand accounts from engineers, pilots, and physicians who contained the fallout."),
                    ("Engineering the Sarcophagus", 46, "How teams built the original shelter and the modern New Safe Confinement arch."),
                    ("Legacy of Reactor 4", 50, "Examining global nuclear safety reforms forged in the aftermath of 1986."),
                ],
            ),
        ],
    },
    {
        "id": "2006",
        "name": "Stranger Things",
        "year": 2016,
        "category_id": "1",
        "rating": 8.7,
        "genres": ["Sci-Fi", "Horror", "Drama"],
        "director": "Matt Duffer, Ross Duffer",
        "actors": "Millie Bobby Brown, Finn Wolfhard, Winona Ryder, David Harbour, Gaten Matarazzo",
        "overview": "When a young boy vanishes in small-town Indiana, his friends, family, and local police uncover secret government experiments and a doorway to a terrifying alternate dimension.",
        "palette": ("#1A050D", "#7F1D1D", "#E50914"),
        "days_ago": 4,
        "seasons": [
            (
                1,
                [
                    ("The Vanishing of Will Byers", 49, "On his bike ride home from a Dungeons & Dragons game, Will encounters something terrifying in the woods."),
                    ("The Weirdo on Maple Street", 56, "Lucas, Mike, and Dustin shelter a mysterious girl with a shaved head and extraordinary abilities."),
                    ("Holly, Jolly", 52, "Joyce strings up Christmas lights convinced Will is speaking to her from beyond the walls."),
                    ("The Flea and the Acrobat", 53, "Mr. Clarke explains alternate dimensions while Hopper breaks into Hawkins National Laboratory."),
                    ("The Upside Down", 55, "Hopper and Joyce enter the Upside Down while the kids make a final stand at Hawkins Middle School."),
                ],
            ),
            (
                2,
                [
                    ("MADMAX", 48, "A new arcade high-score champion joins the group as Will experiences chilling visions of a shadow storm."),
                    ("Trick or Treat, Freak", 56, "Halloween night brings an unexpected creature into Dustin's trash can."),
                    ("Dig Dug", 58, "Hopper becomes trapped in a sprawling network of subterranean vines beneath Hawkins."),
                    ("The Spy", 52, "Will's connection to the Mind Flayer deepens, turning Hawkins Lab into a trap."),
                    ("The Gate", 62, "Eleven returns to Hawkins to close the rift while Steve and the kids draw the Demodogs away."),
                ],
            ),
            (
                3,
                [
                    ("Suzie, Do You Copy?", 51, "Summer 1985 brings Starcourt Mall, teenage romances, and a strange intercepted Russian broadcast."),
                    ("The Sauna Test", 53, "The gang traps Billy in the community pool sauna to prove he has been flayed."),
                    ("E Pluribus Unum", 60, "Deep beneath Starcourt Mall, Steve, Robin, Dustin, and Erica discover a secret base."),
                    ("The Bite", 55, "The Mind Flayer storms Hopper's cabin in a relentless siege."),
                    ("The Battle of Starcourt", 78, "Everyone converges at Starcourt Mall for an explosive showdown with the Mind Flayer."),
                ],
            ),
        ],
    },
]

SERIES_ITEMS: list[dict[str, Any]] = []
SERIES_BY_ID: dict[str, dict[str, Any]] = {}
SERIES_META_BY_ID: dict[str, dict[str, Any]] = {}
SEASONS_BY_SERIES_ID: dict[str, list[dict[str, Any]]] = {}
EPISODES_BY_SEASON_ID: dict[str, list[dict[str, Any]]] = {}
EPISODE_BY_ID: dict[str, dict[str, Any]] = {}

for s_idx, spec in enumerate(_SERIES_SPECS):
    sid = spec["id"]
    added_ts = int(time.time()) - spec["days_ago"] * 86400
    series_stream = PUBLIC_HLS_STREAMS[s_idx % len(PUBLIC_HLS_STREAMS)]
    series_record: dict[str, Any] = {
        "id": sid,
        "name": spec["name"],
        "o_name": spec["name"],
        "description": spec["overview"],
        "pic": f"/mock/artwork/poster/{sid}.svg",
        "screenshot_uri": f"/mock/artwork/poster/{sid}.svg",
        "backdrop": f"/mock/artwork/backdrop/{sid}.svg",
        "year": str(spec["year"]),
        "time": "52",
        "rating_imdb": str(spec["rating"]),
        "rating_kinopoisk": str(spec["rating"]),
        "genres_str": ", ".join(spec["genres"]),
        "genres": list(spec["genres"]),
        "director": spec["director"],
        "actors": spec["actors"],
        "category_id": spec["category_id"],
        "cmd": f"ffmpeg {series_stream}",
        "added": _format_stalker_ts(added_ts),
        "added_ts": added_ts,
        "hd": 1,
        "is_series": 1,
    }
    SERIES_ITEMS.append(series_record)
    SERIES_BY_ID[sid] = series_record
    SERIES_META_BY_ID[sid] = spec

    seasons_list: list[dict[str, Any]] = []
    for season_num, episodes in spec["seasons"]:
        season_id = f"{sid}_s{season_num}"
        ep_records: list[dict[str, Any]] = []
        for ep_idx, (ep_title, ep_dur, ep_overview) in enumerate(episodes, start=1):
            ep_id = f"{sid}_s{season_num}_e{ep_idx}"
            ep_stream = PUBLIC_HLS_STREAMS[(s_idx + season_num + ep_idx) % len(PUBLIC_HLS_STREAMS)]
            ep_rec: dict[str, Any] = {
                "id": ep_id,
                "series_id": sid,
                "season_id": season_id,
                "season_number": season_num,
                "episode_number": ep_idx,
                "series_number": ep_idx,
                "name": ep_title,
                "description": ep_overview,
                "time": str(ep_dur),
                "duration": ep_dur,
                "cmd": f"ffmpeg {ep_stream}",
                "screenshot_uri": f"/mock/artwork/still/{ep_id}.svg",
                "still_url": f"/mock/artwork/still/{ep_id}.svg",
                "is_episode": 1,
            }
            ep_records.append(ep_rec)
            EPISODE_BY_ID[ep_id] = {
                **ep_rec,
                "series_name": spec["name"],
                "palette": spec["palette"],
                "genres": spec["genres"],
                "rating": spec["rating"],
                "year": spec["year"],
            }

        seasons_list.append(
            {
                "id": season_id,
                "video_id": sid,
                "name": f"Season {season_num}",
                "season_number": season_num,
                "episode_count": len(ep_records),
                "series": list(range(1, len(ep_records) + 1)),
                "cmd": ep_records[0]["cmd"] if ep_records else series_record["cmd"],
                "is_season": 1,
            }
        )
        EPISODES_BY_SEASON_ID[season_id] = ep_records

    SEASONS_BY_SERIES_ID[sid] = seasons_list


def lookup_artwork_meta(item_id: str) -> dict[str, Any] | None:
    """Resolve artwork metadata (title, subtitle, badges, palette) for any mock catalog ID."""
    key = str(item_id)
    if key in MOVIE_META_BY_ID:
        m = MOVIE_META_BY_ID[key]
        hours, mins = divmod(int(m["runtime"]), 60)
        runtime_str = f"{hours}h {mins}m" if hours else f"{mins}m"
        return {
            "kind": "movie",
            "title": m["name"],
            "subtitle": f"Directed by {m['director']}",
            "year": str(m["year"]),
            "genre": m["genres"][0] if m["genres"] else "Movie",
            "rating": f"{m['rating']:.1f}",
            "extra": runtime_str,
            "palette": m["palette"],
            "badge": "4K ULTRA HD",
        }
    if key in SERIES_META_BY_ID:
        s = SERIES_META_BY_ID[key]
        season_count = len(s["seasons"])
        return {
            "kind": "series",
            "title": s["name"],
            "subtitle": f"Created by {s['director']}",
            "year": str(s["year"]),
            "genre": s["genres"][0] if s["genres"] else "Series",
            "rating": f"{s['rating']:.1f}",
            "extra": f"{season_count} Seasons",
            "palette": s["palette"],
            "badge": "SERIES",
        }
    if key in EPISODE_BY_ID:
        ep = EPISODE_BY_ID[key]
        return {
            "kind": "episode",
            "title": ep["name"],
            "subtitle": f"{ep['series_name']} • S{ep['season_number']:02d}E{ep['episode_number']:02d}",
            "year": str(ep["year"]),
            "genre": f"S{ep['season_number']} E{ep['episode_number']}",
            "rating": f"{ep['rating']:.1f}",
            "extra": f"{ep['duration']}m",
            "palette": ep["palette"],
            "badge": "EPISODE",
        }
    if key in CHANNEL_META_BY_ID:
        ch = CHANNEL_META_BY_ID[key]
        genre_title = next(
            (g["title"] for g in LIVE_GENRES if g["id"] == ch["tv_genre_id"]),
            "Live TV",
        )
        return {
            "kind": "channel",
            "title": ch["name"],
            "subtitle": f"CH {ch['number']} • {genre_title}",
            "year": "LIVE",
            "genre": genre_title,
            "rating": "HD" if ch["hd"] else "SD",
            "extra": f"CH {ch['number']}",
            "palette": ch["palette"],
            "badge": ch["badge"],
        }
    return None
