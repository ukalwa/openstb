# Stalker OTT — Standalone Native Android TV / Fire TV Client & Mock Portal Server

An open-source, bring-your-own-portal media player for **Android TV** and **Amazon Fire TV** (including Fire TV Stick 4K), built 100% natively with **Jetpack Compose for TV**, **on-device SQLite (WAL + FTS4)**, and **AndroidX Media3 ExoPlayer**.

> **Important:** Stalker OTT is a client-only media player. It **does not include, host, provide, or link to any TV channels, playlists, EPG feeds, or copyrighted media content**. To use it with a real service, you must configure your own authorized Stalker / Ministra portal credentials. A standalone local **Mock Stalker Server** (`mock-server/`) with generated SVG artwork and public sample test streams is included strictly for development and testing.

---

## Highlights

- **100% Standalone On-Device APK:** No backend server, no VPS, no WebView, and no reverse proxy required. All Stalker/Ministra API requests and video streams run directly from your TV device over your home residential IP.
- **Native 10-Foot Living-Room UI:** Built with Jetpack Compose for TV (`androidx.tv:tv-material:1.0.0`) featuring a collapsible left navigation rail, hero billboard, horizontal swimlanes, 4-column Live TV cards + EPG time grid, 5-column Movies/Series browse, and smooth 60fps D-pad focus navigation.
- **Instant On-Device Search (<10ms):** Local SQLite in WAL mode with **FTS4 (`tokenize=unicode61`)** for broad Fire OS 6/7/8 and Android TV compatibility plus automatic `LIKE` fallback.
- **Native Media3 ExoPlayer Playback:** Hardware-accelerated 4K HEVC, HLS, DASH, MPEG-TS, and AC3/EAC3 playback via platform decoders, custom MAG STB headers, automatic HLS fallback, Live TV channel zapping (`Ch+`/`Ch−` and D-pad Up/Down), and per-profile resume progress.
- **Optional On-Device TMDB Enrichment:** Bring your own free TMDB v3 API key to enrich movies and series with HD posters, backdrops, ratings, and overviews locally on the device.
- **Diagnostics & Mock Testing:** Built-in `SN1001` serial-number lock diagnostics in Settings, paired with a lean FastAPI **Mock Stalker Portal** (`mock-server/`) for zero-dependency LAN and emulator testing.

---

## Architecture

```text
+==============================================================================+
|          STANDALONE NATIVE APK (Android TV / Fire TV Stick 4K)               |
|          App: OpenSTB  |  Package: org.openstb.tv  |  minSdk 24 / target 34  |
|                                                                              |
|  +------------------------------------------------------------------------+  |
|  |  Jetpack Compose for TV UI (Zero WebView, 60fps D-pad Focus)           |  |
|  |   ├── Home Billboard & Swimlanes    ├── Live TV Cards + EPG Time Grid  |  |
|  |   ├── Movies & Series Browse/Detail ├── Instant FTS4 Search (<10ms)    |  |
|  |   └── My List (Continue Watching)   └── Settings, Profiles & SN1001    |  |
|  +-----------------------------------+------------------------------------+  |
|                                      |                                       |
|  +-----------------------------------v------------------------------------+  |
|  |  On-Device Data & Playback Engine                                      |  |
|  |   ├── SQLite WAL + FTS4 (unicode61) — Catalog, EPG, Profiles, Progress |  |
|  |   ├── Media3 ExoPlayer (OkHttpDataSource + MAG headers + HW decoders)  |  |
|  |   ├── Direct Residential-IP StalkerClient (handshake/profile/sync/JIT) |  |
|  |   └── Optional On-Device TMDB v3 Enricher (user-supplied free API key) |  |
|  +------------+----------------------------------------------+------------+  |
+===============|==============================================|===============+
                |  Direct from Home Residential IP             | Optional HTTPS
                v                                              v
+--------------------------------------------+   +-----------------------------+
|  Your Stalker / Ministra Portal            |   |  TMDB v3 API (Optional)     |
|  (e.g., http://portal.example.com/c/)      |   |  api.themoviedb.org         |
|                     OR                     |   |  (Bring your own API key)   |
|  Included Mock Server on LAN / Emulator    |   +-----------------------------+
|  http://<LAN_IP>:8000/mock/stalker_portal  |
+--------------------------------------------+
```

---

## Quick Start 1: Run the Mock Stalker Server Locally

The included `mock-server/` is a standalone FastAPI service that implements the authentic Stalker / Ministra JSON API (`/mock/stalker_portal/server/load.php`) with 16 sample Live TV channels + rolling EPG, 18 movies, 6 series (71 episodes), generated SVG posters, and live `SN1001` lock toggling.

### Option A: Run directly with `uv`

```bash
cd mock-server
uv sync
uv run uvicorn app.main:app --host 0.0.0.0 --port 8000
```

### Option B: Run via Docker / OrbStack / Colima / Podman

```bash
cp .env.example .env   # optional — sensible generic defaults are built in
docker compose up --build
```

Verify the server is live:

```bash
curl -s http://127.0.0.1:8000/health
```

### Connecting the App to the Mock Server

In the Android TV / Fire TV app, open **Settings** and enter:

| Field | Value (LAN Device / Fire Stick) | Value (Android Emulator on Same Mac) |
| :--- | :--- | :--- |
| **Portal URL** | `http://<YOUR_LAN_IP>:8000/mock/stalker_portal` | `http://10.0.2.2:8000/mock/stalker_portal` |
| **MAC Address** | `00:1A:79:00:00:01` | `00:1A:79:00:00:01` |
| **Serial Number** | `MOCK000000001` *(optional unless `enforce_sn` is on)* | `MOCK000000001` |
| **STB Model** | `MAG250` | `MAG250` |

Click **Test Connection**, then **Save & Sync Catalog**.

### Live `SN1001` Serial-Number Lock Simulation (`POST /mock/config`)

Many real Stalker portals return a device-registration error (`SN1001`) when a Serial Number is locked or mismatched. You can toggle `SN1001` enforcement on the running mock server without restarting:

```bash
# Inspect current mock server configuration
curl -s http://127.0.0.1:8000/mock/config

# Enable SN1001 enforcement (requests missing or mismatching expected_sn fail with SN1001)
curl -s -X POST http://127.0.0.1:8000/mock/config \
  -H "Content-Type: application/json" \
  -d '{"enforce_sn": true, "expected_sn": "MOCK000000001"}'

# Disable SN1001 enforcement again
curl -s -X POST http://127.0.0.1:8000/mock/config \
  -H "Content-Type: application/json" \
  -d '{"enforce_sn": false}'
```

### Running Mock Server Tests

```bash
cd mock-server
uv sync --extra dev
uv run pytest -v
```

---

## Quick Start 2: Build the APK (Zero Android Studio Required)

You never need to install Android Studio to build or distribute the APK.

### Option A: One-Command Container Build (Docker / OrbStack / Colima)

`android-tv/Dockerfile.build` pins `linux/amd64` automatically so Android SDK build-tools (`aapt2`) work smoothly on both Intel and Apple Silicon Macs:

```bash
# Builds android-tv/dist/stalker-ott-firetv.apk
./android-tv/build-apk.sh

# Or build AND sideload onto a Fire Stick 4K in one step:
./android-tv/build-apk.sh --install <FIRE_STICK_IP>
```

### Option B: GitHub Actions Artifact Download (Zero Local Tooling)

1. Push the repository to GitHub (or run manually via **Actions -> CI & Build Fire TV APK -> Run workflow**).
2. `.github/workflows/build-apk.yml` compiles the APK using JDK 17, Gradle 8.9, and Android SDK 34.
3. Download the **`stalker-ott-firetv-apk`** workflow artifact (`stalker-ott-firetv.apk`).

### Option C: Native Gradle Build + Optional Gitignored `local.properties` Dev Seed

If you have JDK 17, Gradle 8.9+, and the Android SDK (`ANDROID_HOME`) installed locally:

```bash
cd android-tv
gradle --no-daemon testDebugUnitTest assembleDebug
# Output: android-tv/app/build/outputs/apk/debug/app-debug.apk
```

For personal development convenience, you may optionally pre-seed default Settings values via a **gitignored** `android-tv/local.properties` file (committed defaults are always blank):

```properties
# android-tv/local.properties (gitignored — NEVER commit personal credentials)
stalker.portalUrl=http://portal.example.com/c/
stalker.mac=00:1A:79:00:00:01
stalker.sn=MOCK000000001
stalker.stbModel=MAG250
stalker.tmdbApiKey=your_free_tmdb_v3_api_key
```

---

## Quick Start 3: Test on macOS (CLI Android TV Emulator) OR Sideload to Fire Stick 4K

### Path A: Test Locally on macOS via CLI Android TV Emulator (No Android Studio IDE)

1. **Install JDK 17 & Android CLI tools via Homebrew:**
   ```bash
   brew install openjdk@17 android-platform-tools
   brew install --cask android-commandlinetools
   ```
2. **Download an Apple Silicon (`arm64-v8a`) Android TV system image and create an AVD:**
   ```bash
   export ANDROID_HOME="${HOME}/Library/Android/sdk"
   export PATH="${ANDROID_HOME}/emulator:${ANDROID_HOME}/platform-tools:${PATH}"
   yes | sdkmanager --sdk_root="${ANDROID_HOME}" --licenses
   sdkmanager --sdk_root="${ANDROID_HOME}" \
     "emulator" \
     "platform-tools" \
     "platforms;android-34" \
     "system-images;android-34;android-tv;arm64-v8a"
   avdmanager create avd -n stalker-tv \
     -k "system-images;android-34;android-tv;arm64-v8a" \
     -d "tv_1080p"
   ```
3. **Start the emulator, install the APK, and launch the app:**
   ```bash
   emulator -avd stalker-tv -gpu host &
   adb wait-for-device
   adb install -r android-tv/dist/stalker-ott-firetv.apk
   adb shell am start -n org.openstb.tv/com.stalkerott.firetv.MainActivity
   ```
4. With `mock-server/` running on your Mac (`port 8000`), open **Settings** in the emulator and set Portal URL to `http://10.0.2.2:8000/mock/stalker_portal` (the emulator loopback alias to your Mac's localhost).

### Path B: Sideload to Amazon Fire TV Stick 4K

First, enable Developer Options on your Fire Stick:
- Open **Settings -> My Fire TV -> About**, click your Fire TV Stick device name **7 times** until *Developer Options* unlocks.
- Go to **Settings -> My Fire TV -> Developer Options** and enable **ADB Debugging: ON** (and **Install unknown apps** if using the Downloader app).
- Find the Fire Stick's IP address under **Settings -> My Fire TV -> About -> Network**.

#### Method 1: ADB over Wi-Fi (Fastest)

```bash
adb connect <FIRE_STICK_IP>:5555
# Approve the "Allow USB debugging?" prompt on your TV screen
adb install -r android-tv/dist/stalker-ott-firetv.apk
```

#### Method 2: Fire TV "Downloader" App (No `adb` Required)

1. Install **Downloader** by AFTVnews from the Amazon Appstore on your Fire Stick.
2. Temporarily serve `android-tv/dist` from your computer on your home LAN:
   ```bash
   python3 -m http.server 8888 --directory android-tv/dist
   ```
3. Open **Downloader** on the Fire Stick, navigate to `http://<YOUR_LAN_IP>:8888/stalker-ott-firetv.apk`, and install.

### Remote & D-Pad Controls

| Remote Button / Key | Action |
| :--- | :--- |
| **D-Pad (`↑` `↓` `←` `→`)** | Navigate navigation rail, rows, EPG time grid, and cards |
| **Select / OK / Enter** | Open details, start playback, toggle play/pause or OSD |
| **Back** | Return to previous screen / close player |
| **`Ch+` / `Ch−`** *(or `↑` / `↓` in Live TV player)* | Instant Live TV channel zapping with channel overlay |
| **`Rewind` / `Fast-Forward`** *(or `←` / `→` in VOD player)* | Seek backward / forward |

---

## Optional TMDB Metadata Enrichment

Stalker OTT can optionally enrich your synced Movies and Series locally on-device with HD posters, widescreen backdrops, release years, ratings, and plot summaries from [The Movie Database (TMDB)](https://www.themoviedb.org/):

1. Create a free account and request a read-only **TMDB v3 API Key** at [themoviedb.org/settings/api](https://www.themoviedb.org/settings/api).
2. Open **Settings** inside the Stalker OTT app, paste your key into **TMDB API Key**, click **Save Settings**, and select **Enrich with TMDB**.
3. The built-in IPTV title cleaner normalizes quality/region tags before matching, and enriched metadata is preserved across subsequent portal catalog syncs.

> **TMDB Attribution:** *This product uses the TMDB API but is not endorsed or certified by TMDB.*

---

## Project Layout

```text
stalker-ott/
├── LICENSE                         # MIT License
├── README.md                       # Project documentation
├── .env.example                    # Generic environment template for mock-server
├── docker-compose.yml              # Standalone mock-server OCI Compose setup
├── .github/workflows/
│   └── build-apk.yml               # GitHub Actions CI APK build & unit tests
├── android-tv/                     # 100% Standalone Native Android TV / Fire TV APK
│   ├── Dockerfile.build            # Zero-Android-Studio JDK 17 + SDK 34 APK builder
│   ├── build-apk.sh                # One-command container build + optional adb install
│   └── app/src/main/java/com/stalkerott/firetv/
│       ├── MainActivity.kt         # Native Compose host activity
│       ├── PlayerActivity.kt       # Native Media3 ExoPlayer (4K/HLS/MPEG-TS/zapping)
│       ├── model/                  # Domain models & sync/diagnostic types
│       ├── data/                   # SQLite WAL/FTS4 DB, StalkerClient, TmdbEnricher, Repo
│       └── ui/                     # Jetpack Compose for TV theme, components & screens
└── mock-server/                    # Standalone FastAPI Mock Stalker/Ministra Server
    ├── Dockerfile                  # Multi-stage Python 3.13-slim + uv OCI image
    ├── pyproject.toml              # FastAPI, Uvicorn, Pydantic Settings, pytest
    ├── app/                        # /mock/stalker_portal API, rolling EPG & SVG artwork
    └── tests/                      # Pytest async verification suite
```

---

## Configuration Reference (`mock-server` `.env`)

| Variable | Default | Description |
| :--- | :--- | :--- |
| `HOST` / `PORT` | `0.0.0.0` / `8000` | Uvicorn bind address and port inside container / local run |
| `BIND_HOST` | `0.0.0.0` | Host interface published by `docker-compose.yml` (`127.0.0.1` for localhost-only) |
| `MOCK_ENFORCE_SN` | `false` | Require `MOCK_EXPECTED_SN` during `get_profile` (simulates `SN1001`) |
| `MOCK_EXPECTED_SN` | `MOCK000000001` | Expected Serial Number when `MOCK_ENFORCE_SN=true` |
| `MOCK_PORTAL_MAC` | `00:1A:79:00:00:01` | Default fallback MAC address for mock requests without a `mac` cookie |

---

## Open-Source License & Disclaimer

- **License:** Released under the [MIT License](LICENSE).
- **Permissive Dependency Stack:** All application and server dependencies use permissive open-source licenses (Apache 2.0, MIT, BSD) — including AndroidX Jetpack Compose for TV, AndroidX Media3 ExoPlayer, Coil / Coil-SVG, OkHttp, Kotlin Coroutines, FastAPI, and Uvicorn. **No GPL or LGPL FFmpeg binaries are bundled**; media decoding relies exclusively on Media3 and the device's built-in Android / Fire OS hardware decoders.
- **No Content Provided:** Stalker OTT is strictly a standalone media player and development mock harness. It ships with **no channels, playlists, EPG sources, or copyrighted media**. Users are solely responsible for supplying and maintaining authorization for any third-party portal they connect to.
- **Trademarks & Attribution:** *This product uses the TMDB API but is not endorsed or certified by TMDB.* Android TV, Amazon Fire TV, Fire TV Stick, Stalker/Ministra, and other product names mentioned in documentation are trademarks of their respective owners and are referenced solely for compatibility description.

