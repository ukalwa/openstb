package com.stalkerott.firetv.ui.components

import android.content.Context
import coil.Coil
import coil.ImageLoader
import coil.annotation.ExperimentalCoilApi
import coil.decode.SvgDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.stalkerott.firetv.data.StalkerClient
import com.stalkerott.firetv.data.StalkerParsers
import com.stalkerott.firetv.model.PortalConfig
import okhttp3.OkHttpClient
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Memory-disciplined Coil ImageLoader tailored for 32-bit Android TV / Fire TV Sticks:
 * - Conservative 10% RAM cache + allowRgb565 for opaque JPEGs while preserving GPU hardware bitmaps
 * - Crossfade disabled by default so rapid 15k-channel D-pad scrolling avoids alpha animation churn
 * - Scopes MAG User-Agent / X-User-Agent / Referer strictly to the configured portal host.
 */
object StalkerImageLoader {
    const val MEMORY_CACHE_PERCENT = 0.10
    const val DISK_CACHE_MAX_BYTES = 64L * 1024L * 1024L

    @Volatile
    private var instance: ImageLoader? = null

    @Volatile
    private var configuredPortalHost: String = ""

    @Volatile
    private var configuredPortalReferer: String = ""

    @Volatile
    private var configuredStbModel: String = "MAG250"

    private val scopedOkHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val req = chain.request()
                val portalHost = configuredPortalHost
                if (shouldAttachPortalHeaders(req.url.host, portalHost)) {
                    val builder = req.newBuilder()
                        .header("User-Agent", StalkerClient.DEFAULT_MAG_USER_AGENT)
                        .header("X-User-Agent", "Model: $configuredStbModel; Link: WiFi")
                    val referer = configuredPortalReferer
                    if (referer.isNotBlank()) {
                        builder.header("Referer", referer)
                    }
                    chain.proceed(builder.build())
                } else {
                    chain.proceed(req)
                }
            }
            .build()
    }

    fun updatePortalConfig(config: PortalConfig) {
        val origin = StalkerParsers.normalizeOrigin(config.portalUrl)
        configuredPortalHost = extractHost(origin)
        configuredPortalReferer = StalkerParsers.derivePortalReferer(config.portalUrl)
        configuredStbModel = config.stbModel.trim().ifBlank { "MAG250" }
    }

    internal fun shouldAttachPortalHeaders(requestUrlOrHost: String?, portalUrlOrHost: String?): Boolean {
        val reqHost = normalizeHost(requestUrlOrHost)
        val cfgHost = normalizeHost(portalUrlOrHost)
        if (reqHost.isEmpty() || cfgHost.isEmpty()) return false
        return reqHost == cfgHost
    }

    private fun normalizeHost(urlOrHost: String?): String {
        val raw = urlOrHost?.trim().orEmpty()
        if (raw.isEmpty()) return ""
        return if ("://" in raw) {
            extractHost(raw)
        } else {
            raw.substringBefore('/').substringBefore(':').lowercase(Locale.US)
        }
    }

    private fun extractHost(url: String): String {
        if (url.isBlank()) return ""
        return runCatching {
            URI(url).host?.trim()?.lowercase(Locale.US).orEmpty()
        }.getOrDefault("")
    }

    fun get(context: Context): ImageLoader {
        instance?.let { return it }
        return synchronized(this) {
            instance?.let { return it }
            val appContext = context.applicationContext
            val loader = ImageLoader.Builder(appContext)
                .okHttpClient(scopedOkHttpClient)
                .components {
                    add(SvgDecoder.Factory())
                }
                .memoryCache {
                    MemoryCache.Builder(appContext)
                        .maxSizePercent(MEMORY_CACHE_PERCENT)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(appContext.cacheDir.resolve("coil_cache"))
                        .maxSizeBytes(DISK_CACHE_MAX_BYTES)
                        .build()
                }
                .allowRgb565(true)
                .crossfade(false)
                .respectCacheHeaders(false)
                .build()
            Coil.setImageLoader(loader)
            instance = loader
            loader
        }
    }

    fun trimMemory(context: Context) {
        val loader = instance ?: return
        runCatching { loader.memoryCache?.clear() }
    }

    @OptIn(ExperimentalCoilApi::class)
    fun clearImageCache(context: Context) {
        val loader = instance ?: get(context)
        runCatching { loader.memoryCache?.clear() }
        runCatching { loader.diskCache?.clear() }
    }
}
