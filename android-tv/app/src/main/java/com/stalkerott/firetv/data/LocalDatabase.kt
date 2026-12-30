package com.stalkerott.firetv.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import com.stalkerott.firetv.model.CatalogCounts
import com.stalkerott.firetv.model.Category
import com.stalkerott.firetv.model.CategorySyncState
import com.stalkerott.firetv.model.ChannelItem
import com.stalkerott.firetv.model.EpgChannelRow
import com.stalkerott.firetv.model.EpgGridData
import com.stalkerott.firetv.model.EpgProgram
import com.stalkerott.firetv.model.EpisodeItem
import com.stalkerott.firetv.model.FavoriteItem
import com.stalkerott.firetv.model.HomePayload
import com.stalkerott.firetv.model.HomeRow
import com.stalkerott.firetv.model.MyListPayload
import com.stalkerott.firetv.model.NowNextProgram
import com.stalkerott.firetv.model.Profile
import com.stalkerott.firetv.model.SearchResults
import com.stalkerott.firetv.model.SeasonGroup
import com.stalkerott.firetv.model.VodDetail
import com.stalkerott.firetv.model.VodItem
import com.stalkerott.firetv.model.WatchProgressItem
import org.json.JSONArray
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

class LocalDatabase(
    context: Context,
    dbName: String = DB_NAME
) : SQLiteOpenHelper(context.applicationContext, dbName, null, DB_VERSION) {

    private val writeLock = Any()

    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
        db.enableWriteAheadLogging()
        applyConnectionPragmas(db)
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        applyConnectionPragmas(db)
        if (!db.isReadOnly) {
            ensureCategoryPrefsTable(db)
            ensureCategorySyncStateTable(db)
            ensureSeriesEpisodesSeasonIdColumn(db)
        }
    }

    private fun applyConnectionPragmas(db: SQLiteDatabase) {
        // Bound SQLite page cache to 4 MB and keep small temp tables in RAM
        runCatching { db.rawQuery("PRAGMA cache_size = -4000", null).use { it.moveToFirst() } }
        runCatching { db.rawQuery("PRAGMA temp_store = MEMORY", null).use { it.moveToFirst() } }
    }

    private fun ensureCategoryPrefsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS category_prefs (
                portal_id TEXT NOT NULL,
                kind TEXT NOT NULL,
                external_id TEXT NOT NULL,
                hidden INTEGER NOT NULL DEFAULT 0,
                pinned INTEGER NOT NULL DEFAULT 0,
                sort_order INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(portal_id, kind, external_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_category_prefs_portal_kind ON category_prefs(portal_id, kind, hidden, pinned)"
        )
    }

    private fun ensureCategorySyncStateTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS category_sync_state (
                portal_id TEXT NOT NULL DEFAULT '',
                kind TEXT NOT NULL,
                category_external_id TEXT NOT NULL,
                next_page INTEGER NOT NULL DEFAULT 1,
                total_items INTEGER NOT NULL DEFAULT 0,
                has_more INTEGER NOT NULL DEFAULT 1,
                last_synced_at INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(portal_id, kind, category_external_id)
            )
            """.trimIndent()
        )
    }

    private fun createCatalogTablesV3(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS categories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                portal_id TEXT NOT NULL DEFAULT '',
                kind TEXT NOT NULL,
                external_id TEXT NOT NULL,
                title TEXT NOT NULL,
                alias TEXT NOT NULL DEFAULT '',
                censored INTEGER NOT NULL DEFAULT 0,
                sort_order INTEGER NOT NULL DEFAULT 0,
                sync_gen INTEGER NOT NULL DEFAULT 0,
                UNIQUE(portal_id, kind, external_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_categories_portal_kind ON categories(portal_id, kind, sort_order, title)"
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS channels (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                portal_id TEXT NOT NULL DEFAULT '',
                external_id TEXT NOT NULL,
                number INTEGER NOT NULL DEFAULT 0,
                name TEXT NOT NULL,
                category_external_id TEXT NOT NULL DEFAULT '',
                cmd TEXT NOT NULL DEFAULT '',
                logo TEXT NOT NULL DEFAULT '',
                hd INTEGER NOT NULL DEFAULT 0,
                censored INTEGER NOT NULL DEFAULT 0,
                epg_id TEXT NOT NULL DEFAULT '',
                sync_gen INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL,
                UNIQUE(portal_id, external_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_channels_portal_cat_order ON channels(portal_id, category_external_id, number, name COLLATE NOCASE, external_id)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_channels_portal_order ON channels(portal_id, number, name COLLATE NOCASE, external_id)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_channels_portal_gen ON channels(portal_id, sync_gen)"
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS epg_programs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                portal_id TEXT NOT NULL DEFAULT '',
                channel_external_id TEXT NOT NULL,
                start_ts INTEGER NOT NULL,
                end_ts INTEGER NOT NULL,
                title TEXT NOT NULL,
                description TEXT NOT NULL DEFAULT '',
                category TEXT NOT NULL DEFAULT '',
                UNIQUE(portal_id, channel_external_id, start_ts)
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_epg_channel_time ON epg_programs(portal_id, channel_external_id, start_ts, end_ts)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_epg_time_window ON epg_programs(portal_id, start_ts, end_ts)"
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS vod_items (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                portal_id TEXT NOT NULL DEFAULT '',
                external_id TEXT NOT NULL,
                kind TEXT NOT NULL CHECK (kind IN ('movie', 'series')),
                title TEXT NOT NULL,
                clean_title TEXT NOT NULL DEFAULT '',
                year INTEGER,
                category_external_id TEXT NOT NULL DEFAULT '',
                cmd TEXT NOT NULL DEFAULT '',
                poster TEXT NOT NULL DEFAULT '',
                backdrop TEXT NOT NULL DEFAULT '',
                overview TEXT NOT NULL DEFAULT '',
                rating REAL NOT NULL DEFAULT 0.0,
                runtime_min INTEGER NOT NULL DEFAULT 0,
                genres TEXT NOT NULL DEFAULT '[]',
                director TEXT NOT NULL DEFAULT '',
                actors TEXT NOT NULL DEFAULT '',
                trailer_key TEXT NOT NULL DEFAULT '',
                tmdb_id INTEGER,
                tmdb_enriched INTEGER NOT NULL DEFAULT 0,
                added_at INTEGER NOT NULL DEFAULT 0,
                censored INTEGER NOT NULL DEFAULT 0,
                source_type TEXT NOT NULL DEFAULT '',
                embedded_episodes TEXT NOT NULL DEFAULT '[]',
                sync_gen INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL,
                UNIQUE(portal_id, kind, external_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_vod_kind_category ON vod_items(portal_id, kind, category_external_id)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_vod_rating ON vod_items(portal_id, kind, rating DESC)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_vod_added ON vod_items(portal_id, kind, added_at DESC)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_vod_portal_gen ON vod_items(portal_id, kind, sync_gen)"
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS series_episodes (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                portal_id TEXT NOT NULL DEFAULT '',
                series_external_id TEXT NOT NULL,
                season_num INTEGER NOT NULL,
                episode_num INTEGER NOT NULL,
                external_id TEXT NOT NULL,
                title TEXT NOT NULL,
                overview TEXT NOT NULL DEFAULT '',
                cmd TEXT NOT NULL DEFAULT '',
                duration_min INTEGER NOT NULL DEFAULT 0,
                still_url TEXT NOT NULL DEFAULT '',
                source_type TEXT NOT NULL DEFAULT '',
                season_id TEXT NOT NULL DEFAULT '',
                UNIQUE(portal_id, external_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_episodes_series ON series_episodes(portal_id, series_external_id, season_num, episode_num)"
        )

        ensureCategorySyncStateTable(db)

        db.execSQL(
            """
            CREATE VIRTUAL TABLE IF NOT EXISTS search_fts USING fts4(
                portal_id,
                item_type,
                external_id,
                title,
                genres,
                notindexed=portal_id,
                notindexed=item_type,
                notindexed=external_id,
                tokenize=unicode61,
                prefix="2,3"
            )
            """.trimIndent()
        )
    }

    private fun createUserTablesV3(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS profiles (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL UNIQUE,
                avatar_color TEXT NOT NULL DEFAULT '#E50914',
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        ensureCategoryPrefsTable(db)

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS watch_progress (
                portal_id TEXT NOT NULL DEFAULT '',
                profile_id INTEGER NOT NULL,
                item_type TEXT NOT NULL CHECK (item_type IN ('live', 'movie', 'episode')),
                external_id TEXT NOT NULL,
                series_external_id TEXT NOT NULL DEFAULT '',
                season_num INTEGER,
                episode_num INTEGER,
                title TEXT NOT NULL DEFAULT '',
                poster TEXT NOT NULL DEFAULT '',
                position_sec INTEGER NOT NULL DEFAULT 0,
                duration_sec INTEGER NOT NULL DEFAULT 0,
                completed INTEGER NOT NULL DEFAULT 0,
                content_key TEXT NOT NULL DEFAULT '',
                tmdb_id INTEGER,
                updated_at INTEGER NOT NULL,
                PRIMARY KEY (portal_id, profile_id, item_type, external_id),
                FOREIGN KEY (profile_id) REFERENCES profiles(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_progress_recent ON watch_progress(portal_id, profile_id, updated_at DESC)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_progress_content_key ON watch_progress(profile_id, item_type, content_key, updated_at DESC)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_progress_tmdb ON watch_progress(profile_id, item_type, tmdb_id, updated_at DESC)"
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS favorites (
                portal_id TEXT NOT NULL DEFAULT '',
                profile_id INTEGER NOT NULL,
                item_type TEXT NOT NULL CHECK (item_type IN ('live', 'movie', 'series')),
                external_id TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                PRIMARY KEY (portal_id, profile_id, item_type, external_id),
                FOREIGN KEY (profile_id) REFERENCES profiles(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
    }

    override fun onCreate(db: SQLiteDatabase) {
        createUserTablesV3(db)
        createCatalogTablesV3(db)
        ensureDefaultProfile(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 3) {
            migrateToV3(db)
        }
        if (oldVersion < 4) {
            ensureSeriesEpisodesSeasonIdColumn(db)
        }
    }

    private fun ensureSeriesEpisodesSeasonIdColumn(db: SQLiteDatabase) {
        if (tableExists(db, "series_episodes") && !columnExists(db, "series_episodes", "season_id")) {
            db.execSQL("ALTER TABLE series_episodes ADD COLUMN season_id TEXT NOT NULL DEFAULT ''")
        }
    }

    private fun migrateToV3(db: SQLiteDatabase) {
        // Preserve profiles, category_prefs, favorites, and watch_progress!
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS profiles (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL UNIQUE,
                avatar_color TEXT NOT NULL DEFAULT '#E50914',
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        ensureDefaultProfile(db)
        ensureCategoryPrefsTable(db)

        if (tableExists(db, "favorites") && !columnExists(db, "favorites", "portal_id")) {
            db.execSQL("ALTER TABLE favorites RENAME TO favorites_v2")
            db.execSQL(
                """
                CREATE TABLE favorites (
                    portal_id TEXT NOT NULL DEFAULT '',
                    profile_id INTEGER NOT NULL,
                    item_type TEXT NOT NULL CHECK (item_type IN ('live', 'movie', 'series')),
                    external_id TEXT NOT NULL,
                    created_at INTEGER NOT NULL,
                    PRIMARY KEY (portal_id, profile_id, item_type, external_id),
                    FOREIGN KEY (profile_id) REFERENCES profiles(id) ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT OR IGNORE INTO favorites (portal_id, profile_id, item_type, external_id, created_at)
                SELECT '', profile_id, item_type, external_id, created_at FROM favorites_v2
                """.trimIndent()
            )
            db.execSQL("DROP TABLE favorites_v2")
        }

        if (tableExists(db, "watch_progress") &&
            (!columnExists(db, "watch_progress", "portal_id") || !columnExists(db, "watch_progress", "content_key"))
        ) {
            db.execSQL("ALTER TABLE watch_progress RENAME TO watch_progress_v2")
            db.execSQL(
                """
                CREATE TABLE watch_progress (
                    portal_id TEXT NOT NULL DEFAULT '',
                    profile_id INTEGER NOT NULL,
                    item_type TEXT NOT NULL CHECK (item_type IN ('live', 'movie', 'episode')),
                    external_id TEXT NOT NULL,
                    series_external_id TEXT NOT NULL DEFAULT '',
                    season_num INTEGER,
                    episode_num INTEGER,
                    title TEXT NOT NULL DEFAULT '',
                    poster TEXT NOT NULL DEFAULT '',
                    position_sec INTEGER NOT NULL DEFAULT 0,
                    duration_sec INTEGER NOT NULL DEFAULT 0,
                    completed INTEGER NOT NULL DEFAULT 0,
                    content_key TEXT NOT NULL DEFAULT '',
                    tmdb_id INTEGER,
                    updated_at INTEGER NOT NULL,
                    PRIMARY KEY (portal_id, profile_id, item_type, external_id),
                    FOREIGN KEY (profile_id) REFERENCES profiles(id) ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_progress_recent ON watch_progress(portal_id, profile_id, updated_at DESC)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_progress_content_key ON watch_progress(profile_id, item_type, content_key, updated_at DESC)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_progress_tmdb ON watch_progress(profile_id, item_type, tmdb_id, updated_at DESC)"
            )

            db.compileStatement(
                """
                INSERT OR IGNORE INTO watch_progress (
                    portal_id, profile_id, item_type, external_id, series_external_id,
                    season_num, episode_num, title, poster, position_sec, duration_sec,
                    completed, content_key, tmdb_id, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent()
            ).use { stmt ->
                db.rawQuery(
                    """
                    SELECT profile_id, item_type, external_id, series_external_id,
                           season_num, episode_num, title, poster, position_sec,
                           duration_sec, completed, updated_at
                    FROM watch_progress_v2
                    """.trimIndent(),
                    null
                ).use { c ->
                    while (c.moveToNext()) {
                        val itemType = c.getString(1)
                        val seasonNum = if (c.isNull(4)) null else c.getInt(4)
                        val episodeNum = if (c.isNull(5)) null else c.getInt(5)
                        val title = c.getString(6).orEmpty()
                        val (cleanTitle, year) = TitleCleaner.cleanMediaTitle(title)
                        val contentKey = TitleCleaner.buildContentKey(
                            itemType = itemType,
                            cleanTitle = cleanTitle,
                            year = year,
                            seriesTitle = title.substringBefore("•").trim(),
                            seasonNum = seasonNum,
                            episodeNum = episodeNum,
                            tmdbId = null
                        )
                        stmt.clearBindings()
                        stmt.bindString(1, "")
                        stmt.bindLong(2, c.getLong(0))
                        stmt.bindString(3, itemType)
                        stmt.bindString(4, c.getString(2))
                        stmt.bindString(5, c.getString(3).orEmpty())
                        if (seasonNum != null) stmt.bindLong(6, seasonNum.toLong()) else stmt.bindNull(6)
                        if (episodeNum != null) stmt.bindLong(7, episodeNum.toLong()) else stmt.bindNull(7)
                        stmt.bindString(8, title)
                        stmt.bindString(9, c.getString(7).orEmpty())
                        stmt.bindLong(10, c.getLong(8))
                        stmt.bindLong(11, c.getLong(9))
                        stmt.bindLong(12, c.getLong(10))
                        stmt.bindString(13, contentKey)
                        stmt.bindNull(14)
                        stmt.bindLong(15, c.getLong(11))
                        stmt.executeInsert()
                    }
                }
            }
            db.execSQL("DROP TABLE watch_progress_v2")
        }

        // Recreate pure portal cache tables cleanly with portal_id & sync_gen
        db.execSQL("DROP TABLE IF EXISTS search_fts")
        db.execSQL("DROP TABLE IF EXISTS category_sync_state")
        db.execSQL("DROP TABLE IF EXISTS series_episodes")
        db.execSQL("DROP TABLE IF EXISTS vod_items")
        db.execSQL("DROP TABLE IF EXISTS epg_programs")
        db.execSQL("DROP TABLE IF EXISTS channels")
        db.execSQL("DROP TABLE IF EXISTS categories")

        createUserTablesV3(db)
        createCatalogTablesV3(db)
        ensureDefaultProfile(db)
    }

    private fun ensureDefaultProfile(db: SQLiteDatabase) {
        db.execSQL(
            "INSERT OR IGNORE INTO profiles (id, name, avatar_color, created_at) VALUES (1, 'Home', '#E50914', ?)",
            arrayOf(nowSec())
        )
    }

    private fun tableExists(db: SQLiteDatabase, tableName: String): Boolean =
        db.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ? LIMIT 1",
            arrayOf(tableName)
        ).use { it.moveToFirst() }

    private fun columnExists(db: SQLiteDatabase, tableName: String, columnName: String): Boolean {
        db.rawQuery("PRAGMA table_info($tableName)", null).use { c ->
            while (c.moveToNext()) {
                if (c.getString(1).equals(columnName, ignoreCase = true)) return true
            }
        }
        return false
    }

    /**
     * Associates legacy v2 user rows (saved with portal_id = '') with the first active portal ID.
     */
    fun migrateLegacyEmptyPortalData(portalId: String) {
        val target = portalId.trim()
        if (target.isEmpty()) return
        synchronized(writeLock) {
            val db = writableDatabase
            db.beginTransaction()
            try {
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO favorites (portal_id, profile_id, item_type, external_id, created_at)
                    SELECT ?, profile_id, item_type, external_id, created_at
                    FROM favorites
                    WHERE portal_id = ''
                    """.trimIndent(),
                    arrayOf(target)
                )
                db.delete("favorites", "portal_id = ''", null)

                db.execSQL(
                    """
                    INSERT OR IGNORE INTO watch_progress (
                        portal_id, profile_id, item_type, external_id, series_external_id,
                        season_num, episode_num, title, poster, position_sec, duration_sec,
                        completed, content_key, tmdb_id, updated_at
                    )
                    SELECT ?, profile_id, item_type, external_id, series_external_id,
                           season_num, episode_num, title, poster, position_sec, duration_sec,
                           completed, content_key, tmdb_id, updated_at
                    FROM watch_progress
                    WHERE portal_id = ''
                    """.trimIndent(),
                    arrayOf(target)
                )
                db.delete("watch_progress", "portal_id = ''", null)

                db.execSQL(
                    """
                    INSERT OR IGNORE INTO category_prefs (portal_id, kind, external_id, hidden, pinned, sort_order)
                    SELECT ?, kind, external_id, hidden, pinned, sort_order
                    FROM category_prefs
                    WHERE portal_id = ''
                    """.trimIndent(),
                    arrayOf(target)
                )
                db.delete("category_prefs", "portal_id = ''", null)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    private data class PreservedTmdb(
        val poster: String,
        val backdrop: String,
        val overview: String,
        val rating: Double,
        val runtimeMin: Int,
        val genresJson: String,
        val director: String,
        val actors: String,
        val trailerKey: String,
        val tmdbId: Int?,
        val year: Int?
    )

    fun replaceCatalog(
        categories: List<Category>,
        channels: List<ChannelItem>,
        epgPrograms: List<EpgProgram>,
        movies: List<VodItem>,
        series: List<VodItem>,
        episodes: List<EpisodeItem>,
        portalId: String = "",
        syncGen: Long = 0L
    ) {
        synchronized(writeLock) {
            val db = writableDatabase
            val now = nowSec()
            db.beginTransaction()
            try {
                val preserved = HashMap<Pair<String, String>, PreservedTmdb>()
                db.rawQuery(
                    """
                    SELECT kind, external_id, poster, backdrop, overview, rating, runtime_min,
                           genres, director, actors, trailer_key, tmdb_id, year
                    FROM vod_items
                    WHERE portal_id = ? AND tmdb_enriched = 1
                    """.trimIndent(),
                    arrayOf(portalId)
                ).use { c ->
                    while (c.moveToNext()) {
                        val key = c.getString(0) to c.getString(1)
                        preserved[key] = PreservedTmdb(
                            poster = c.getString(2).orEmpty(),
                            backdrop = c.getString(3).orEmpty(),
                            overview = c.getString(4).orEmpty(),
                            rating = c.getDouble(5),
                            runtimeMin = c.getInt(6),
                            genresJson = c.getString(7).orEmpty().ifBlank { "[]" },
                            director = c.getString(8).orEmpty(),
                            actors = c.getString(9).orEmpty(),
                            trailerKey = c.getString(10).orEmpty(),
                            tmdbId = if (c.isNull(11)) null else c.getInt(11),
                            year = if (c.isNull(12)) null else c.getInt(12)
                        )
                    }
                }

                val pArgs = arrayOf(portalId)
                db.delete("categories", "portal_id = ?", pArgs)
                db.compileStatement(
                    """
                    INSERT OR REPLACE INTO categories (
                        portal_id, kind, external_id, title, alias, censored, sort_order, sync_gen
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent()
                ).use { stmt ->
                    categories.forEachIndexed { index, cat ->
                        stmt.clearBindings()
                        stmt.bindString(1, portalId)
                        stmt.bindString(2, cat.kind)
                        stmt.bindString(3, cat.externalId)
                        stmt.bindString(4, cat.title)
                        stmt.bindString(5, cat.alias)
                        stmt.bindLong(6, if (cat.censored) 1L else 0L)
                        stmt.bindLong(7, index.toLong())
                        stmt.bindLong(8, syncGen)
                        stmt.executeInsert()
                    }
                }

                db.delete("channels", "portal_id = ?", pArgs)
                db.compileStatement(
                    """
                    INSERT OR REPLACE INTO channels (
                        portal_id, external_id, number, name, category_external_id, cmd, logo,
                        hd, censored, epg_id, sync_gen, updated_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent()
                ).use { stmt ->
                    for (ch in channels) {
                        stmt.clearBindings()
                        stmt.bindString(1, portalId)
                        stmt.bindString(2, ch.externalId)
                        stmt.bindLong(3, ch.number.toLong())
                        stmt.bindString(4, ch.name)
                        stmt.bindString(5, ch.categoryExternalId)
                        stmt.bindString(6, ch.cmd)
                        stmt.bindString(7, ch.logo)
                        stmt.bindLong(8, if (ch.hd) 1L else 0L)
                        stmt.bindLong(9, if (ch.censored) 1L else 0L)
                        stmt.bindString(10, ch.externalId)
                        stmt.bindLong(11, syncGen)
                        stmt.bindLong(12, now)
                        stmt.executeInsert()
                    }
                }

                db.delete("epg_programs", "portal_id = ?", pArgs)
                db.compileStatement(
                    """
                    INSERT OR REPLACE INTO epg_programs (
                        portal_id, channel_external_id, start_ts, end_ts, title, description, category
                    ) VALUES (?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent()
                ).use { stmt ->
                    for (epg in epgPrograms) {
                        stmt.clearBindings()
                        stmt.bindString(1, portalId)
                        stmt.bindString(2, epg.channelExternalId)
                        stmt.bindLong(3, epg.startTs)
                        stmt.bindLong(4, epg.endTs)
                        stmt.bindString(5, epg.title)
                        stmt.bindString(6, epg.description)
                        stmt.bindString(7, epg.category)
                        stmt.executeInsert()
                    }
                }

                db.delete("vod_items", "portal_id = ?", pArgs)
                db.compileStatement(
                    """
                    INSERT OR REPLACE INTO vod_items (
                        portal_id, external_id, kind, title, clean_title, year, category_external_id, cmd,
                        poster, backdrop, overview, rating, runtime_min, genres, director, actors,
                        trailer_key, tmdb_id, tmdb_enriched, added_at, censored, source_type,
                        embedded_episodes, sync_gen, updated_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent()
                ).use { stmt ->
                    for (vod in movies + series) {
                        bindVodInsertStatement(
                            stmt = stmt,
                            portalId = portalId,
                            vod = vod,
                            saved = preserved[vod.kind to vod.externalId],
                            syncGen = syncGen,
                            now = now
                        )
                        stmt.executeInsert()
                    }
                }

                db.delete("series_episodes", "portal_id = ?", pArgs)
                insertEpisodes(db, episodes, portalId)
                db.delete("category_sync_state", "portal_id = ?", pArgs)

                rebuildSearchIndexInternal(db, portalId)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    fun upsertCategories(
        categories: List<Category>,
        portalId: String = "",
        syncGen: Long = 0L
    ) {
        if (categories.isEmpty()) return
        synchronized(writeLock) {
            val db = writableDatabase
            db.beginTransaction()
            try {
                val perKindOrder = HashMap<String, Int>()
                db.compileStatement(
                    """
                    INSERT OR REPLACE INTO categories (
                        portal_id, kind, external_id, title, alias, censored, sort_order, sync_gen
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent()
                ).use { stmt ->
                    for (cat in categories) {
                        val order = perKindOrder[cat.kind] ?: 0
                        perKindOrder[cat.kind] = order + 1
                        stmt.clearBindings()
                        stmt.bindString(1, portalId)
                        stmt.bindString(2, cat.kind)
                        stmt.bindString(3, cat.externalId)
                        stmt.bindString(4, cat.title)
                        stmt.bindString(5, cat.alias)
                        stmt.bindLong(6, if (cat.censored) 1L else 0L)
                        stmt.bindLong(7, order.toLong())
                        stmt.bindLong(8, syncGen)
                        stmt.executeInsert()
                    }
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    fun pruneStaleCategories(portalId: String, kind: String, minSyncGen: Long): Int {
        if (minSyncGen <= 0L) return 0
        synchronized(writeLock) {
            val db = writableDatabase
            return db.delete(
                "categories",
                "portal_id = ? AND kind = ? AND sync_gen < ?",
                arrayOf(portalId, kind, minSyncGen.toString())
            )
        }
    }

    fun upsertChannelsChunk(
        channels: List<ChannelItem>,
        portalId: String = "",
        syncGen: Long = 0L
    ) {
        if (channels.isEmpty()) return
        synchronized(writeLock) {
            val db = writableDatabase
            val now = nowSec()
            db.beginTransaction()
            try {
                db.compileStatement(
                    """
                    INSERT OR REPLACE INTO channels (
                        portal_id, external_id, number, name, category_external_id, cmd, logo,
                        hd, censored, epg_id, sync_gen, updated_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent()
                ).use { stmt ->
                    for (ch in channels) {
                        stmt.clearBindings()
                        stmt.bindString(1, portalId)
                        stmt.bindString(2, ch.externalId)
                        stmt.bindLong(3, ch.number.toLong())
                        stmt.bindString(4, ch.name)
                        stmt.bindString(5, ch.categoryExternalId)
                        stmt.bindString(6, ch.cmd)
                        stmt.bindString(7, ch.logo)
                        stmt.bindLong(8, if (ch.hd) 1L else 0L)
                        stmt.bindLong(9, if (ch.censored) 1L else 0L)
                        stmt.bindString(10, ch.externalId)
                        stmt.bindLong(11, syncGen)
                        stmt.bindLong(12, now)
                        stmt.executeInsert()
                    }
                }

                // Incrementally update FTS4 rows for this chunk (channel titles + category title only; no EPG)
                val catTitles = loadCategoryTitleMap(
                    db = db,
                    portalId = portalId,
                    kind = "live",
                    categoryIds = channels.mapNotNull { it.categoryExternalId.takeIf(String::isNotBlank) }.distinct()
                )
                val extIds = channels.map { it.externalId }.distinct()
                deleteFtsRows(db, portalId, "live", extIds)

                db.compileStatement(
                    "INSERT INTO search_fts (portal_id, item_type, external_id, title, genres) VALUES (?, ?, ?, ?, ?)"
                ).use { stmt ->
                    val seen = HashSet<String>(channels.size)
                    for (ch in channels) {
                        if (!seen.add(ch.externalId)) continue
                        val catTitle = catTitles[ch.categoryExternalId].orEmpty()
                        stmt.clearBindings()
                        stmt.bindString(1, portalId)
                        stmt.bindString(2, "live")
                        stmt.bindString(3, ch.externalId)
                        stmt.bindString(4, ch.name)
                        stmt.bindString(5, catTitle)
                        stmt.executeInsert()
                    }
                }

                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    fun pruneStaleChannels(portalId: String, minSyncGen: Long): Int {
        if (minSyncGen <= 0L) return 0
        synchronized(writeLock) {
            val db = writableDatabase
            db.beginTransaction()
            try {
                val staleIds = ArrayList<String>()
                db.rawQuery(
                    "SELECT external_id FROM channels WHERE portal_id = ? AND sync_gen < ?",
                    arrayOf(portalId, minSyncGen.toString())
                ).use { c ->
                    while (c.moveToNext()) staleIds.add(c.getString(0))
                }
                if (staleIds.isNotEmpty()) {
                    deleteFtsRows(db, portalId, "live", staleIds)
                }
                val deleted = db.delete(
                    "channels",
                    "portal_id = ? AND sync_gen < ?",
                    arrayOf(portalId, minSyncGen.toString())
                )
                db.setTransactionSuccessful()
                return deleted
            } finally {
                db.endTransaction()
            }
        }
    }

    fun upsertVodChunk(
        items: List<VodItem>,
        portalId: String = "",
        syncGen: Long = 0L
    ) {
        if (items.isEmpty()) return
        synchronized(writeLock) {
            val db = writableDatabase
            val now = nowSec()
            db.beginTransaction()
            try {
                val byKind = items.groupBy { it.kind }
                for ((kind, kindItems) in byKind) {
                    val distinctIds = kindItems.map { it.externalId }.distinct()
                    val preserved = loadPreservedTmdbForIds(db, portalId, kind, distinctIds)

                    db.compileStatement(
                        """
                        INSERT OR REPLACE INTO vod_items (
                            portal_id, external_id, kind, title, clean_title, year, category_external_id, cmd,
                            poster, backdrop, overview, rating, runtime_min, genres, director, actors,
                            trailer_key, tmdb_id, tmdb_enriched, added_at, censored, source_type,
                            embedded_episodes, sync_gen, updated_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """.trimIndent()
                    ).use { stmt ->
                        for (vod in kindItems) {
                            bindVodInsertStatement(
                                stmt = stmt,
                                portalId = portalId,
                                vod = vod,
                                saved = preserved[vod.externalId],
                                syncGen = syncGen,
                                now = now
                            )
                            stmt.executeInsert()
                        }
                    }

                    refreshVodSearchFtsInternal(db, portalId, kind, distinctIds)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    fun pruneStaleVodItems(portalId: String, kind: String, minSyncGen: Long): Int {
        if (minSyncGen <= 0L) return 0
        synchronized(writeLock) {
            val db = writableDatabase
            db.beginTransaction()
            try {
                val staleIds = ArrayList<String>()
                db.rawQuery(
                    "SELECT external_id FROM vod_items WHERE portal_id = ? AND kind = ? AND sync_gen < ?",
                    arrayOf(portalId, kind, minSyncGen.toString())
                ).use { c ->
                    while (c.moveToNext()) staleIds.add(c.getString(0))
                }
                if (staleIds.isNotEmpty()) {
                    deleteFtsRows(db, portalId, kind, staleIds)
                }
                val deleted = db.delete(
                    "vod_items",
                    "portal_id = ? AND kind = ? AND sync_gen < ?",
                    arrayOf(portalId, kind, minSyncGen.toString())
                )
                db.setTransactionSuccessful()
                return deleted
            } finally {
                db.endTransaction()
            }
        }
    }

    private fun bindVodInsertStatement(
        stmt: android.database.sqlite.SQLiteStatement,
        portalId: String,
        vod: VodItem,
        saved: PreservedTmdb?,
        syncGen: Long,
        now: Long
    ) {
        val useTmdb = saved != null || vod.tmdbEnriched
        val yearVal = saved?.year ?: vod.year
        val poster = saved?.poster?.ifBlank { vod.poster } ?: vod.poster
        val backdrop = saved?.backdrop?.ifBlank { vod.backdrop } ?: vod.backdrop
        val overview = saved?.overview?.ifBlank { vod.overview } ?: vod.overview
        val rating = if (saved != null && saved.rating > 0.0) saved.rating else vod.rating
        val runtimeMin = if (saved != null && saved.runtimeMin > 0) saved.runtimeMin else vod.runtimeMin
        val genresJson = if (saved != null && saved.genresJson != "[]") {
            saved.genresJson
        } else {
            encodeGenres(vod.genres)
        }
        val director = saved?.director?.ifBlank { vod.director } ?: vod.director
        val actors = saved?.actors?.ifBlank { vod.actors } ?: vod.actors
        val trailerKey = saved?.trailerKey?.ifBlank { vod.trailerKey } ?: vod.trailerKey
        val tmdbId = saved?.tmdbId ?: vod.tmdbId

        stmt.clearBindings()
        stmt.bindString(1, portalId)
        stmt.bindString(2, vod.externalId)
        stmt.bindString(3, vod.kind)
        stmt.bindString(4, vod.title)
        stmt.bindString(5, vod.cleanTitle.ifBlank { vod.title })
        if (yearVal != null) stmt.bindLong(6, yearVal.toLong()) else stmt.bindNull(6)
        stmt.bindString(7, vod.categoryExternalId)
        stmt.bindString(8, vod.cmd)
        stmt.bindString(9, poster)
        stmt.bindString(10, backdrop)
        stmt.bindString(11, overview)
        stmt.bindDouble(12, rating)
        stmt.bindLong(13, runtimeMin.toLong())
        stmt.bindString(14, genresJson)
        stmt.bindString(15, director)
        stmt.bindString(16, actors)
        stmt.bindString(17, trailerKey)
        if (tmdbId != null) stmt.bindLong(18, tmdbId.toLong()) else stmt.bindNull(18)
        stmt.bindLong(19, if (useTmdb) 1L else 0L)
        stmt.bindLong(20, vod.addedAt)
        stmt.bindLong(21, if (vod.censored) 1L else 0L)
        stmt.bindString(22, vod.sourceType)
        stmt.bindString(23, encodeIntList(vod.embeddedEpisodes))
        stmt.bindLong(24, syncGen)
        stmt.bindLong(25, now)
    }

    fun upsertEpgChunk(
        programs: List<EpgProgram>,
        pruneBeforeTs: Long = nowSec() - 3600L,
        portalId: String = ""
    ) {
        synchronized(writeLock) {
            val db = writableDatabase
            db.beginTransaction()
            try {
                if (pruneBeforeTs > 0L) {
                    db.delete(
                        "epg_programs",
                        "portal_id = ? AND end_ts < ?",
                        arrayOf(portalId, pruneBeforeTs.toString())
                    )
                }
                if (programs.isNotEmpty()) {
                    db.compileStatement(
                        """
                        INSERT OR REPLACE INTO epg_programs (
                            portal_id, channel_external_id, start_ts, end_ts, title, description, category
                        ) VALUES (?, ?, ?, ?, ?, ?, ?)
                        """.trimIndent()
                    ).use { stmt ->
                        for (epg in programs) {
                            stmt.clearBindings()
                            stmt.bindString(1, portalId)
                            stmt.bindString(2, epg.channelExternalId)
                            stmt.bindLong(3, epg.startTs)
                            stmt.bindLong(4, epg.endTs)
                            stmt.bindString(5, epg.title)
                            stmt.bindString(6, epg.description)
                            stmt.bindString(7, epg.category)
                            stmt.executeInsert()
                        }
                    }
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    fun getCategorySyncState(
        kind: String,
        categoryExternalId: String,
        portalId: String = ""
    ): CategorySyncState? {
        val db = readableDatabase
        val catKey = categoryExternalId.trim().ifEmpty { "*" }
        return db.rawQuery(
            """
            SELECT kind, category_external_id, next_page, total_items, has_more, last_synced_at
            FROM category_sync_state
            WHERE portal_id = ? AND kind = ? AND category_external_id = ?
            LIMIT 1
            """.trimIndent(),
            arrayOf(portalId, kind, catKey)
        ).use { c ->
            if (!c.moveToFirst()) return null
            CategorySyncState(
                kind = c.getString(0),
                categoryExternalId = c.getString(1),
                nextPage = c.getInt(2).coerceAtLeast(1),
                totalItems = c.getInt(3).coerceAtLeast(0),
                hasMore = c.getInt(4) != 0,
                lastSyncedAt = c.getLong(5)
            )
        }
    }

    fun saveCategorySyncState(state: CategorySyncState, portalId: String = "") {
        saveCategorySyncState(
            kind = state.kind,
            categoryExternalId = state.categoryExternalId,
            nextPage = state.nextPage,
            totalItems = state.totalItems,
            hasMore = state.hasMore,
            lastSyncedAt = state.lastSyncedAt.takeIf { it > 0L } ?: nowSec(),
            portalId = portalId
        )
    }

    fun saveCategorySyncState(
        kind: String,
        categoryExternalId: String,
        nextPage: Int,
        totalItems: Int,
        hasMore: Boolean,
        lastSyncedAt: Long = nowSec(),
        portalId: String = ""
    ) {
        synchronized(writeLock) {
            val db = writableDatabase
            val catKey = categoryExternalId.trim().ifEmpty { "*" }
            val values = ContentValues().apply {
                put("portal_id", portalId)
                put("kind", kind)
                put("category_external_id", catKey)
                put("next_page", nextPage.coerceAtLeast(1))
                put("total_items", totalItems.coerceAtLeast(0))
                put("has_more", if (hasMore) 1 else 0)
                put("last_synced_at", lastSyncedAt)
            }
            db.insertWithOnConflict("category_sync_state", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    // ---- 150+ Group Manager (category_prefs) ----

    fun getAllCategoriesForManagement(
        kind: String,
        portalId: String = "",
        includeAdult: Boolean = false
    ): List<Category> {
        val db = readableDatabase
        val adultFlag = if (includeAdult) "1" else "0"
        val out = ArrayList<Category>()
        val sql = if (kind == "live") {
            """
            SELECT cat.kind, cat.external_id, cat.title, cat.alias,
                   COUNT(ch.id) AS item_count,
                   cat.censored,
                   COALESCE(cp.hidden, 0) AS is_hidden,
                   COALESCE(cp.pinned, 0) AS is_pinned,
                   COALESCE(cp.sort_order, cat.sort_order) AS eff_order
            FROM categories cat
            LEFT JOIN category_prefs cp
              ON cp.portal_id = cat.portal_id AND cp.kind = cat.kind AND cp.external_id = cat.external_id
            LEFT JOIN channels ch
              ON ch.portal_id = cat.portal_id AND ch.category_external_id = cat.external_id
            WHERE cat.portal_id = ?
              AND cat.kind = 'live'
              AND (? = '1' OR cat.censored = 0)
            GROUP BY cat.id
            ORDER BY COALESCE(cp.pinned, 0) DESC, COALESCE(cp.hidden, 0) ASC, cat.sort_order ASC, cat.title COLLATE NOCASE ASC
            """.trimIndent()
        } else {
            """
            SELECT cat.kind, cat.external_id, cat.title, cat.alias,
                   COUNT(v.id) AS item_count,
                   cat.censored,
                   COALESCE(cp.hidden, 0) AS is_hidden,
                   COALESCE(cp.pinned, 0) AS is_pinned,
                   COALESCE(cp.sort_order, cat.sort_order) AS eff_order
            FROM categories cat
            LEFT JOIN category_prefs cp
              ON cp.portal_id = cat.portal_id AND cp.kind = cat.kind AND cp.external_id = cat.external_id
            LEFT JOIN vod_items v
              ON v.portal_id = cat.portal_id AND v.kind = cat.kind AND v.category_external_id = cat.external_id
            WHERE cat.portal_id = ?
              AND cat.kind = ?
              AND (? = '1' OR cat.censored = 0)
            GROUP BY cat.id
            ORDER BY COALESCE(cp.pinned, 0) DESC, COALESCE(cp.hidden, 0) ASC, cat.sort_order ASC, cat.title COLLATE NOCASE ASC
            """.trimIndent()
        }
        val args = if (kind == "live") arrayOf(portalId, adultFlag) else arrayOf(portalId, kind, adultFlag)
        db.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                out.add(
                    Category(
                        kind = c.getString(0),
                        externalId = c.getString(1),
                        title = c.getString(2),
                        alias = c.getString(3).orEmpty(),
                        count = c.getInt(4),
                        censored = c.getInt(5) != 0,
                        hidden = c.getInt(6) != 0,
                        pinned = c.getInt(7) != 0,
                        sortOrder = c.getInt(8)
                    )
                )
            }
        }
        return out
    }

    fun setCategoryHidden(portalId: String, kind: String, externalId: String, hidden: Boolean) {
        synchronized(writeLock) {
            val db = writableDatabase
            val (curPinned, curOrder) = readCategoryPrefState(db, portalId, kind, externalId)
            val values = ContentValues().apply {
                put("portal_id", portalId)
                put("kind", kind)
                put("external_id", externalId)
                put("hidden", if (hidden) 1 else 0)
                put("pinned", curPinned)
                put("sort_order", curOrder)
            }
            db.insertWithOnConflict("category_prefs", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    fun setCategoryPinned(portalId: String, kind: String, externalId: String, pinned: Boolean) {
        synchronized(writeLock) {
            val db = writableDatabase
            val (curHidden, curOrder) = readCategoryPrefHiddenOrder(db, portalId, kind, externalId)
            val values = ContentValues().apply {
                put("portal_id", portalId)
                put("kind", kind)
                put("external_id", externalId)
                put("hidden", curHidden)
                put("pinned", if (pinned) 1 else 0)
                put("sort_order", curOrder)
            }
            db.insertWithOnConflict("category_prefs", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    fun hideAllCategories(portalId: String, kind: String) {
        synchronized(writeLock) {
            val db = writableDatabase
            db.beginTransaction()
            try {
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO category_prefs (portal_id, kind, external_id, hidden, pinned, sort_order)
                    SELECT c.portal_id, c.kind, c.external_id, 1,
                           COALESCE(cp.pinned, 0),
                           COALESCE(cp.sort_order, c.sort_order)
                    FROM categories c
                    LEFT JOIN category_prefs cp
                      ON cp.portal_id = c.portal_id AND cp.kind = c.kind AND cp.external_id = c.external_id
                    WHERE c.portal_id = ? AND c.kind = ?
                    """.trimIndent(),
                    arrayOf(portalId, kind)
                )
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    fun showAllCategories(portalId: String, kind: String) {
        synchronized(writeLock) {
            val db = writableDatabase
            val values = ContentValues().apply { put("hidden", 0) }
            db.update(
                "category_prefs",
                values,
                "portal_id = ? AND kind = ?",
                arrayOf(portalId, kind)
            )
        }
    }

    fun setVisibleCategories(portalId: String, kind: String, visibleIds: Set<String>) {
        synchronized(writeLock) {
            val db = writableDatabase
            db.beginTransaction()
            try {
                val existing = HashMap<String, Pair<Int, Int>>()
                db.rawQuery(
                    """
                    SELECT c.external_id, COALESCE(cp.pinned, 0), COALESCE(cp.sort_order, c.sort_order)
                    FROM categories c
                    LEFT JOIN category_prefs cp
                      ON cp.portal_id = c.portal_id AND cp.kind = c.kind AND cp.external_id = c.external_id
                    WHERE c.portal_id = ? AND c.kind = ?
                    """.trimIndent(),
                    arrayOf(portalId, kind)
                ).use { c ->
                    while (c.moveToNext()) {
                        existing[c.getString(0)] = c.getInt(1) to c.getInt(2)
                    }
                }

                db.compileStatement(
                    """
                    INSERT OR REPLACE INTO category_prefs (
                        portal_id, kind, external_id, hidden, pinned, sort_order
                    ) VALUES (?, ?, ?, ?, ?, ?)
                    """.trimIndent()
                ).use { stmt ->
                    for ((extId, meta) in existing) {
                        stmt.clearBindings()
                        stmt.bindString(1, portalId)
                        stmt.bindString(2, kind)
                        stmt.bindString(3, extId)
                        stmt.bindLong(4, if (extId in visibleIds) 0L else 1L)
                        stmt.bindLong(5, meta.first.toLong())
                        stmt.bindLong(6, meta.second.toLong())
                        stmt.executeInsert()
                    }
                    for (extId in visibleIds) {
                        if (extId !in existing) {
                            stmt.clearBindings()
                            stmt.bindString(1, portalId)
                            stmt.bindString(2, kind)
                            stmt.bindString(3, extId)
                            stmt.bindLong(4, 0L)
                            stmt.bindLong(5, 0L)
                            stmt.bindLong(6, 0L)
                            stmt.executeInsert()
                        }
                    }
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    private fun readCategoryPrefState(
        db: SQLiteDatabase,
        portalId: String,
        kind: String,
        externalId: String
    ): Pair<Int, Int> {
        return db.rawQuery(
            "SELECT pinned, sort_order FROM category_prefs WHERE portal_id = ? AND kind = ? AND external_id = ? LIMIT 1",
            arrayOf(portalId, kind, externalId)
        ).use { c ->
            if (c.moveToFirst()) c.getInt(0) to c.getInt(1) else 0 to 0
        }
    }

    private fun readCategoryPrefHiddenOrder(
        db: SQLiteDatabase,
        portalId: String,
        kind: String,
        externalId: String
    ): Pair<Int, Int> {
        return db.rawQuery(
            "SELECT hidden, sort_order FROM category_prefs WHERE portal_id = ? AND kind = ? AND external_id = ? LIMIT 1",
            arrayOf(portalId, kind, externalId)
        ).use { c ->
            if (c.moveToFirst()) c.getInt(0) to c.getInt(1) else 0 to 0
        }
    }

    fun clearMetadataCache(portalId: String? = null) {
        synchronized(writeLock) {
            val db = writableDatabase
            db.beginTransaction()
            try {
                // Preserves profiles, favorites, watch_progress, and category_prefs
                val scope = portalId?.trim()?.takeIf { it.isNotEmpty() }
                if (scope != null) {
                    val args = arrayOf(scope)
                    db.delete("categories", "portal_id = ?", args)
                    db.delete("channels", "portal_id = ?", args)
                    db.delete("epg_programs", "portal_id = ?", args)
                    db.delete("vod_items", "portal_id = ?", args)
                    db.delete("series_episodes", "portal_id = ?", args)
                    db.delete("search_fts", "portal_id = ?", args)
                    db.delete("category_sync_state", "portal_id = ?", args)
                } else {
                    db.delete("categories", null, null)
                    db.delete("channels", null, null)
                    db.delete("epg_programs", null, null)
                    db.delete("vod_items", null, null)
                    db.delete("series_episodes", null, null)
                    db.delete("search_fts", null, null)
                    db.delete("category_sync_state", null, null)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    fun refreshVodSearchFts(
        kind: String,
        externalIds: List<String>,
        portalId: String = ""
    ) {
        if (externalIds.isEmpty()) return
        synchronized(writeLock) {
            val db = writableDatabase
            db.beginTransaction()
            try {
                refreshVodSearchFtsInternal(db, portalId, kind, externalIds.distinct())
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    private fun loadPreservedTmdbForIds(
        db: SQLiteDatabase,
        portalId: String,
        kind: String,
        externalIds: List<String>
    ): Map<String, PreservedTmdb> {
        if (externalIds.isEmpty()) return emptyMap()
        val preserved = HashMap<String, PreservedTmdb>()
        for (chunk in externalIds.chunked(SQLITE_IN_CHUNK)) {
            val placeholders = chunk.joinToString(",") { "?" }
            val args = ArrayList<String>(chunk.size + 2).apply {
                add(portalId)
                add(kind)
                addAll(chunk)
            }.toTypedArray()
            db.rawQuery(
                """
                SELECT external_id, poster, backdrop, overview, rating, runtime_min,
                       genres, director, actors, trailer_key, tmdb_id, year
                FROM vod_items
                WHERE portal_id = ? AND kind = ? AND external_id IN ($placeholders) AND tmdb_enriched = 1
                """.trimIndent(),
                args
            ).use { c ->
                while (c.moveToNext()) {
                    preserved[c.getString(0)] = PreservedTmdb(
                        poster = c.getString(1).orEmpty(),
                        backdrop = c.getString(2).orEmpty(),
                        overview = c.getString(3).orEmpty(),
                        rating = c.getDouble(4),
                        runtimeMin = c.getInt(5),
                        genresJson = c.getString(6).orEmpty().ifBlank { "[]" },
                        director = c.getString(7).orEmpty(),
                        actors = c.getString(8).orEmpty(),
                        trailerKey = c.getString(9).orEmpty(),
                        tmdbId = if (c.isNull(10)) null else c.getInt(10),
                        year = if (c.isNull(11)) null else c.getInt(11)
                    )
                }
            }
        }
        return preserved
    }

    private fun loadCategoryTitleMap(
        db: SQLiteDatabase,
        portalId: String,
        kind: String,
        categoryIds: List<String>
    ): Map<String, String> {
        if (categoryIds.isEmpty()) return emptyMap()
        val out = HashMap<String, String>(categoryIds.size)
        for (chunk in categoryIds.chunked(SQLITE_IN_CHUNK)) {
            val placeholders = chunk.joinToString(",") { "?" }
            val args = ArrayList<String>(chunk.size + 2).apply {
                add(portalId)
                add(kind)
                addAll(chunk)
            }.toTypedArray()
            db.rawQuery(
                "SELECT external_id, title FROM categories WHERE portal_id = ? AND kind = ? AND external_id IN ($placeholders)",
                args
            ).use { c ->
                while (c.moveToNext()) {
                    out[c.getString(0)] = c.getString(1).orEmpty()
                }
            }
        }
        return out
    }

    private fun deleteFtsRows(
        db: SQLiteDatabase,
        portalId: String,
        itemType: String,
        externalIds: List<String>
    ) {
        if (externalIds.isEmpty()) return
        for (chunk in externalIds.chunked(SQLITE_IN_CHUNK)) {
            val placeholders = chunk.joinToString(",") { "?" }
            val args = ArrayList<String>(chunk.size + 2).apply {
                add(portalId)
                add(itemType)
                addAll(chunk)
            }.toTypedArray()
            db.delete(
                "search_fts",
                "portal_id = ? AND item_type = ? AND external_id IN ($placeholders)",
                args
            )
        }
    }

    private fun refreshVodSearchFtsInternal(
        db: SQLiteDatabase,
        portalId: String,
        kind: String,
        externalIds: List<String>
    ) {
        if (externalIds.isEmpty()) return
        deleteFtsRows(db, portalId, kind, externalIds)

        db.compileStatement(
            "INSERT INTO search_fts (portal_id, item_type, external_id, title, genres) VALUES (?, ?, ?, ?, ?)"
        ).use { stmt ->
            for (chunk in externalIds.chunked(SQLITE_IN_CHUNK)) {
                val placeholders = chunk.joinToString(",") { "?" }
                val args = ArrayList<String>(chunk.size + 2).apply {
                    add(portalId)
                    add(kind)
                    addAll(chunk)
                }.toTypedArray()
                db.rawQuery(
                    """
                    SELECT v.kind, v.external_id, v.title, v.clean_title, v.year, v.genres,
                           COALESCE(cat.title, '') AS category_title
                    FROM vod_items v
                    LEFT JOIN categories cat
                      ON cat.portal_id = v.portal_id
                     AND cat.kind = $VOD_CAT_KIND_EXPR
                     AND cat.external_id = v.category_external_id
                    WHERE v.portal_id = ? AND v.kind = ? AND v.external_id IN ($placeholders)
                    """.trimIndent(),
                    args
                ).use { c ->
                    while (c.moveToNext()) {
                        val rowKind = c.getString(0)
                        val extId = c.getString(1)
                        val title = c.getString(2).orEmpty()
                        val cleanTitle = c.getString(3).orEmpty()
                        val yearStr = if (c.isNull(4)) "" else c.getInt(4).toString()
                        val genresList = decodeGenres(c.getString(5))
                        val catTitle = c.getString(6).orEmpty()

                        val titleText = listOf(title, cleanTitle, yearStr)
                            .filter { it.isNotBlank() }
                            .distinct()
                            .joinToString(" ")
                        val genresText = (genresList + catTitle)
                            .filter { it.isNotBlank() }
                            .distinct()
                            .joinToString(" ")

                        stmt.clearBindings()
                        stmt.bindString(1, portalId)
                        stmt.bindString(2, rowKind)
                        stmt.bindString(3, extId)
                        stmt.bindString(4, titleText)
                        stmt.bindString(5, genresText)
                        stmt.executeInsert()
                    }
                }
            }
        }
    }

    fun upsertSeriesEpisodes(
        seriesExternalId: String,
        episodes: List<EpisodeItem>,
        portalId: String = ""
    ) {
        if (episodes.isEmpty()) return
        synchronized(writeLock) {
            val db = writableDatabase
            db.beginTransaction()
            try {
                db.delete(
                    "series_episodes",
                    "portal_id = ? AND series_external_id = ?",
                    arrayOf(portalId, seriesExternalId)
                )
                insertEpisodes(db, episodes, portalId)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    private fun insertEpisodes(
        db: SQLiteDatabase,
        episodes: List<EpisodeItem>,
        portalId: String
    ) {
        db.compileStatement(
            """
            INSERT OR REPLACE INTO series_episodes (
                portal_id, series_external_id, season_num, episode_num, external_id, title,
                overview, cmd, duration_min, still_url, source_type, season_id
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { stmt ->
            for (ep in episodes) {
                stmt.clearBindings()
                stmt.bindString(1, portalId)
                stmt.bindString(2, ep.seriesExternalId)
                stmt.bindLong(3, ep.seasonNum.toLong())
                stmt.bindLong(4, ep.episodeNum.toLong())
                stmt.bindString(5, ep.externalId)
                stmt.bindString(6, ep.title)
                stmt.bindString(7, ep.overview)
                stmt.bindString(8, ep.cmd)
                stmt.bindLong(9, ep.durationMin.toLong())
                stmt.bindString(10, ep.stillUrl)
                stmt.bindString(11, ep.sourceType)
                stmt.bindString(12, ep.seasonId)
                stmt.executeInsert()
            }
        }
    }

    fun rebuildSearchIndex(portalId: String = ""): Int {
        synchronized(writeLock) {
            val db = writableDatabase
            db.beginTransaction()
            try {
                val count = rebuildSearchIndexInternal(db, portalId)
                db.setTransactionSuccessful()
                return count
            } finally {
                db.endTransaction()
            }
        }
    }

    private fun rebuildSearchIndexInternal(db: SQLiteDatabase, portalId: String): Int {
        db.delete("search_fts", "portal_id = ?", arrayOf(portalId))

        // Index channel titles + category title ONLY (no EPG descriptions)
        db.execSQL(
            """
            INSERT INTO search_fts (portal_id, item_type, external_id, title, genres)
            SELECT
                c.portal_id,
                'live',
                c.external_id,
                c.name,
                COALESCE(cat.title, '')
            FROM channels c
            LEFT JOIN categories cat
              ON cat.portal_id = c.portal_id AND cat.kind = 'live' AND cat.external_id = c.category_external_id
            WHERE c.portal_id = ?
            """.trimIndent(),
            arrayOf(portalId)
        )

        db.compileStatement(
            "INSERT INTO search_fts (portal_id, item_type, external_id, title, genres) VALUES (?, ?, ?, ?, ?)"
        ).use { stmt ->
            db.rawQuery(
                """
                SELECT v.kind, v.external_id, v.title, v.clean_title, v.year, v.genres,
                       COALESCE(cat.title, '') AS category_title
                FROM vod_items v
                LEFT JOIN categories cat
                  ON cat.portal_id = v.portal_id
                 AND cat.kind = $VOD_CAT_KIND_EXPR
                 AND cat.external_id = v.category_external_id
                WHERE v.portal_id = ?
                """.trimIndent(),
                arrayOf(portalId)
            ).use { c ->
                while (c.moveToNext()) {
                    val kind = c.getString(0)
                    val extId = c.getString(1)
                    val title = c.getString(2).orEmpty()
                    val cleanTitle = c.getString(3).orEmpty()
                    val yearStr = if (c.isNull(4)) "" else c.getInt(4).toString()
                    val genresList = decodeGenres(c.getString(5))
                    val catTitle = c.getString(6).orEmpty()

                    val titleText = listOf(title, cleanTitle, yearStr)
                        .filter { it.isNotBlank() }
                        .distinct()
                        .joinToString(" ")
                    val genresText = (genresList + catTitle)
                        .filter { it.isNotBlank() }
                        .distinct()
                        .joinToString(" ")

                    stmt.clearBindings()
                    stmt.bindString(1, portalId)
                    stmt.bindString(2, kind)
                    stmt.bindString(3, extId)
                    stmt.bindString(4, titleText)
                    stmt.bindString(5, genresText)
                    stmt.executeInsert()
                }
            }
        }

        return db.rawQuery(
            "SELECT COUNT(*) FROM search_fts WHERE portal_id = ?",
            arrayOf(portalId)
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    fun getHomePayload(
        profileId: Long = 1L,
        portalId: String = "",
        includeAdult: Boolean = false,
        epgOffsetSec: Long = 0L
    ): HomePayload {
        val db = readableDatabase
        val favSet = loadFavoriteSet(db, portalId, profileId)
        val adultFlag = if (includeAdult) "1" else "0"

        val hero = db.rawQuery(
            """
            SELECT $VOD_SELECT_COLUMNS
            FROM vod_items v
            LEFT JOIN categories cat
              ON cat.portal_id = v.portal_id
             AND cat.kind = $VOD_CAT_KIND_EXPR
             AND cat.external_id = v.category_external_id
            LEFT JOIN category_prefs cp
              ON cp.portal_id = v.portal_id
             AND cp.kind = $VOD_CAT_KIND_EXPR
             AND cp.external_id = v.category_external_id
            WHERE v.portal_id = ?
              AND COALESCE(cp.hidden, 0) = 0
              AND (? = '1' OR (v.censored = 0 AND COALESCE(cat.censored, 0) = 0))
            ORDER BY CASE WHEN v.backdrop != '' THEN 0 ELSE 1 END,
                     v.rating DESC,
                     v.added_at DESC
            LIMIT 1
            """.trimIndent(),
            arrayOf(portalId, adultFlag)
        ).use { c -> if (c.moveToFirst()) readVodItem(c, favSet) else null }

        val continueWatching = getContinueWatching(db, portalId, profileId, includeAdult)
        val favorites = getFavorites(profileId = profileId, portalId = portalId, includeAdult = includeAdult)

        val rows = ArrayList<HomeRow>()

        val liveChannels = getChannelsPaged(
            categoryExternalId = null,
            limit = 16,
            offset = 0,
            profileId = profileId,
            portalId = portalId,
            includeAdult = includeAdult,
            epgOffsetSec = epgOffsetSec
        )
        if (liveChannels.isNotEmpty()) {
            rows.add(
                HomeRow(
                    id = "live-now",
                    title = "Live TV Now",
                    kind = "live",
                    liveItems = liveChannels
                )
            )
        }

        val topMovies = getVodItems(
            kind = "movie",
            sort = "popular",
            limit = 16,
            profileId = profileId,
            portalId = portalId,
            includeAdult = includeAdult
        )
        if (topMovies.isNotEmpty()) {
            rows.add(
                HomeRow(
                    id = "top-movies",
                    title = "Top Rated Movies",
                    kind = "movie",
                    vodItems = topMovies
                )
            )
        }

        val topSeries = getVodItems(
            kind = "series",
            sort = "popular",
            limit = 16,
            profileId = profileId,
            portalId = portalId,
            includeAdult = includeAdult
        )
        if (topSeries.isNotEmpty()) {
            rows.add(
                HomeRow(
                    id = "top-series",
                    title = "Popular Series",
                    kind = "series",
                    vodItems = topSeries
                )
            )
        }

        val recentMovies = getVodItems(
            kind = "movie",
            sort = "recent",
            limit = 16,
            profileId = profileId,
            portalId = portalId,
            includeAdult = includeAdult
        )
        if (recentMovies.isNotEmpty()) {
            rows.add(
                HomeRow(
                    id = "recent-movies",
                    title = "Recently Added Movies",
                    kind = "movie",
                    vodItems = recentMovies
                )
            )
        }

        val movieCategories = getVodCategories("movie", portalId = portalId, includeAdult = includeAdult)
            .filter { it.count >= 2 }
            .take(4)
        for (cat in movieCategories) {
            val catItems = getVodItems(
                kind = "movie",
                categoryExternalId = cat.externalId,
                sort = "popular",
                limit = 14,
                profileId = profileId,
                portalId = portalId,
                includeAdult = includeAdult
            )
            if (catItems.isNotEmpty()) {
                rows.add(
                    HomeRow(
                        id = "cat-movie-${cat.externalId}",
                        title = "${cat.title} Movies",
                        kind = "movie",
                        vodItems = catItems
                    )
                )
            }
        }

        return HomePayload(
            hero = hero,
            continueWatching = continueWatching,
            favorites = favorites,
            rows = rows
        )
    }

    fun getMyListPayload(
        profileId: Long = 1L,
        portalId: String = "",
        includeAdult: Boolean = false
    ): MyListPayload {
        val db = readableDatabase
        val continueWatching = getContinueWatching(db, portalId, profileId, includeAdult)
        val favorites = getFavorites(profileId, portalId, includeAdult)
        return MyListPayload(
            continueWatching = continueWatching,
            favorites = favorites
        )
    }

    fun deleteProgress(
        profileId: Long,
        itemType: String,
        externalId: String,
        portalId: String = ""
    ): Boolean {
        synchronized(writeLock) {
            val deleted = writableDatabase.delete(
                "watch_progress",
                "portal_id = ? AND profile_id = ? AND item_type = ? AND external_id = ?",
                arrayOf(portalId, profileId.toString(), itemType, externalId)
            )
            return deleted > 0
        }
    }

    private fun getContinueWatching(
        db: SQLiteDatabase,
        portalId: String,
        profileId: Long,
        includeAdult: Boolean
    ): List<WatchProgressItem> {
        val adultFlag = if (includeAdult) "1" else "0"
        val out = ArrayList<WatchProgressItem>()
        db.rawQuery(
            """
            SELECT wp.profile_id, wp.item_type, wp.external_id, wp.series_external_id,
                   wp.season_num, wp.episode_num, wp.title, wp.poster,
                   wp.position_sec, wp.duration_sec, wp.completed, wp.updated_at,
                   wp.content_key, wp.tmdb_id,
                   vm.title AS movie_title, vm.poster AS movie_poster,
                   se.title AS ep_title, se.still_url AS ep_still,
                   vs.title AS series_title, vs.poster AS series_poster
            FROM watch_progress wp
            LEFT JOIN vod_items vm
              ON wp.item_type = 'movie' AND vm.portal_id = wp.portal_id
                 AND vm.kind = 'movie' AND vm.external_id = wp.external_id
            LEFT JOIN categories cat_m
              ON cat_m.portal_id = vm.portal_id AND cat_m.kind = 'movie'
                 AND cat_m.external_id = vm.category_external_id
            LEFT JOIN series_episodes se
              ON wp.item_type = 'episode' AND se.portal_id = wp.portal_id
                 AND se.external_id = wp.external_id
            LEFT JOIN vod_items vs
              ON wp.item_type = 'episode' AND vs.portal_id = wp.portal_id AND vs.kind = 'series'
                 AND vs.external_id = CASE WHEN wp.series_external_id != '' THEN wp.series_external_id ELSE COALESCE(se.series_external_id, '') END
            LEFT JOIN categories cat_s
              ON cat_s.portal_id = vs.portal_id AND cat_s.kind = 'series'
                 AND cat_s.external_id = vs.category_external_id
            WHERE wp.portal_id = ?
              AND wp.profile_id = ?
              AND wp.completed = 0
              AND wp.item_type IN ('movie', 'episode')
              AND wp.position_sec > 0
              AND (? = '1' OR (
                  COALESCE(vm.censored, 0) = 0 AND COALESCE(cat_m.censored, 0) = 0
                  AND COALESCE(vs.censored, 0) = 0 AND COALESCE(cat_s.censored, 0) = 0
              ))
            ORDER BY wp.updated_at DESC
            LIMIT 20
            """.trimIndent(),
            arrayOf(portalId, profileId.toString(), adultFlag)
        ).use { c ->
            while (c.moveToNext()) {
                val itemType = c.getString(1)
                val savedTitle = c.getString(6).orEmpty()
                val savedPoster = c.getString(7).orEmpty()
                val resolvedTitle = when (itemType) {
                    "movie" -> savedTitle.ifBlank { c.getString(14).orEmpty() }
                    "episode" -> {
                        val sTitle = c.getString(18).orEmpty()
                        val epTitle = savedTitle.ifBlank { c.getString(16).orEmpty() }
                        if (sTitle.isNotBlank() && !epTitle.startsWith(sTitle)) {
                            val sNum = if (c.isNull(4)) null else c.getInt(4)
                            val eNum = if (c.isNull(5)) null else c.getInt(5)
                            val tag = if (sNum != null && eNum != null) "S${sNum}E${eNum} " else ""
                            "$sTitle • $tag$epTitle".trim()
                        } else {
                            epTitle.ifBlank { sTitle }
                        }
                    }
                    else -> savedTitle
                }
                val resolvedPoster = when (itemType) {
                    "movie" -> savedPoster.ifBlank { c.getString(15).orEmpty() }
                    "episode" -> savedPoster.ifBlank {
                        c.getString(17).orEmpty().ifBlank { c.getString(19).orEmpty() }
                    }
                    else -> savedPoster
                }
                out.add(
                    WatchProgressItem(
                        profileId = c.getLong(0),
                        itemType = itemType,
                        externalId = c.getString(2),
                        seriesExternalId = c.getString(3).orEmpty(),
                        seasonNum = if (c.isNull(4)) null else c.getInt(4),
                        episodeNum = if (c.isNull(5)) null else c.getInt(5),
                        title = resolvedTitle.ifBlank { c.getString(2) },
                        poster = resolvedPoster,
                        positionSec = c.getLong(8),
                        durationSec = c.getLong(9),
                        completed = c.getInt(10) != 0,
                        updatedAt = c.getLong(11),
                        contentKey = c.getString(12).orEmpty(),
                        tmdbId = if (c.isNull(13)) null else c.getInt(13)
                    )
                )
            }
        }
        return out
    }

    fun getLiveCategories(
        portalId: String = "",
        includeAdult: Boolean = false
    ): List<Category> {
        val db = readableDatabase
        val adultFlag = if (includeAdult) "1" else "0"
        val out = ArrayList<Category>()
        db.rawQuery(
            """
            SELECT cat.kind, cat.external_id, cat.title, cat.alias,
                   COUNT(ch.id) AS item_count,
                   cat.censored,
                   COALESCE(cp.hidden, 0) AS is_hidden,
                   COALESCE(cp.pinned, 0) AS is_pinned,
                   COALESCE(cp.sort_order, cat.sort_order) AS eff_order
            FROM categories cat
            LEFT JOIN category_prefs cp
              ON cp.portal_id = cat.portal_id AND cp.kind = cat.kind AND cp.external_id = cat.external_id
            LEFT JOIN channels ch
              ON ch.portal_id = cat.portal_id AND ch.category_external_id = cat.external_id
                 AND (? = '1' OR ch.censored = 0)
            WHERE cat.portal_id = ?
              AND cat.kind = 'live'
              AND COALESCE(cp.hidden, 0) = 0
              AND (? = '1' OR cat.censored = 0)
            GROUP BY cat.id
            ORDER BY COALESCE(cp.pinned, 0) DESC, cat.sort_order ASC, cat.title COLLATE NOCASE ASC
            """.trimIndent(),
            arrayOf(adultFlag, portalId, adultFlag)
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    Category(
                        kind = c.getString(0),
                        externalId = c.getString(1),
                        title = c.getString(2),
                        alias = c.getString(3).orEmpty(),
                        count = c.getInt(4),
                        censored = c.getInt(5) != 0,
                        hidden = c.getInt(6) != 0,
                        pinned = c.getInt(7) != 0,
                        sortOrder = c.getInt(8)
                    )
                )
            }
        }
        return out
    }

    fun getChannels(
        categoryExternalId: String? = null,
        profileId: Long = 1L,
        portalId: String = "",
        includeAdult: Boolean = false,
        epgOffsetSec: Long = 0L
    ): List<ChannelItem> {
        return getChannelsPaged(
            categoryExternalId = categoryExternalId,
            limit = 500,
            offset = 0,
            profileId = profileId,
            portalId = portalId,
            includeAdult = includeAdult,
            epgOffsetSec = epgOffsetSec
        )
    }

    fun getChannelsPaged(
        categoryExternalId: String? = null,
        limit: Int = 48,
        offset: Int = 0,
        profileId: Long = 1L,
        portalId: String = "",
        includeAdult: Boolean = false,
        epgOffsetSec: Long = 0L
    ): List<ChannelItem> {
        val db = readableDatabase
        val favSet = loadFavoriteSet(db, portalId, profileId)
        val filterCat = categoryExternalId?.trim()?.takeIf { it.isNotEmpty() && it != "*" }
        val safeLimit = limit.coerceIn(1, 500)
        val safeOffset = offset.coerceAtLeast(0)
        val adultFlag = if (includeAdult) "1" else "0"

        val sql = buildString {
            append(
                """
                SELECT c.external_id, c.number, c.name, c.category_external_id,
                       COALESCE(cat.title, '') AS category_title, c.cmd, c.logo, c.hd, c.censored
                FROM channels c
                LEFT JOIN categories cat
                  ON cat.portal_id = c.portal_id AND cat.kind = 'live' AND cat.external_id = c.category_external_id
                LEFT JOIN category_prefs cp
                  ON cp.portal_id = c.portal_id AND cp.kind = 'live' AND cp.external_id = c.category_external_id
                WHERE c.portal_id = ?
                  AND COALESCE(cp.hidden, 0) = 0
                  AND (? = '1' OR (c.censored = 0 AND COALESCE(cat.censored, 0) = 0))
                """.trimIndent()
            )
            if (filterCat != null) {
                append(" AND c.category_external_id = ?")
            }
            append(" ORDER BY c.number ASC, c.name COLLATE NOCASE ASC, c.external_id ASC LIMIT ? OFFSET ?")
        }
        val args = ArrayList<String>().apply {
            add(portalId)
            add(adultFlag)
            if (filterCat != null) add(filterCat)
            add(safeLimit.toString())
            add(safeOffset.toString())
        }.toTypedArray()

        val raw = ArrayList<ChannelItem>(safeLimit.coerceAtMost(64))
        db.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                val extId = c.getString(0)
                raw.add(
                    ChannelItem(
                        externalId = extId,
                        number = c.getInt(1),
                        name = c.getString(2),
                        categoryExternalId = c.getString(3).orEmpty(),
                        categoryTitle = c.getString(4).orEmpty(),
                        cmd = c.getString(5).orEmpty(),
                        logo = c.getString(6).orEmpty(),
                        hd = c.getInt(7) != 0,
                        isFavorite = ("live" to extId) in favSet,
                        censored = c.getInt(8) != 0
                    )
                )
            }
        }
        return hydrateChannelsWithNowNext(db, raw, nowSec(), portalId, epgOffsetSec)
    }

    fun countChannels(
        categoryExternalId: String? = null,
        portalId: String = "",
        includeAdult: Boolean = false
    ): Int {
        val db = readableDatabase
        val filterCat = categoryExternalId?.trim()?.takeIf { it.isNotEmpty() && it != "*" }
        val adultFlag = if (includeAdult) "1" else "0"
        val sql = buildString {
            append(
                """
                SELECT COUNT(*)
                FROM channels c
                LEFT JOIN categories cat
                  ON cat.portal_id = c.portal_id AND cat.kind = 'live' AND cat.external_id = c.category_external_id
                LEFT JOIN category_prefs cp
                  ON cp.portal_id = c.portal_id AND cp.kind = 'live' AND cp.external_id = c.category_external_id
                WHERE c.portal_id = ?
                  AND COALESCE(cp.hidden, 0) = 0
                  AND (? = '1' OR (c.censored = 0 AND COALESCE(cat.censored, 0) = 0))
                """.trimIndent()
            )
            if (filterCat != null) append(" AND c.category_external_id = ?")
        }
        val args = ArrayList<String>().apply {
            add(portalId)
            add(adultFlag)
            if (filterCat != null) add(filterCat)
        }.toTypedArray()
        return db.rawQuery(sql, args).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    fun getEpgTargetChannelIds(
        profileId: Long = 1L,
        categoryExternalId: String? = null,
        limit: Int = 24,
        portalId: String = "",
        includeAdult: Boolean = false
    ): List<String> {
        val safeLimit = limit.coerceIn(1, 200)
        val db = readableDatabase
        val filterCat = categoryExternalId?.trim()?.takeIf { it.isNotEmpty() && it != "*" }
        val adultFlag = if (includeAdult) "1" else "0"
        val ordered = LinkedHashSet<String>(safeLimit)

        // Priority 1: User's favorite live channels
        run {
            val sql = buildString {
                append(
                    """
                    SELECT c.external_id
                    FROM favorites f
                    JOIN channels c
                      ON c.portal_id = f.portal_id AND c.external_id = f.external_id
                    LEFT JOIN categories cat
                      ON cat.portal_id = c.portal_id AND cat.kind = 'live' AND cat.external_id = c.category_external_id
                    LEFT JOIN category_prefs cp
                      ON cp.portal_id = c.portal_id AND cp.kind = 'live' AND cp.external_id = c.category_external_id
                    WHERE f.portal_id = ? AND f.profile_id = ? AND f.item_type = 'live'
                      AND COALESCE(cp.hidden, 0) = 0
                      AND (? = '1' OR (c.censored = 0 AND COALESCE(cat.censored, 0) = 0))
                    """.trimIndent()
                )
                if (filterCat != null) append(" AND c.category_external_id = ?")
                append(" ORDER BY f.created_at DESC LIMIT ?")
            }
            val args = ArrayList<String>().apply {
                add(portalId)
                add(profileId.toString())
                add(adultFlag)
                if (filterCat != null) add(filterCat)
                add(safeLimit.toString())
            }.toTypedArray()
            db.rawQuery(sql, args).use { c ->
                while (c.moveToNext() && ordered.size < safeLimit) {
                    ordered.add(c.getString(0))
                }
            }
        }

        // Priority 2: User's recently watched live channels
        if (ordered.size < safeLimit) {
            val sql = buildString {
                append(
                    """
                    SELECT c.external_id
                    FROM watch_progress wp
                    JOIN channels c
                      ON c.portal_id = wp.portal_id AND c.external_id = wp.external_id
                    LEFT JOIN categories cat
                      ON cat.portal_id = c.portal_id AND cat.kind = 'live' AND cat.external_id = c.category_external_id
                    LEFT JOIN category_prefs cp
                      ON cp.portal_id = c.portal_id AND cp.kind = 'live' AND cp.external_id = c.category_external_id
                    WHERE wp.portal_id = ? AND wp.profile_id = ? AND wp.item_type = 'live'
                      AND COALESCE(cp.hidden, 0) = 0
                      AND (? = '1' OR (c.censored = 0 AND COALESCE(cat.censored, 0) = 0))
                    """.trimIndent()
                )
                if (filterCat != null) append(" AND c.category_external_id = ?")
                append(" ORDER BY wp.updated_at DESC LIMIT ?")
            }
            val args = ArrayList<String>().apply {
                add(portalId)
                add(profileId.toString())
                add(adultFlag)
                if (filterCat != null) add(filterCat)
                add(safeLimit.toString())
            }.toTypedArray()
            db.rawQuery(sql, args).use { c ->
                while (c.moveToNext() && ordered.size < safeLimit) {
                    ordered.add(c.getString(0))
                }
            }
        }

        // Priority 3: Visible channels in selected category (or first N visible channels overall)
        if (ordered.size < safeLimit) {
            val sql = buildString {
                append(
                    """
                    SELECT c.external_id
                    FROM channels c
                    LEFT JOIN categories cat
                      ON cat.portal_id = c.portal_id AND cat.kind = 'live' AND cat.external_id = c.category_external_id
                    LEFT JOIN category_prefs cp
                      ON cp.portal_id = c.portal_id AND cp.kind = 'live' AND cp.external_id = c.category_external_id
                    WHERE c.portal_id = ?
                      AND COALESCE(cp.hidden, 0) = 0
                      AND (? = '1' OR (c.censored = 0 AND COALESCE(cat.censored, 0) = 0))
                    """.trimIndent()
                )
                if (filterCat != null) append(" AND c.category_external_id = ?")
                append(" ORDER BY c.number ASC, c.name COLLATE NOCASE ASC LIMIT ?")
            }
            val args = ArrayList<String>().apply {
                add(portalId)
                add(adultFlag)
                if (filterCat != null) add(filterCat)
                add((safeLimit + ordered.size).toString())
            }.toTypedArray()
            db.rawQuery(sql, args).use { c ->
                while (c.moveToNext() && ordered.size < safeLimit) {
                    ordered.add(c.getString(0))
                }
            }
        }

        return ordered.toList()
    }

    fun getChannelById(
        externalId: String,
        profileId: Long = 1L,
        portalId: String = "",
        epgOffsetSec: Long = 0L
    ): ChannelItem? {
        val db = readableDatabase
        val favSet = loadFavoriteSet(db, portalId, profileId)
        val base = db.rawQuery(
            """
            SELECT c.external_id, c.number, c.name, c.category_external_id,
                   COALESCE(cat.title, '') AS category_title, c.cmd, c.logo, c.hd, c.censored
            FROM channels c
            LEFT JOIN categories cat
              ON cat.portal_id = c.portal_id AND cat.kind = 'live' AND cat.external_id = c.category_external_id
            WHERE c.portal_id = ? AND c.external_id = ?
            LIMIT 1
            """.trimIndent(),
            arrayOf(portalId, externalId)
        ).use { c ->
            if (!c.moveToFirst()) return null
            val extId = c.getString(0)
            ChannelItem(
                externalId = extId,
                number = c.getInt(1),
                name = c.getString(2),
                categoryExternalId = c.getString(3).orEmpty(),
                categoryTitle = c.getString(4).orEmpty(),
                cmd = c.getString(5).orEmpty(),
                logo = c.getString(6).orEmpty(),
                hd = c.getInt(7) != 0,
                isFavorite = ("live" to extId) in favSet,
                censored = c.getInt(8) != 0
            )
        }
        return hydrateChannelsWithNowNext(db, listOf(base), nowSec(), portalId, epgOffsetSec).firstOrNull()
    }

    /**
     * Single-row indexed SQL channel zapping within the active category (or all visible channels),
     * cleanly wrapping around at the boundaries while skipping hidden and locked adult channels.
     */
    fun getAdjacentChannel(
        currentExternalId: String,
        delta: Int,
        profileId: Long = 1L,
        portalId: String = "",
        categoryExternalId: String? = null,
        includeAdult: Boolean = false,
        epgOffsetSec: Long = 0L
    ): ChannelItem? {
        val db = readableDatabase
        val filterCat = categoryExternalId?.trim()?.takeIf { it.isNotEmpty() && it != "*" }
        val adultFlag = if (includeAdult) "1" else "0"

        val cur = db.rawQuery(
            "SELECT number, name FROM channels WHERE portal_id = ? AND external_id = ? LIMIT 1",
            arrayOf(portalId, currentExternalId)
        ).use { c ->
            if (!c.moveToFirst()) null else (c.getInt(0) to c.getString(1).orEmpty())
        } ?: return getChannelsPaged(
            categoryExternalId = filterCat,
            limit = 1,
            offset = 0,
            profileId = profileId,
            portalId = portalId,
            includeAdult = includeAdult,
            epgOffsetSec = epgOffsetSec
        ).firstOrNull()

        if (delta == 0) {
            return getChannelById(
                externalId = currentExternalId,
                profileId = profileId,
                portalId = portalId,
                epgOffsetSec = epgOffsetSec
            )
        }

        val (curNum, curName) = cur
        val forward = delta > 0
        val steps = abs(delta).coerceAtLeast(1)
        val offset = steps - 1
        val catClause = if (filterCat != null) " AND c.category_external_id = ?" else ""

        val nextId = if (forward) {
            val stepArgs = ArrayList<String>().apply {
                add(portalId)
                add(adultFlag)
                if (filterCat != null) add(filterCat)
                add(curNum.toString())
                add(curNum.toString())
                add(curName)
                add(curNum.toString())
                add(curName)
                add(currentExternalId)
                add(offset.toString())
            }.toTypedArray()

            val wrapArgs = ArrayList<String>().apply {
                add(portalId)
                add(adultFlag)
                if (filterCat != null) add(filterCat)
            }.toTypedArray()

            db.rawQuery(
                """
                SELECT c.external_id
                FROM channels c
                LEFT JOIN categories cat
                  ON cat.portal_id = c.portal_id AND cat.kind = 'live' AND cat.external_id = c.category_external_id
                LEFT JOIN category_prefs cp
                  ON cp.portal_id = c.portal_id AND cp.kind = 'live' AND cp.external_id = c.category_external_id
                WHERE c.portal_id = ?
                  AND COALESCE(cp.hidden, 0) = 0
                  AND (? = '1' OR (c.censored = 0 AND COALESCE(cat.censored, 0) = 0))
                  $catClause
                  AND (
                      c.number > ?
                      OR (c.number = ? AND c.name COLLATE NOCASE > ?)
                      OR (c.number = ? AND c.name COLLATE NOCASE = ? AND c.external_id > ?)
                  )
                ORDER BY c.number ASC, c.name COLLATE NOCASE ASC, c.external_id ASC
                LIMIT 1 OFFSET ?
                """.trimIndent(),
                stepArgs
            ).use { c -> if (c.moveToFirst()) c.getString(0) else null }
                ?: db.rawQuery(
                    """
                    SELECT c.external_id
                    FROM channels c
                    LEFT JOIN categories cat
                      ON cat.portal_id = c.portal_id AND cat.kind = 'live' AND cat.external_id = c.category_external_id
                    LEFT JOIN category_prefs cp
                      ON cp.portal_id = c.portal_id AND cp.kind = 'live' AND cp.external_id = c.category_external_id
                    WHERE c.portal_id = ?
                      AND COALESCE(cp.hidden, 0) = 0
                      AND (? = '1' OR (c.censored = 0 AND COALESCE(cat.censored, 0) = 0))
                      $catClause
                    ORDER BY c.number ASC, c.name COLLATE NOCASE ASC, c.external_id ASC
                    LIMIT 1
                    """.trimIndent(),
                    wrapArgs
                ).use { c -> if (c.moveToFirst()) c.getString(0) else null }
        } else {
            val stepArgs = ArrayList<String>().apply {
                add(portalId)
                add(adultFlag)
                if (filterCat != null) add(filterCat)
                add(curNum.toString())
                add(curNum.toString())
                add(curName)
                add(curNum.toString())
                add(curName)
                add(currentExternalId)
                add(offset.toString())
            }.toTypedArray()

            val wrapArgs = ArrayList<String>().apply {
                add(portalId)
                add(adultFlag)
                if (filterCat != null) add(filterCat)
            }.toTypedArray()

            db.rawQuery(
                """
                SELECT c.external_id
                FROM channels c
                LEFT JOIN categories cat
                  ON cat.portal_id = c.portal_id AND cat.kind = 'live' AND cat.external_id = c.category_external_id
                LEFT JOIN category_prefs cp
                  ON cp.portal_id = c.portal_id AND cp.kind = 'live' AND cp.external_id = c.category_external_id
                WHERE c.portal_id = ?
                  AND COALESCE(cp.hidden, 0) = 0
                  AND (? = '1' OR (c.censored = 0 AND COALESCE(cat.censored, 0) = 0))
                  $catClause
                  AND (
                      c.number < ?
                      OR (c.number = ? AND c.name COLLATE NOCASE < ?)
                      OR (c.number = ? AND c.name COLLATE NOCASE = ? AND c.external_id < ?)
                  )
                ORDER BY c.number DESC, c.name COLLATE NOCASE DESC, c.external_id DESC
                LIMIT 1 OFFSET ?
                """.trimIndent(),
                stepArgs
            ).use { c -> if (c.moveToFirst()) c.getString(0) else null }
                ?: db.rawQuery(
                    """
                    SELECT c.external_id
                    FROM channels c
                    LEFT JOIN categories cat
                      ON cat.portal_id = c.portal_id AND cat.kind = 'live' AND cat.external_id = c.category_external_id
                    LEFT JOIN category_prefs cp
                      ON cp.portal_id = c.portal_id AND cp.kind = 'live' AND cp.external_id = c.category_external_id
                    WHERE c.portal_id = ?
                      AND COALESCE(cp.hidden, 0) = 0
                      AND (? = '1' OR (c.censored = 0 AND COALESCE(cat.censored, 0) = 0))
                      $catClause
                    ORDER BY c.number DESC, c.name COLLATE NOCASE DESC, c.external_id DESC
                    LIMIT 1
                    """.trimIndent(),
                    wrapArgs
                ).use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }

        return nextId?.let {
            getChannelById(
                externalId = it,
                profileId = profileId,
                portalId = portalId,
                epgOffsetSec = epgOffsetSec
            )
        }
    }

    fun getEpgGrid(
        hours: Int = 6,
        categoryExternalId: String? = null,
        profileId: Long = 1L,
        limit: Int = 48,
        offset: Int = 0,
        portalId: String = "",
        includeAdult: Boolean = false,
        epgOffsetSec: Long = 0L
    ): EpgGridData {
        val nowTs = nowSec()
        val startTs = (nowTs / 1800L) * 1800L
        val endTs = startTs + hours.coerceIn(1, 48) * 3600L
        val channels = getChannelsPaged(
            categoryExternalId = categoryExternalId,
            limit = limit,
            offset = offset,
            profileId = profileId,
            portalId = portalId,
            includeAdult = includeAdult,
            epgOffsetSec = epgOffsetSec
        )
        if (channels.isEmpty()) {
            return EpgGridData(startTs = startTs, endTs = endTs, nowTs = nowTs, rows = emptyList())
        }

        val db = readableDatabase
        val programsByChannel = HashMap<String, MutableList<EpgProgram>>()
        val chIds = channels.map { it.externalId }
        val rawStartBound = startTs - epgOffsetSec
        val rawEndBound = endTs - epgOffsetSec

        for (chunk in chIds.chunked(SQLITE_IN_CHUNK)) {
            val placeholders = chunk.joinToString(",") { "?" }
            val args = ArrayList<String>(chunk.size + 3).apply {
                add(portalId)
                addAll(chunk)
                add(rawStartBound.toString())
                add(rawEndBound.toString())
            }.toTypedArray()

            db.rawQuery(
                """
                SELECT channel_external_id, start_ts, end_ts, title, description, category
                FROM epg_programs
                WHERE portal_id = ?
                  AND channel_external_id IN ($placeholders)
                  AND end_ts > ?
                  AND start_ts < ?
                ORDER BY channel_external_id ASC, start_ts ASC
                """.trimIndent(),
                args
            ).use { c ->
                while (c.moveToNext()) {
                    val chId = c.getString(0)
                    val list = programsByChannel.getOrPut(chId) { ArrayList() }
                    list.add(
                        EpgProgram(
                            channelExternalId = chId,
                            startTs = c.getLong(1) + epgOffsetSec,
                            endTs = c.getLong(2) + epgOffsetSec,
                            title = c.getString(3),
                            description = c.getString(4).orEmpty(),
                            category = c.getString(5).orEmpty()
                        )
                    )
                }
            }
        }

        val rows = channels.map { ch ->
            EpgChannelRow(
                channel = ch,
                programs = programsByChannel[ch.externalId].orEmpty()
            )
        }
        return EpgGridData(startTs = startTs, endTs = endTs, nowTs = nowTs, rows = rows)
    }

    fun getVodCategories(
        kind: String,
        portalId: String = "",
        includeAdult: Boolean = false
    ): List<Category> {
        val db = readableDatabase
        val adultFlag = if (includeAdult) "1" else "0"
        val out = ArrayList<Category>()
        db.rawQuery(
            """
            SELECT cat.kind, cat.external_id, cat.title, cat.alias,
                   COUNT(v.id) AS item_count,
                   cat.censored,
                   COALESCE(cp.hidden, 0) AS is_hidden,
                   COALESCE(cp.pinned, 0) AS is_pinned,
                   COALESCE(cp.sort_order, cat.sort_order) AS eff_order
            FROM categories cat
            LEFT JOIN category_prefs cp
              ON cp.portal_id = cat.portal_id AND cp.kind = cat.kind AND cp.external_id = cat.external_id
            LEFT JOIN vod_items v
              ON v.portal_id = cat.portal_id AND v.kind = cat.kind AND v.category_external_id = cat.external_id
                 AND (? = '1' OR v.censored = 0)
            WHERE cat.portal_id = ?
              AND cat.kind = ?
              AND COALESCE(cp.hidden, 0) = 0
              AND (? = '1' OR cat.censored = 0)
            GROUP BY cat.id
            ORDER BY COALESCE(cp.pinned, 0) DESC, cat.sort_order ASC, cat.title COLLATE NOCASE ASC
            """.trimIndent(),
            arrayOf(adultFlag, portalId, kind, adultFlag)
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    Category(
                        kind = c.getString(0),
                        externalId = c.getString(1),
                        title = c.getString(2),
                        alias = c.getString(3).orEmpty(),
                        count = c.getInt(4),
                        censored = c.getInt(5) != 0,
                        hidden = c.getInt(6) != 0,
                        pinned = c.getInt(7) != 0,
                        sortOrder = c.getInt(8)
                    )
                )
            }
        }
        return out
    }

    fun getVodItems(
        kind: String,
        categoryExternalId: String? = null,
        sort: String = "popular",
        limit: Int = 200,
        profileId: Long = 1L,
        portalId: String = "",
        includeAdult: Boolean = false
    ): List<VodItem> {
        return getVodItemsPaged(
            kind = kind,
            categoryExternalId = categoryExternalId,
            sort = sort,
            limit = limit,
            offset = 0,
            profileId = profileId,
            portalId = portalId,
            includeAdult = includeAdult
        )
    }

    fun getVodItemsPaged(
        kind: String,
        categoryExternalId: String? = null,
        sort: String = "popular",
        limit: Int = 42,
        offset: Int = 0,
        profileId: Long = 1L,
        portalId: String = "",
        includeAdult: Boolean = false
    ): List<VodItem> {
        val db = readableDatabase
        val favSet = loadFavoriteSet(db, portalId, profileId)
        val filterCat = categoryExternalId?.trim()?.takeIf { it.isNotEmpty() && it != "*" }
        val safeLimit = limit.coerceIn(1, 1000)
        val safeOffset = offset.coerceAtLeast(0)
        val adultFlag = if (includeAdult) "1" else "0"
        val orderClause = when (sort.lowercase(Locale.US)) {
            "recent", "added" -> "v.added_at DESC, v.id DESC"
            "year" -> "COALESCE(v.year, 0) DESC, v.rating DESC, v.title COLLATE NOCASE ASC"
            "title" -> "v.clean_title COLLATE NOCASE ASC, v.title COLLATE NOCASE ASC"
            else -> "v.rating DESC, v.added_at DESC, v.id ASC"
        }

        val args = ArrayList<String>().apply {
            add(portalId)
            add(kind)
            add(adultFlag)
            if (filterCat != null) add(filterCat)
            add(safeLimit.toString())
            add(safeOffset.toString())
        }

        val sql = buildString {
            append(
                """
                SELECT $VOD_SELECT_COLUMNS
                FROM vod_items v
                LEFT JOIN categories cat
                  ON cat.portal_id = v.portal_id
                 AND cat.kind = $VOD_CAT_KIND_EXPR
                 AND cat.external_id = v.category_external_id
                LEFT JOIN category_prefs cp
                  ON cp.portal_id = v.portal_id
                 AND cp.kind = $VOD_CAT_KIND_EXPR
                 AND cp.external_id = v.category_external_id
                WHERE v.portal_id = ?
                  AND v.kind = ?
                  AND COALESCE(cp.hidden, 0) = 0
                  AND (? = '1' OR (v.censored = 0 AND COALESCE(cat.censored, 0) = 0))
                """.trimIndent()
            )
            if (filterCat != null) {
                append(" AND v.category_external_id = ?")
            }
            append(" ORDER BY $orderClause LIMIT ? OFFSET ?")
        }

        val out = ArrayList<VodItem>(safeLimit.coerceAtMost(64))
        db.rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) {
                out.add(readVodItem(c, favSet))
            }
        }
        return out
    }

    fun countVodItems(
        kind: String,
        categoryExternalId: String? = null,
        portalId: String = "",
        includeAdult: Boolean = false
    ): Int {
        val db = readableDatabase
        val filterCat = categoryExternalId?.trim()?.takeIf { it.isNotEmpty() && it != "*" }
        val adultFlag = if (includeAdult) "1" else "0"
        val sql = buildString {
            append(
                """
                SELECT COUNT(*)
                FROM vod_items v
                LEFT JOIN categories cat
                  ON cat.portal_id = v.portal_id
                 AND cat.kind = $VOD_CAT_KIND_EXPR
                 AND cat.external_id = v.category_external_id
                LEFT JOIN category_prefs cp
                  ON cp.portal_id = v.portal_id
                 AND cp.kind = $VOD_CAT_KIND_EXPR
                 AND cp.external_id = v.category_external_id
                WHERE v.portal_id = ?
                  AND v.kind = ?
                  AND COALESCE(cp.hidden, 0) = 0
                  AND (? = '1' OR (v.censored = 0 AND COALESCE(cat.censored, 0) = 0))
                """.trimIndent()
            )
            if (filterCat != null) append(" AND v.category_external_id = ?")
        }
        val args = ArrayList<String>().apply {
            add(portalId)
            add(kind)
            add(adultFlag)
            if (filterCat != null) add(filterCat)
        }.toTypedArray()
        return db.rawQuery(sql, args).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    fun getVodItemById(
        kind: String,
        externalId: String,
        profileId: Long = 1L,
        portalId: String = ""
    ): VodItem? {
        val db = readableDatabase
        val favSet = loadFavoriteSet(db, portalId, profileId)
        return db.rawQuery(
            """
            SELECT $VOD_SELECT_COLUMNS
            FROM vod_items v
            LEFT JOIN categories cat
              ON cat.portal_id = v.portal_id
             AND cat.kind = $VOD_CAT_KIND_EXPR
             AND cat.external_id = v.category_external_id
            WHERE v.portal_id = ? AND v.kind = ? AND v.external_id = ?
            LIMIT 1
            """.trimIndent(),
            arrayOf(portalId, kind, externalId)
        ).use { c -> if (c.moveToFirst()) readVodItem(c, favSet) else null }
    }

    fun getEpisodeById(
        externalId: String,
        profileId: Long = 1L,
        portalId: String = ""
    ): EpisodeItem? {
        val db = readableDatabase
        val row = db.rawQuery(
            """
            SELECT series_external_id, season_num, episode_num, external_id, title,
                   overview, cmd, duration_min, still_url, source_type, season_id
            FROM series_episodes
            WHERE portal_id = ? AND external_id = ?
            LIMIT 1
            """.trimIndent(),
            arrayOf(portalId, externalId)
        ).use { c ->
            if (!c.moveToFirst()) return null
            EpisodeItem(
                seriesExternalId = c.getString(0),
                seasonNum = c.getInt(1),
                episodeNum = c.getInt(2),
                externalId = c.getString(3),
                title = c.getString(4),
                overview = c.getString(5).orEmpty(),
                cmd = c.getString(6).orEmpty(),
                durationMin = c.getInt(7),
                stillUrl = c.getString(8).orEmpty(),
                sourceType = c.getString(9).orEmpty(),
                seasonId = c.getString(10).orEmpty()
            )
        }
        val series = getVodItemById("series", row.seriesExternalId, profileId, portalId)
        val epKey = TitleCleaner.buildContentKey(
            itemType = "episode",
            cleanTitle = row.title,
            seriesTitle = series?.cleanTitle?.ifBlank { series.title }.orEmpty(),
            seasonNum = row.seasonNum,
            episodeNum = row.episodeNum
        )
        val prog = getProgressForItem(
            profileId = profileId,
            itemType = "episode",
            externalId = externalId,
            portalId = portalId,
            contentKey = epKey
        )
        return row.copy(
            positionSec = prog?.positionSec ?: 0L,
            durationSec = prog?.durationSec ?: 0L,
            completed = prog?.completed ?: false
        )
    }

    fun getVodDetail(
        kind: String,
        externalId: String,
        profileId: Long = 1L,
        portalId: String = ""
    ): VodDetail? {
        val item = getVodItemById(kind, externalId, profileId, portalId) ?: return null
        if (kind == "movie") {
            val primaryKey = TitleCleaner.buildContentKey(
                itemType = "movie",
                cleanTitle = item.cleanTitle.ifBlank { item.title },
                year = item.year,
                tmdbId = item.tmdbId
            )
            val titleFallbackKey = TitleCleaner.buildTitleContentKey(
                itemType = "movie",
                cleanTitle = item.cleanTitle.ifBlank { item.title },
                year = item.year
            )
            val prog = getProgressForItem(
                profileId = profileId,
                itemType = "movie",
                externalId = externalId,
                portalId = portalId,
                contentKey = primaryKey,
                tmdbId = item.tmdbId,
                fallbackContentKey = titleFallbackKey
            )
            val resumePos = if (prog != null && !prog.completed) prog.positionSec else 0L
            return VodDetail(
                item = item,
                seasons = emptyList(),
                resumePositionSec = resumePos,
                resumeDurationSec = prog?.durationSec ?: 0L,
                nextEpisode = null
            )
        }

        val db = readableDatabase
        val progressByEpId = HashMap<String, WatchProgressItem>()
        db.rawQuery(
            """
            SELECT $PROGRESS_SELECT_COLUMNS
            FROM watch_progress
            WHERE portal_id = ? AND profile_id = ? AND item_type = 'episode'
              AND (
                  series_external_id = ?
                  OR external_id IN (
                      SELECT external_id FROM series_episodes
                      WHERE portal_id = ? AND series_external_id = ?
                  )
              )
            """.trimIndent(),
            arrayOf(portalId, profileId.toString(), externalId, portalId, externalId)
        ).use { c ->
            while (c.moveToNext()) {
                val wp = readWatchProgress(c)
                progressByEpId[wp.externalId] = wp
            }
        }

        val rawEpisodes = ArrayList<EpisodeItem>()
        db.rawQuery(
            """
            SELECT series_external_id, season_num, episode_num, external_id, title,
                   overview, cmd, duration_min, still_url, source_type, season_id
            FROM series_episodes
            WHERE portal_id = ? AND series_external_id = ?
            ORDER BY season_num ASC, episode_num ASC
            """.trimIndent(),
            arrayOf(portalId, externalId)
        ).use { c ->
            while (c.moveToNext()) {
                rawEpisodes.add(
                    EpisodeItem(
                        seriesExternalId = c.getString(0),
                        seasonNum = c.getInt(1),
                        episodeNum = c.getInt(2),
                        externalId = c.getString(3),
                        title = c.getString(4),
                        overview = c.getString(5).orEmpty(),
                        cmd = c.getString(6).orEmpty(),
                        durationMin = c.getInt(7),
                        stillUrl = c.getString(8).orEmpty(),
                        sourceType = c.getString(9).orEmpty(),
                        seasonId = c.getString(10).orEmpty()
                    )
                )
            }
        }

        // Cross-portal / re-indexed smart resume fallback by content_key for episodes
        val seriesName = item.cleanTitle.ifBlank { item.title }
        val keyByEpId = HashMap<String, String>(rawEpisodes.size)
        val missingKeys = ArrayList<String>()
        for (ep in rawEpisodes) {
            val key = TitleCleaner.buildContentKey(
                itemType = "episode",
                cleanTitle = ep.title,
                seriesTitle = seriesName,
                seasonNum = ep.seasonNum,
                episodeNum = ep.episodeNum
            )
            keyByEpId[ep.externalId] = key
            if (ep.externalId !in progressByEpId && key.isNotEmpty()) {
                missingKeys.add(key)
            }
        }

        val progressByContentKey = HashMap<String, WatchProgressItem>()
        if (missingKeys.isNotEmpty()) {
            for (chunk in missingKeys.distinct().chunked(SQLITE_IN_CHUNK)) {
                val placeholders = chunk.joinToString(",") { "?" }
                val args = ArrayList<String>(chunk.size + 2).apply {
                    add(profileId.toString())
                    add("episode")
                    addAll(chunk)
                }.toTypedArray()
                db.rawQuery(
                    """
                    SELECT $PROGRESS_SELECT_COLUMNS
                    FROM watch_progress
                    WHERE profile_id = ? AND item_type = ? AND content_key IN ($placeholders)
                    ORDER BY updated_at DESC
                    """.trimIndent(),
                    args
                ).use { c ->
                    while (c.moveToNext()) {
                        val wp = readWatchProgress(c)
                        if (wp.contentKey.isNotEmpty() && wp.contentKey !in progressByContentKey) {
                            progressByContentKey[wp.contentKey] = wp
                        }
                    }
                }
            }
        }

        val resolvedProgressByEpId = HashMap<String, WatchProgressItem>(rawEpisodes.size)
        val allEpisodes = rawEpisodes.map { ep ->
            val wp = progressByEpId[ep.externalId] ?: keyByEpId[ep.externalId]?.let { progressByContentKey[it] }
            if (wp != null) resolvedProgressByEpId[ep.externalId] = wp
            ep.copy(
                positionSec = wp?.positionSec ?: 0L,
                durationSec = wp?.durationSec ?: 0L,
                completed = wp?.completed ?: false
            )
        }

        val seasons = allEpisodes
            .groupBy { it.seasonNum }
            .entries
            .sortedBy { it.key }
            .map { (seasonNum, eps) -> SeasonGroup(seasonNum = seasonNum, episodes = eps) }

        val epById = allEpisodes.associateBy { it.externalId }
        val inProgressEntry = resolvedProgressByEpId.entries
            .filter { !it.value.completed && it.value.positionSec > 0L && it.key in epById }
            .maxByOrNull { it.value.updatedAt }

        val nextEpisode: EpisodeItem?
        val resumePos: Long
        val resumeDur: Long

        if (inProgressEntry != null) {
            nextEpisode = epById[inProgressEntry.key]
            resumePos = inProgressEntry.value.positionSec
            resumeDur = inProgressEntry.value.durationSec
        } else {
            val latestCompletedEntry = resolvedProgressByEpId.entries
                .filter { it.value.completed && it.key in epById }
                .maxByOrNull { it.value.updatedAt }
            if (latestCompletedEntry != null) {
                val idx = allEpisodes.indexOfFirst { it.externalId == latestCompletedEntry.key }
                nextEpisode = when {
                    idx in 0 until (allEpisodes.size - 1) -> allEpisodes[idx + 1]
                    allEpisodes.isNotEmpty() -> allEpisodes.first()
                    else -> null
                }
            } else {
                nextEpisode = allEpisodes.firstOrNull()
            }
            resumePos = 0L
            resumeDur = 0L
        }

        return VodDetail(
            item = item,
            seasons = seasons,
            resumePositionSec = resumePos,
            resumeDurationSec = resumeDur,
            nextEpisode = nextEpisode
        )
    }

    /**
     * Executes 3 separate indexed FTS4 queries (limitPerKind each for live, movie, series)
     * scoped to portal_id and excluding hidden/locked-adult categories so 15,000 channels
     * never crowd out movies or series.
     */
    fun search(
        query: String,
        profileId: Long = 1L,
        limitPerKind: Int = 30,
        portalId: String = "",
        includeAdult: Boolean = false,
        epgOffsetSec: Long = 0L,
        kinds: Set<String> = setOf("live", "movie", "series"),
        categoryExternalId: String? = null
    ): SearchResults {
        val startNanos = System.nanoTime()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return SearchResults(
                query = query,
                elapsedMs = elapsedMsSince(startNanos),
                live = emptyList(),
                movies = emptyList(),
                series = emptyList()
            )
        }

        val safeLimit = limitPerKind.coerceIn(1, 100)
        val db = readableDatabase
        val favSet = loadFavoriteSet(db, portalId, profileId)
        val adultFlag = if (includeAdult) "1" else "0"
        val cleanCategory = categoryExternalId?.trim()?.takeIf { it.isNotEmpty() && it != "*" }
        val searchLive = "live" in kinds
        val searchMovie = "movie" in kinds
        val searchSeries = "series" in kinds

        val liveIds = LinkedHashSet<String>()
        val movieIds = LinkedHashSet<String>()
        val seriesIds = LinkedHashSet<String>()

        val ftsQuery = TitleCleaner.sanitizeFtsQuery(trimmed)
        if (ftsQuery.isNotEmpty()) {
            // Query 1: Live channels (indexed FTS4 driven via CROSS JOIN)
            if (searchLive) {
                try {
                    val catClause = if (cleanCategory != null) " AND c.category_external_id = ? " else ""
                    val args = buildList {
                        add(ftsQuery); add(portalId); add(adultFlag)
                        if (cleanCategory != null) add(cleanCategory)
                        add(safeLimit.toString())
                    }.toTypedArray()
                    db.rawQuery(
                        """
                        SELECT c.external_id
                        FROM search_fts
                        CROSS JOIN channels c
                          ON c.portal_id = search_fts.portal_id AND c.external_id = search_fts.external_id
                        LEFT JOIN categories cat
                          ON cat.portal_id = c.portal_id AND cat.kind = 'live' AND cat.external_id = c.category_external_id
                        LEFT JOIN category_prefs cp
                          ON cp.portal_id = c.portal_id AND cp.kind = 'live' AND cp.external_id = c.category_external_id
                        WHERE search_fts MATCH ?
                          AND search_fts.portal_id = ?
                          AND search_fts.item_type = 'live'
                          AND COALESCE(cp.hidden, 0) = 0
                          AND (? = '1' OR (c.censored = 0 AND COALESCE(cat.censored, 0) = 0))
                          $catClause
                        LIMIT ?
                        """.trimIndent(),
                        args
                    ).use { c ->
                        while (c.moveToNext()) liveIds.add(c.getString(0))
                    }
                } catch (_: SQLiteException) {
                    // Fall through to LIKE fallback below
                }
            }

            // Query 2: Movies (independent limit so channels never crowd out movies)
            if (searchMovie) {
                try {
                    val catClause = if (cleanCategory != null) " AND v.category_external_id = ? " else ""
                    val args = buildList {
                        add(ftsQuery); add(portalId); add(adultFlag)
                        if (cleanCategory != null) add(cleanCategory)
                        add(safeLimit.toString())
                    }.toTypedArray()
                    db.rawQuery(
                        """
                        SELECT v.external_id
                        FROM search_fts
                        CROSS JOIN vod_items v
                          ON v.portal_id = search_fts.portal_id AND v.kind = 'movie' AND v.external_id = search_fts.external_id
                        LEFT JOIN categories cat
                          ON cat.portal_id = v.portal_id AND cat.kind = 'movie' AND cat.external_id = v.category_external_id
                        LEFT JOIN category_prefs cp
                          ON cp.portal_id = v.portal_id AND cp.kind = 'movie' AND cp.external_id = v.category_external_id
                        WHERE search_fts MATCH ?
                          AND search_fts.portal_id = ?
                          AND search_fts.item_type = 'movie'
                          AND COALESCE(cp.hidden, 0) = 0
                          AND (? = '1' OR (v.censored = 0 AND COALESCE(cat.censored, 0) = 0))
                          $catClause
                        LIMIT ?
                        """.trimIndent(),
                        args
                    ).use { c ->
                        while (c.moveToNext()) movieIds.add(c.getString(0))
                    }
                } catch (_: SQLiteException) {
                    // Fall through to LIKE fallback below
                }
            }

            // Query 3: Series (independent limit)
            if (searchSeries) {
                try {
                    val catClause = if (cleanCategory != null) " AND v.category_external_id = ? " else ""
                    val args = buildList {
                        add(ftsQuery); add(portalId); add(adultFlag)
                        if (cleanCategory != null) add(cleanCategory)
                        add(safeLimit.toString())
                    }.toTypedArray()
                    db.rawQuery(
                        """
                        SELECT v.external_id
                        FROM search_fts
                        CROSS JOIN vod_items v
                          ON v.portal_id = search_fts.portal_id AND v.kind = 'series' AND v.external_id = search_fts.external_id
                        LEFT JOIN categories cat
                          ON cat.portal_id = v.portal_id
                         AND cat.kind = $VOD_SERIES_CAT_KIND_EXPR
                         AND cat.external_id = v.category_external_id
                        LEFT JOIN category_prefs cp
                          ON cp.portal_id = v.portal_id
                         AND cp.kind = $VOD_SERIES_CAT_KIND_EXPR
                         AND cp.external_id = v.category_external_id
                        WHERE search_fts MATCH ?
                          AND search_fts.portal_id = ?
                          AND search_fts.item_type = 'series'
                          AND COALESCE(cp.hidden, 0) = 0
                          AND (? = '1' OR (v.censored = 0 AND COALESCE(cat.censored, 0) = 0))
                          $catClause
                        LIMIT ?
                        """.trimIndent(),
                        args
                    ).use { c ->
                        while (c.moveToNext()) seriesIds.add(c.getString(0))
                    }
                } catch (_: SQLiteException) {
                    // Fall through to LIKE fallback below
                }
            }
        }

        // LIKE fallback per kind when FTS4 yields no results (e.g. punctuation or substring query)
        val likeArg = "%$trimmed%"
        if (searchLive && liveIds.isEmpty()) {
            val catClause = if (cleanCategory != null) " AND c.category_external_id = ? " else ""
            val args = buildList {
                add(portalId); add(adultFlag)
                if (cleanCategory != null) add(cleanCategory)
                add(likeArg); add(safeLimit.toString())
            }.toTypedArray()
            db.rawQuery(
                """
                SELECT c.external_id
                FROM channels c
                LEFT JOIN categories cat
                  ON cat.portal_id = c.portal_id AND cat.kind = 'live' AND cat.external_id = c.category_external_id
                LEFT JOIN category_prefs cp
                  ON cp.portal_id = c.portal_id AND cp.kind = 'live' AND cp.external_id = c.category_external_id
                WHERE c.portal_id = ?
                  AND COALESCE(cp.hidden, 0) = 0
                  AND (? = '1' OR (c.censored = 0 AND COALESCE(cat.censored, 0) = 0))
                  $catClause
                  AND c.name LIKE ?
                ORDER BY c.number ASC
                LIMIT ?
                """.trimIndent(),
                args
            ).use { c ->
                while (c.moveToNext()) liveIds.add(c.getString(0))
            }
        }

        if (searchMovie && movieIds.isEmpty()) {
            val catClause = if (cleanCategory != null) " AND v.category_external_id = ? " else ""
            val args = buildList {
                add(portalId); add(adultFlag)
                if (cleanCategory != null) add(cleanCategory)
                add(likeArg); add(likeArg); add(likeArg); add(safeLimit.toString())
            }.toTypedArray()
            db.rawQuery(
                """
                SELECT v.external_id
                FROM vod_items v
                LEFT JOIN categories cat
                  ON cat.portal_id = v.portal_id AND cat.kind = 'movie' AND cat.external_id = v.category_external_id
                LEFT JOIN category_prefs cp
                  ON cp.portal_id = v.portal_id AND cp.kind = 'movie' AND cp.external_id = v.category_external_id
                WHERE v.portal_id = ?
                  AND v.kind = 'movie'
                  AND COALESCE(cp.hidden, 0) = 0
                  AND (? = '1' OR (v.censored = 0 AND COALESCE(cat.censored, 0) = 0))
                  $catClause
                  AND (v.title LIKE ? OR v.clean_title LIKE ? OR v.genres LIKE ?)
                ORDER BY v.rating DESC
                LIMIT ?
                """.trimIndent(),
                args
            ).use { c ->
                while (c.moveToNext()) movieIds.add(c.getString(0))
            }
        }

        if (searchSeries && seriesIds.isEmpty()) {
            val catClause = if (cleanCategory != null) " AND v.category_external_id = ? " else ""
            val args = buildList {
                add(portalId); add(adultFlag)
                if (cleanCategory != null) add(cleanCategory)
                add(likeArg); add(likeArg); add(likeArg); add(safeLimit.toString())
            }.toTypedArray()
            db.rawQuery(
                """
                SELECT v.external_id
                FROM vod_items v
                LEFT JOIN categories cat
                  ON cat.portal_id = v.portal_id
                 AND cat.kind = $VOD_SERIES_CAT_KIND_EXPR
                 AND cat.external_id = v.category_external_id
                LEFT JOIN category_prefs cp
                  ON cp.portal_id = v.portal_id
                 AND cp.kind = $VOD_SERIES_CAT_KIND_EXPR
                 AND cp.external_id = v.category_external_id
                WHERE v.portal_id = ?
                  AND v.kind = 'series'
                  AND COALESCE(cp.hidden, 0) = 0
                  AND (? = '1' OR (v.censored = 0 AND COALESCE(cat.censored, 0) = 0))
                  $catClause
                  AND (v.title LIKE ? OR v.clean_title LIKE ? OR v.genres LIKE ?)
                ORDER BY v.rating DESC
                LIMIT ?
                """.trimIndent(),
                args
            ).use { c ->
                while (c.moveToNext()) seriesIds.add(c.getString(0))
            }
        }

        val liveItems = if (searchLive) fetchChannelsByIds(db, portalId, liveIds.toList(), favSet, epgOffsetSec) else emptyList()
        val movieItems = if (searchMovie) fetchVodByIds(db, portalId, "movie", movieIds.toList(), favSet) else emptyList()
        val seriesItems = if (searchSeries) fetchVodByIds(db, portalId, "series", seriesIds.toList(), favSet) else emptyList()

        return SearchResults(
            query = trimmed,
            elapsedMs = elapsedMsSince(startNanos),
            live = liveItems,
            movies = movieItems,
            series = seriesItems
        )
    }

    /**
     * Bulletproof smart resume lookup:
     * 1. Exact (portal_id, profile_id, item_type, external_id)
     * 2. Cross-portal / re-indexed fallback by (profile_id, item_type, tmdb_id) for movies
     * 3. Cross-portal / HD<->4K fallback by (profile_id, item_type, content_key)
     * 4. Title-key fallback if item was enriched with TMDB after initial playback
     */
    fun getProgressForItem(
        profileId: Long,
        itemType: String,
        externalId: String,
        portalId: String = "",
        contentKey: String = "",
        tmdbId: Int? = null,
        fallbackContentKey: String = ""
    ): WatchProgressItem? {
        val db = readableDatabase

        // 1. Exact portal + external_id match
        val exact = db.rawQuery(
            """
            SELECT $PROGRESS_SELECT_COLUMNS
            FROM watch_progress
            WHERE portal_id = ? AND profile_id = ? AND item_type = ? AND external_id = ?
            LIMIT 1
            """.trimIndent(),
            arrayOf(portalId, profileId.toString(), itemType, externalId)
        ).use { c -> if (c.moveToFirst()) readWatchProgress(c) else null }
        if (exact != null) return exact

        // 2. TMDB ID match across portals / HD<->4K copies (movies)
        if (tmdbId != null && tmdbId > 0 && itemType == "movie") {
            val byTmdb = db.rawQuery(
                """
                SELECT $PROGRESS_SELECT_COLUMNS
                FROM watch_progress
                WHERE profile_id = ? AND item_type = ? AND tmdb_id = ?
                ORDER BY updated_at DESC
                LIMIT 1
                """.trimIndent(),
                arrayOf(profileId.toString(), itemType, tmdbId.toString())
            ).use { c -> if (c.moveToFirst()) readWatchProgress(c) else null }
            if (byTmdb != null) return byTmdb
        }

        // 3. Normalized content_key match across portals / re-indexed IDs
        val cleanKey = contentKey.trim()
        if (cleanKey.isNotEmpty()) {
            val byKey = db.rawQuery(
                """
                SELECT $PROGRESS_SELECT_COLUMNS
                FROM watch_progress
                WHERE profile_id = ? AND item_type = ? AND content_key = ?
                ORDER BY updated_at DESC
                LIMIT 1
                """.trimIndent(),
                arrayOf(profileId.toString(), itemType, cleanKey)
            ).use { c -> if (c.moveToFirst()) readWatchProgress(c) else null }
            if (byKey != null) return byKey
        }

        // 4. Secondary title-based content_key fallback (e.g. watched before TMDB enrichment)
        val cleanFallbackKey = fallbackContentKey.trim()
        if (cleanFallbackKey.isNotEmpty() && cleanFallbackKey != cleanKey) {
            return db.rawQuery(
                """
                SELECT $PROGRESS_SELECT_COLUMNS
                FROM watch_progress
                WHERE profile_id = ? AND item_type = ? AND content_key = ?
                ORDER BY updated_at DESC
                LIMIT 1
                """.trimIndent(),
                arrayOf(profileId.toString(), itemType, cleanFallbackKey)
            ).use { c -> if (c.moveToFirst()) readWatchProgress(c) else null }
        }

        return null
    }

    fun upsertProgress(
        profileId: Long,
        itemType: String,
        externalId: String,
        seriesExternalId: String = "",
        seasonNum: Int? = null,
        episodeNum: Int? = null,
        title: String = "",
        poster: String = "",
        positionSec: Long,
        durationSec: Long,
        completedOverride: Boolean? = null,
        portalId: String = "",
        contentKey: String = "",
        tmdbId: Int? = null
    ): WatchProgressItem {
        synchronized(writeLock) {
            val db = writableDatabase
            val existing = getProgressForItem(
                profileId = profileId,
                itemType = itemType,
                externalId = externalId,
                portalId = portalId
            )
            val safePos = positionSec.coerceAtLeast(0L)
            val safeDur = durationSec.coerceAtLeast(0L)
            val isCompleted = completedOverride ?: (
                itemType != "live" &&
                    safeDur > 0L &&
                    safePos.toDouble() / safeDur.toDouble() >= 0.92
                )
            val now = nowSec()

            val finalSeriesId = seriesExternalId.ifBlank { existing?.seriesExternalId.orEmpty() }
            val finalSeason = seasonNum ?: existing?.seasonNum
            val finalEpisode = episodeNum ?: existing?.episodeNum
            val finalTitle = title.ifBlank { existing?.title.orEmpty() }
            val finalPoster = poster.ifBlank { existing?.poster.orEmpty() }
            val finalTmdbId = tmdbId ?: existing?.tmdbId
            val finalContentKey = contentKey.trim().ifBlank {
                existing?.contentKey.orEmpty().ifBlank {
                    val (clean, yr) = TitleCleaner.cleanMediaTitle(finalTitle)
                    TitleCleaner.buildContentKey(
                        itemType = itemType,
                        cleanTitle = clean,
                        year = yr,
                        seriesTitle = finalTitle.substringBefore("•").trim(),
                        seasonNum = finalSeason,
                        episodeNum = finalEpisode,
                        tmdbId = finalTmdbId
                    )
                }
            }

            val values = ContentValues().apply {
                put("portal_id", portalId)
                put("profile_id", profileId)
                put("item_type", itemType)
                put("external_id", externalId)
                put("series_external_id", finalSeriesId)
                if (finalSeason != null) put("season_num", finalSeason) else putNull("season_num")
                if (finalEpisode != null) put("episode_num", finalEpisode) else putNull("episode_num")
                put("title", finalTitle)
                put("poster", finalPoster)
                put("position_sec", safePos)
                put("duration_sec", safeDur)
                put("completed", if (isCompleted) 1 else 0)
                put("content_key", finalContentKey)
                if (finalTmdbId != null) put("tmdb_id", finalTmdbId) else putNull("tmdb_id")
                put("updated_at", now)
            }
            db.insertWithOnConflict("watch_progress", null, values, SQLiteDatabase.CONFLICT_REPLACE)

            return WatchProgressItem(
                profileId = profileId,
                itemType = itemType,
                externalId = externalId,
                seriesExternalId = finalSeriesId,
                seasonNum = finalSeason,
                episodeNum = finalEpisode,
                title = finalTitle,
                poster = finalPoster,
                positionSec = safePos,
                durationSec = safeDur,
                completed = isCompleted,
                updatedAt = now,
                contentKey = finalContentKey,
                tmdbId = finalTmdbId
            )
        }
    }

    fun toggleFavorite(
        profileId: Long,
        itemType: String,
        externalId: String,
        portalId: String = ""
    ): Boolean {
        synchronized(writeLock) {
            val db = writableDatabase
            val deleted = db.delete(
                "favorites",
                "portal_id = ? AND profile_id = ? AND item_type = ? AND external_id = ?",
                arrayOf(portalId, profileId.toString(), itemType, externalId)
            )
            if (deleted > 0) {
                return false
            }
            val values = ContentValues().apply {
                put("portal_id", portalId)
                put("profile_id", profileId)
                put("item_type", itemType)
                put("external_id", externalId)
                put("created_at", nowSec())
            }
            db.insertWithOnConflict("favorites", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            return true
        }
    }

    fun getFavorites(
        profileId: Long = 1L,
        portalId: String = "",
        includeAdult: Boolean = false
    ): List<FavoriteItem> {
        val db = readableDatabase
        val adultFlag = if (includeAdult) "1" else "0"
        val out = ArrayList<FavoriteItem>()
        db.rawQuery(
            """
            SELECT f.item_type, f.external_id,
                   c.name AS ch_name, c.logo AS ch_logo, c.number AS ch_number,
                   COALESCE(cat_live.title, '') AS ch_cat,
                   v.title AS vod_title, v.poster AS vod_poster, v.backdrop AS vod_backdrop,
                   v.rating AS vod_rating, v.year AS vod_year,
                   COALESCE(cat_vod.title, '') AS vod_cat
            FROM favorites f
            LEFT JOIN channels c
              ON f.item_type = 'live' AND c.portal_id = f.portal_id AND c.external_id = f.external_id
            LEFT JOIN categories cat_live
              ON f.item_type = 'live' AND cat_live.portal_id = c.portal_id
                 AND cat_live.kind = 'live' AND cat_live.external_id = c.category_external_id
            LEFT JOIN vod_items v
              ON f.item_type IN ('movie', 'series') AND v.portal_id = f.portal_id
                 AND v.kind = f.item_type AND v.external_id = f.external_id
            LEFT JOIN categories cat_vod
              ON f.item_type IN ('movie', 'series') AND cat_vod.portal_id = v.portal_id
                 AND cat_vod.kind = v.kind AND cat_vod.external_id = v.category_external_id
            WHERE f.portal_id = ?
              AND f.profile_id = ?
              AND (? = '1' OR (
                  COALESCE(c.censored, 0) = 0 AND COALESCE(cat_live.censored, 0) = 0
                  AND COALESCE(v.censored, 0) = 0 AND COALESCE(cat_vod.censored, 0) = 0
              ))
            ORDER BY f.created_at DESC
            """.trimIndent(),
            arrayOf(portalId, profileId.toString(), adultFlag)
        ).use { c ->
            while (c.moveToNext()) {
                val itemType = c.getString(0)
                val extId = c.getString(1)
                if (itemType == "live") {
                    val name = c.getString(2) ?: continue
                    val number = if (c.isNull(4)) null else c.getInt(4)
                    val chCat = c.getString(5).orEmpty()
                    val subtitle = buildString {
                        if (number != null && number > 0) append("Ch $number")
                        if (chCat.isNotBlank()) {
                            if (isNotEmpty()) append(" • ")
                            append(chCat)
                        }
                    }
                    out.add(
                        FavoriteItem(
                            itemType = itemType,
                            externalId = extId,
                            title = name,
                            subtitle = subtitle,
                            poster = c.getString(3).orEmpty(),
                            backdrop = "",
                            rating = 0.0,
                            year = null,
                            number = number
                        )
                    )
                } else {
                    val title = c.getString(6) ?: continue
                    val year = if (c.isNull(10)) null else c.getInt(10)
                    val vodCat = c.getString(11).orEmpty()
                    val subtitle = listOfNotNull(
                        year?.toString(),
                        vodCat.takeIf { it.isNotBlank() }
                    ).joinToString(" • ")
                    out.add(
                        FavoriteItem(
                            itemType = itemType,
                            externalId = extId,
                            title = title,
                            subtitle = subtitle,
                            poster = c.getString(7).orEmpty(),
                            backdrop = c.getString(8).orEmpty(),
                            rating = c.getDouble(9),
                            year = year,
                            number = null
                        )
                    )
                }
            }
        }
        return out
    }

    fun getProfiles(): List<Profile> {
        val db = readableDatabase
        val out = ArrayList<Profile>()
        db.rawQuery(
            "SELECT id, name, avatar_color, created_at FROM profiles ORDER BY id ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    Profile(
                        id = c.getLong(0),
                        name = c.getString(1),
                        avatarColor = c.getString(2).orEmpty().ifBlank { "#E50914" },
                        createdAt = c.getLong(3)
                    )
                )
            }
        }
        return out
    }

    fun createProfile(name: String, avatarColor: String = "#E50914"): Profile {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "Profile name cannot be empty" }
        val cleanColor = avatarColor.trim().ifBlank { "#E50914" }
        synchronized(writeLock) {
            val db = writableDatabase
            val now = nowSec()
            val values = ContentValues().apply {
                put("name", cleanName)
                put("avatar_color", cleanColor)
                put("created_at", now)
            }
            val newId = db.insertOrThrow("profiles", null, values)
            return Profile(
                id = newId,
                name = cleanName,
                avatarColor = cleanColor,
                createdAt = now
            )
        }
    }

    fun deleteProfile(profileId: Long): Boolean {
        if (profileId == 1L) return false
        synchronized(writeLock) {
            val db = writableDatabase
            return db.delete("profiles", "id = ?", arrayOf(profileId.toString())) > 0
        }
    }

    fun getUnenrichedVodItems(
        limit: Int = 30,
        portalId: String = ""
    ): List<VodItem> {
        val db = readableDatabase
        val out = ArrayList<VodItem>()
        db.rawQuery(
            """
            SELECT $VOD_SELECT_COLUMNS
            FROM vod_items v
            LEFT JOIN categories cat
              ON cat.portal_id = v.portal_id
             AND cat.kind = $VOD_CAT_KIND_EXPR
             AND cat.external_id = v.category_external_id
            WHERE v.portal_id = ? AND v.tmdb_enriched = 0
            ORDER BY v.rating DESC, v.added_at DESC, v.id ASC
            LIMIT ?
            """.trimIndent(),
            arrayOf(portalId, limit.coerceAtLeast(1).toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(readVodItem(c, emptySet()))
            }
        }
        return out
    }

    fun countUnenrichedVodItems(portalId: String = ""): Int =
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM vod_items WHERE portal_id = ? AND tmdb_enriched = 0",
            arrayOf(portalId)
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    fun applyTmdbEnrichment(
        kind: String,
        externalId: String,
        tmdbId: Int,
        poster: String,
        backdrop: String,
        overview: String,
        rating: Double,
        runtimeMin: Int,
        genres: List<String>,
        director: String,
        actors: String,
        trailerKey: String,
        year: Int?,
        portalId: String = ""
    ) {
        synchronized(writeLock) {
            val db = writableDatabase
            val values = ContentValues().apply {
                put("tmdb_id", tmdbId)
                put("tmdb_enriched", 1)
                if (poster.isNotBlank()) put("poster", poster)
                if (backdrop.isNotBlank()) put("backdrop", backdrop)
                if (overview.isNotBlank()) put("overview", overview)
                if (rating > 0.0) put("rating", rating)
                if (runtimeMin > 0) put("runtime_min", runtimeMin)
                if (genres.isNotEmpty()) put("genres", encodeGenres(genres))
                if (director.isNotBlank()) put("director", director)
                if (actors.isNotBlank()) put("actors", actors)
                if (trailerKey.isNotBlank()) put("trailer_key", trailerKey)
                if (year != null) put("year", year)
                put("updated_at", nowSec())
            }
            db.update(
                "vod_items",
                values,
                "portal_id = ? AND kind = ? AND external_id = ?",
                arrayOf(portalId, kind, externalId)
            )
        }
    }

    fun getCounts(portalId: String = ""): CatalogCounts {
        val db = readableDatabase
        val args = arrayOf(portalId)
        return CatalogCounts(
            channels = queryCount(db, "SELECT COUNT(*) FROM channels WHERE portal_id = ?", args),
            movies = queryCount(db, "SELECT COUNT(*) FROM vod_items WHERE portal_id = ? AND kind = 'movie'", args),
            series = queryCount(db, "SELECT COUNT(*) FROM vod_items WHERE portal_id = ? AND kind = 'series'", args),
            episodes = queryCount(db, "SELECT COUNT(*) FROM series_episodes WHERE portal_id = ?", args),
            epg = queryCount(db, "SELECT COUNT(*) FROM epg_programs WHERE portal_id = ?", args)
        )
    }

    /**
     * Bounded FIFO/LRU cache cleanup so local storage mirrors portal retention and never grows
     * indefinitely on 8 GB Fire TV sticks. Strictly protects Favorites and Continue Watching items.
     */
    fun enforceFifoCacheLimits(
        portalId: String = "",
        maxVodPerKind: Int = 2500,
        maxEpisodes: Int = 1500,
        maxEpgRows: Int = 8000
    ): Int {
        var totalEvicted = 0
        synchronized(writeLock) {
            val db = writableDatabase
            val now = nowSec()
            db.beginTransaction()
            try {
                // 1. Prune expired EPG (> 2h old) then cap total EPG rows
                totalEvicted += db.delete(
                    "epg_programs",
                    "portal_id = ? AND end_ts < ?",
                    arrayOf(portalId, (now - 7200L).toString())
                )
                val epgCount = queryCount(
                    db,
                    "SELECT COUNT(*) FROM epg_programs WHERE portal_id = ?",
                    arrayOf(portalId)
                )
                if (epgCount > maxEpgRows) {
                    val excess = epgCount - maxEpgRows
                    db.execSQL(
                        """
                        DELETE FROM epg_programs
                        WHERE id IN (
                            SELECT id FROM epg_programs
                            WHERE portal_id = ?
                            ORDER BY end_ts ASC, id ASC
                            LIMIT ?
                        )
                        """.trimIndent(),
                        arrayOf(portalId, excess)
                    )
                    totalEvicted += excess
                }

                // 2. Cap cached movies & series per kind (FIFO by updated_at), protecting Favorites & Progress
                for (kind in listOf("movie", "series")) {
                    val kindCount = queryCount(
                        db,
                        "SELECT COUNT(*) FROM vod_items WHERE portal_id = ? AND kind = ?",
                        arrayOf(portalId, kind)
                    )
                    if (kindCount > maxVodPerKind) {
                        val excess = kindCount - maxVodPerKind
                        val evictIds = ArrayList<String>(excess)
                        val evictedCategories = LinkedHashSet<String>()
                        evictedCategories.add("*")
                        db.rawQuery(
                            """
                            SELECT v.external_id, v.category_external_id
                            FROM vod_items v
                            WHERE v.portal_id = ? AND v.kind = ?
                              AND NOT EXISTS (
                                  SELECT 1 FROM favorites f
                                  WHERE f.portal_id = v.portal_id AND f.item_type = v.kind AND f.external_id = v.external_id
                              )
                              AND NOT EXISTS (
                                  SELECT 1 FROM watch_progress wp
                                  WHERE wp.portal_id = v.portal_id
                                    AND (wp.external_id = v.external_id OR wp.series_external_id = v.external_id)
                              )
                            ORDER BY v.updated_at ASC, v.id ASC
                            LIMIT ?
                            """.trimIndent(),
                            arrayOf(portalId, kind, excess.toString())
                        ).use { c ->
                            while (c.moveToNext()) {
                                evictIds.add(c.getString(0))
                                val catId = c.getString(1).orEmpty().trim()
                                if (catId.isNotEmpty()) evictedCategories.add(catId)
                            }
                        }

                        if (evictIds.isNotEmpty()) {
                            deleteFtsRows(db, portalId, kind, evictIds)
                            for (chunk in evictIds.chunked(SQLITE_IN_CHUNK)) {
                                val placeholders = chunk.joinToString(",") { "?" }
                                val args = ArrayList<String>(chunk.size + 2).apply {
                                    add(portalId)
                                    add(kind)
                                    addAll(chunk)
                                }.toTypedArray()
                                totalEvicted += db.delete(
                                    "vod_items",
                                    "portal_id = ? AND kind = ? AND external_id IN ($placeholders)",
                                    args
                                )
                            }
                            // Mark evicted categories refetchable so pruned items remain reachable on browse
                            for (catChunk in evictedCategories.toList().chunked(SQLITE_IN_CHUNK)) {
                                val placeholders = catChunk.joinToString(",") { "?" }
                                val args = ArrayList<Any>(catChunk.size + 2).apply {
                                    add(portalId)
                                    add(kind)
                                    addAll(catChunk)
                                }.toTypedArray()
                                db.execSQL(
                                    """
                                    UPDATE category_sync_state
                                    SET has_more = 1, next_page = 1
                                    WHERE portal_id = ? AND kind = ? AND category_external_id IN ($placeholders)
                                    """.trimIndent(),
                                    args
                                )
                            }
                        }
                    }
                }

                // 3. Cap cached episodes atomically by whole series (never half-evicting a series),
                // protecting active watch_progress and favorite series.
                val epCount = queryCount(
                    db,
                    "SELECT COUNT(*) FROM series_episodes WHERE portal_id = ?",
                    arrayOf(portalId)
                )
                if (epCount > maxEpisodes) {
                    val excess = epCount - maxEpisodes
                    val seriesToEvict = ArrayList<String>()
                    var plannedRemovals = 0
                    db.rawQuery(
                        """
                        SELECT se.series_external_id, COUNT(*) AS ep_cnt, MIN(se.id) AS oldest_id
                        FROM series_episodes se
                        WHERE se.portal_id = ?
                          AND NOT EXISTS (
                              SELECT 1 FROM watch_progress wp
                              WHERE wp.portal_id = se.portal_id
                                AND (wp.external_id = se.external_id OR wp.series_external_id = se.series_external_id)
                          )
                          AND NOT EXISTS (
                              SELECT 1 FROM favorites f
                              WHERE f.portal_id = se.portal_id AND f.item_type = 'series'
                                AND f.external_id = se.series_external_id
                          )
                        GROUP BY se.series_external_id
                        ORDER BY oldest_id ASC
                        """.trimIndent(),
                        arrayOf(portalId)
                    ).use { c ->
                        while (c.moveToNext() && plannedRemovals < excess) {
                            seriesToEvict.add(c.getString(0))
                            plannedRemovals += c.getInt(1)
                        }
                    }
                    if (seriesToEvict.isNotEmpty()) {
                        for (chunk in seriesToEvict.chunked(SQLITE_IN_CHUNK)) {
                            val placeholders = chunk.joinToString(",") { "?" }
                            val args = ArrayList<String>(chunk.size + 1).apply {
                                add(portalId)
                                addAll(chunk)
                            }.toTypedArray()
                            totalEvicted += db.delete(
                                "series_episodes",
                                "portal_id = ? AND series_external_id IN ($placeholders)",
                                args
                            )
                        }
                    }
                }

                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
        return totalEvicted
    }

    private fun fetchChannelsByIds(
        db: SQLiteDatabase,
        portalId: String,
        orderedIds: List<String>,
        favSet: Set<Pair<String, String>>,
        epgOffsetSec: Long
    ): List<ChannelItem> {
        if (orderedIds.isEmpty()) return emptyList()
        val found = HashMap<String, ChannelItem>()
        for (chunk in orderedIds.chunked(SQLITE_IN_CHUNK)) {
            val placeholders = chunk.joinToString(",") { "?" }
            val args = ArrayList<String>(chunk.size + 1).apply {
                add(portalId)
                addAll(chunk)
            }.toTypedArray()
            db.rawQuery(
                """
                SELECT c.external_id, c.number, c.name, c.category_external_id,
                       COALESCE(cat.title, '') AS category_title, c.cmd, c.logo, c.hd, c.censored
                FROM channels c
                LEFT JOIN categories cat
                  ON cat.portal_id = c.portal_id AND cat.kind = 'live' AND cat.external_id = c.category_external_id
                WHERE c.portal_id = ? AND c.external_id IN ($placeholders)
                """.trimIndent(),
                args
            ).use { c ->
                while (c.moveToNext()) {
                    val extId = c.getString(0)
                    found[extId] = ChannelItem(
                        externalId = extId,
                        number = c.getInt(1),
                        name = c.getString(2),
                        categoryExternalId = c.getString(3).orEmpty(),
                        categoryTitle = c.getString(4).orEmpty(),
                        cmd = c.getString(5).orEmpty(),
                        logo = c.getString(6).orEmpty(),
                        hd = c.getInt(7) != 0,
                        isFavorite = ("live" to extId) in favSet,
                        censored = c.getInt(8) != 0
                    )
                }
            }
        }
        val ordered = orderedIds.mapNotNull { found[it] }
        return hydrateChannelsWithNowNext(db, ordered, nowSec(), portalId, epgOffsetSec)
    }

    fun getChannelsByIds(
        orderedIds: List<String>,
        profileId: Long = 1L,
        portalId: String = "",
        epgOffsetSec: Long = 0L
    ): List<ChannelItem> {
        if (orderedIds.isEmpty()) return emptyList()
        val db = readableDatabase
        val favSet = loadFavoriteSet(db, portalId, profileId)
        return fetchChannelsByIds(db, portalId, orderedIds, favSet, epgOffsetSec)
    }

    fun getVodItemsByIds(
        kind: String,
        orderedIds: List<String>,
        profileId: Long = 1L,
        portalId: String = ""
    ): List<VodItem> {
        if (orderedIds.isEmpty()) return emptyList()
        val db = readableDatabase
        val favSet = loadFavoriteSet(db, portalId, profileId)
        return fetchVodByIds(db, portalId, kind, orderedIds, favSet)
    }

    private fun fetchVodByIds(
        db: SQLiteDatabase,
        portalId: String,
        kind: String,
        orderedIds: List<String>,
        favSet: Set<Pair<String, String>>
    ): List<VodItem> {
        if (orderedIds.isEmpty()) return emptyList()
        val found = HashMap<String, VodItem>()
        for (chunk in orderedIds.chunked(SQLITE_IN_CHUNK)) {
            val placeholders = chunk.joinToString(",") { "?" }
            val args = ArrayList<String>(chunk.size + 2).apply {
                add(portalId)
                add(kind)
                addAll(chunk)
            }.toTypedArray()
            db.rawQuery(
                """
                SELECT $VOD_SELECT_COLUMNS
                FROM vod_items v
                LEFT JOIN categories cat
                  ON cat.portal_id = v.portal_id
                 AND cat.kind = $VOD_CAT_KIND_EXPR
                 AND cat.external_id = v.category_external_id
                WHERE v.portal_id = ? AND v.kind = ? AND v.external_id IN ($placeholders)
                """.trimIndent(),
                args
            ).use { c ->
                while (c.moveToNext()) {
                    val item = readVodItem(c, favSet)
                    found[item.externalId] = item
                }
            }
        }
        return orderedIds.mapNotNull { found[it] }
    }

    private fun hydrateChannelsWithNowNext(
        db: SQLiteDatabase,
        channels: List<ChannelItem>,
        nowTs: Long,
        portalId: String,
        epgOffsetSec: Long
    ): List<ChannelItem> {
        if (channels.isEmpty()) return emptyList()
        val nowMap = HashMap<String, NowNextProgram>()
        val nextMap = HashMap<String, NowNextProgram>()
        val windowEnd = nowTs + 12 * 3600L
        val rawNowBound = nowTs - epgOffsetSec
        val rawWindowEndBound = windowEnd - epgOffsetSec

        for (chunk in channels.map { it.externalId }.chunked(SQLITE_IN_CHUNK)) {
            val placeholders = chunk.joinToString(",") { "?" }
            val args = ArrayList<String>(chunk.size + 3).apply {
                add(portalId)
                addAll(chunk)
                add(rawNowBound.toString())
                add(rawWindowEndBound.toString())
            }.toTypedArray()

            db.rawQuery(
                """
                SELECT channel_external_id, start_ts, end_ts, title, description
                FROM epg_programs
                WHERE portal_id = ?
                  AND channel_external_id IN ($placeholders)
                  AND end_ts > ?
                  AND start_ts <= ?
                ORDER BY channel_external_id ASC, start_ts ASC
                """.trimIndent(),
                args
            ).use { c ->
                while (c.moveToNext()) {
                    val chId = c.getString(0)
                    val startTs = c.getLong(1) + epgOffsetSec
                    val endTs = c.getLong(2) + epgOffsetSec
                    val title = c.getString(3)
                    val desc = c.getString(4).orEmpty()

                    if (startTs <= nowTs && nowTs < endTs && chId !in nowMap) {
                        val span = (endTs - startTs).coerceAtLeast(1L)
                        val pct = (((nowTs - startTs).toFloat() / span.toFloat()) * 100f)
                            .coerceIn(0f, 100f)
                        nowMap[chId] = NowNextProgram(
                            title = title,
                            startTs = startTs,
                            endTs = endTs,
                            progressPct = (pct * 10f).roundToInt() / 10f,
                            description = desc
                        )
                    } else if (startTs >= nowTs && chId !in nextMap) {
                        val cur = nowMap[chId]
                        if (cur == null || startTs >= cur.endTs) {
                            nextMap[chId] = NowNextProgram(
                                title = title,
                                startTs = startTs,
                                endTs = endTs,
                                progressPct = 0f,
                                description = desc
                            )
                        }
                    }
                }
            }
        }

        return channels.map { ch ->
            ch.copy(
                nowPlaying = nowMap[ch.externalId],
                nextPlaying = nextMap[ch.externalId]
            )
        }
    }

    private fun loadFavoriteSet(
        db: SQLiteDatabase,
        portalId: String,
        profileId: Long
    ): Set<Pair<String, String>> {
        val out = HashSet<Pair<String, String>>()
        db.rawQuery(
            "SELECT item_type, external_id FROM favorites WHERE portal_id = ? AND profile_id = ?",
            arrayOf(portalId, profileId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(c.getString(0) to c.getString(1))
            }
        }
        return out
    }

    private fun readVodItem(c: Cursor, favSet: Set<Pair<String, String>>): VodItem {
        val extId = c.getString(0)
        val kind = c.getString(1)
        val title = c.getString(2).orEmpty()
        val cleanTitle = c.getString(3).orEmpty().ifBlank { title }
        return VodItem(
            externalId = extId,
            kind = kind,
            title = title,
            cleanTitle = cleanTitle,
            year = if (c.isNull(4)) null else c.getInt(4),
            categoryExternalId = c.getString(5).orEmpty(),
            categoryTitle = c.getString(6).orEmpty(),
            cmd = c.getString(7).orEmpty(),
            poster = c.getString(8).orEmpty(),
            backdrop = c.getString(9).orEmpty(),
            overview = c.getString(10).orEmpty(),
            rating = c.getDouble(11),
            runtimeMin = c.getInt(12),
            genres = decodeGenres(c.getString(13)),
            director = c.getString(14).orEmpty(),
            actors = c.getString(15).orEmpty(),
            trailerKey = c.getString(16).orEmpty(),
            tmdbId = if (c.isNull(17)) null else c.getInt(17),
            tmdbEnriched = c.getInt(18) != 0,
            isFavorite = (kind to extId) in favSet,
            addedAt = c.getLong(19),
            censored = c.getInt(20) != 0,
            sourceType = c.getString(21).orEmpty(),
            embeddedEpisodes = decodeIntList(c.getString(22))
        )
    }

    private fun readWatchProgress(c: Cursor): WatchProgressItem = WatchProgressItem(
        profileId = c.getLong(0),
        itemType = c.getString(1),
        externalId = c.getString(2),
        seriesExternalId = c.getString(3).orEmpty(),
        seasonNum = if (c.isNull(4)) null else c.getInt(4),
        episodeNum = if (c.isNull(5)) null else c.getInt(5),
        title = c.getString(6).orEmpty(),
        poster = c.getString(7).orEmpty(),
        positionSec = c.getLong(8),
        durationSec = c.getLong(9),
        completed = c.getInt(10) != 0,
        updatedAt = c.getLong(11),
        contentKey = c.getString(12).orEmpty(),
        tmdbId = if (c.isNull(13)) null else c.getInt(13)
    )

    private fun queryCount(db: SQLiteDatabase, sql: String, args: Array<String>? = null): Int =
        db.rawQuery(sql, args).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    private fun encodeGenres(genres: List<String>): String =
        JSONArray(genres.filter { it.isNotBlank() }).toString()

    private fun decodeGenres(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                val value = arr.optString(i, "").trim()
                if (value.isNotEmpty()) out.add(value)
            }
            out
        } catch (_: Exception) {
            raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        }
    }

    private fun encodeIntList(values: List<Int>): String =
        JSONArray(values.filter { it > 0 }.distinct().sorted()).toString()

    private fun decodeIntList(raw: String?): List<Int> {
        if (raw.isNullOrBlank() || raw == "[]") return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<Int>(arr.length())
            for (i in 0 until arr.length()) {
                val n = arr.optInt(i, -1)
                if (n > 0) out.add(n)
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun nowSec(): Long = System.currentTimeMillis() / 1000L

    private fun elapsedMsSince(startNanos: Long): Long =
        ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(0L)

    companion object {
        const val DB_NAME = "stalker_ott.db"
        const val DB_VERSION = 4
        private const val SQLITE_IN_CHUNK = 400

        private const val VOD_CAT_KIND_EXPR =
            "COALESCE((SELECT c2.kind FROM categories c2 WHERE c2.portal_id = v.portal_id " +
                "AND c2.kind = v.kind AND c2.external_id = v.category_external_id LIMIT 1), " +
                "CASE WHEN v.source_type = 'vod' THEN 'movie' ELSE v.kind END)"

        private const val VOD_SERIES_CAT_KIND_EXPR =
            "COALESCE((SELECT c2.kind FROM categories c2 WHERE c2.portal_id = v.portal_id " +
                "AND c2.kind = 'series' AND c2.external_id = v.category_external_id LIMIT 1), " +
                "CASE WHEN v.source_type = 'vod' THEN 'movie' ELSE 'series' END)"

        private const val VOD_SELECT_COLUMNS =
            "v.external_id, v.kind, v.title, v.clean_title, v.year, v.category_external_id, " +
                "COALESCE(cat.title, '') AS category_title, v.cmd, v.poster, v.backdrop, " +
                "v.overview, v.rating, v.runtime_min, v.genres, v.director, v.actors, " +
                "v.trailer_key, v.tmdb_id, v.tmdb_enriched, v.added_at, v.censored, " +
                "v.source_type, v.embedded_episodes"

        private const val PROGRESS_SELECT_COLUMNS =
            "profile_id, item_type, external_id, series_external_id, season_num, episode_num, " +
                "title, poster, position_sec, duration_sec, completed, updated_at, content_key, tmdb_id"
    }
}
