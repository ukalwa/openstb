package com.stalkerott.firetv.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.stalkerott.firetv.BuildConfig
import com.stalkerott.firetv.model.PortalConfig
import com.stalkerott.firetv.model.PortalProfile
import com.stalkerott.firetv.model.StbIdentityGenerator
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class AppPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val secretCipher: PrefsSecretCipher by lazy { PrefsSecretCipher() }
    private val profileLock = Any()

    init {
        ensurePortalProfilesInitialized()
    }

    /**
     * Migrates legacy single-portal settings into StbEmu-style Portal Profile #1 on upgrade,
     * or seeds a first-launch default profile with a random MAG OUI MAC (00:1A:79:XX:XX:XX)
     * and 13-char uppercase hex Serial Number persisted once.
     */
    private fun ensurePortalProfilesInitialized() {
        synchronized(profileLock) {
            val rawMeta = prefs.getString(KEY_PORTAL_PROFILES_META, null)
            if (!rawMeta.isNullOrBlank()) {
                val parsed = parsePortalProfileMetas(rawMeta)
                if (parsed.isNotEmpty()) {
                    val activeId = prefs.getString(KEY_ACTIVE_PORTAL_PROFILE_ID, null)
                    if (activeId.isNullOrBlank() || parsed.none { it.id == activeId }) {
                        prefs.edit().putString(KEY_ACTIVE_PORTAL_PROFILE_ID, parsed.first().id).apply()
                    }
                    return
                }
            }

            val legacyUrl = prefs.getString(KEY_PORTAL_URL, BuildConfig.DEFAULT_PORTAL_URL)?.trim().orEmpty()
            val legacyMac = getSecretString(KEY_PORTAL_MAC, BuildConfig.DEFAULT_PORTAL_MAC).trim()
                .ifEmpty { StbIdentityGenerator.generateMac() }
            val legacySn = getSecretString(KEY_PORTAL_SN, BuildConfig.DEFAULT_PORTAL_SN).trim()
                .ifEmpty { StbIdentityGenerator.generateSerialNumber() }
            val legacyModel = prefs.getString(KEY_STB_MODEL, BuildConfig.DEFAULT_STB_MODEL)
                ?.trim()
                .orEmpty()
                .ifBlank { DEFAULT_STB_MODEL }
            val legacyDid = getSecretString(KEY_DEVICE_ID, "").trim()
            val legacyDid2 = getSecretString(KEY_DEVICE_ID2, "").trim()
            val legacySig = getSecretString(KEY_SIGNATURE, "").trim()

            val defaultProfile = PortalProfile(
                id = DEFAULT_PORTAL_PROFILE_ID,
                name = deriveProfileName(legacyUrl, fallback = "Main Portal"),
                avatarColor = "#E50914",
                config = PortalConfig(
                    portalUrl = legacyUrl,
                    mac = legacyMac,
                    sn = legacySn,
                    stbModel = legacyModel,
                    deviceId = legacyDid,
                    deviceId2 = legacyDid2,
                    signature = legacySig
                ),
                createdAt = System.currentTimeMillis() / 1000L
            )
            persistPortalProfilesLocked(listOf(defaultProfile), activeId = defaultProfile.id)
        }
    }

    private data class PortalProfileMeta(
        val id: String,
        val name: String,
        val avatarColor: String,
        val portalUrl: String,
        val stbModel: String,
        val createdAt: Long
    )

    private fun parsePortalProfileMetas(raw: String): List<PortalProfileMeta> {
        val result = ArrayList<PortalProfileMeta>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                if (id.isEmpty()) continue
                result.add(
                    PortalProfileMeta(
                        id = id,
                        name = obj.optString("name", "Portal").trim().ifEmpty { "Portal" },
                        avatarColor = obj.optString("avatarColor", "#E50914").trim().ifEmpty { "#E50914" },
                        portalUrl = obj.optString("portalUrl", "").trim(),
                        stbModel = obj.optString("stbModel", DEFAULT_STB_MODEL).trim().ifEmpty { DEFAULT_STB_MODEL },
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis() / 1000L)
                    )
                )
            }
        } catch (_: Exception) {
            // Fall back to empty list so caller recreates default profile cleanly
        }
        return result
    }

    private fun loadPortalProfileFromMeta(meta: PortalProfileMeta): PortalProfile {
        val prefix = "$KEY_PORTAL_PROFILE_SECRET_PREFIX${meta.id}_"
        val mac = getSecretString("${prefix}mac", "").trim()
            .ifEmpty { StbIdentityGenerator.generateMac() }
        val sn = getSecretString("${prefix}sn", "").trim()
            .ifEmpty { StbIdentityGenerator.generateSerialNumber() }
        val deviceId = getSecretString("${prefix}did", "").trim()
        val deviceId2 = getSecretString("${prefix}did2", "").trim()
        val signature = getSecretString("${prefix}sig", "").trim()
        return PortalProfile(
            id = meta.id,
            name = meta.name,
            avatarColor = meta.avatarColor,
            config = PortalConfig(
                portalUrl = meta.portalUrl,
                mac = mac,
                sn = sn,
                stbModel = meta.stbModel,
                deviceId = deviceId,
                deviceId2 = deviceId2,
                signature = signature
            ),
            createdAt = meta.createdAt
        )
    }

    private fun persistPortalProfilesLocked(
        profiles: List<PortalProfile>,
        activeId: String
    ) {
        val safeProfiles = profiles.ifEmpty {
            listOf(
                PortalProfile(
                    id = DEFAULT_PORTAL_PROFILE_ID,
                    name = "Main Portal",
                    avatarColor = "#E50914",
                    config = PortalConfig(
                        mac = StbIdentityGenerator.generateMac(),
                        sn = StbIdentityGenerator.generateSerialNumber()
                    )
                )
            )
        }
        val safeActiveId = if (safeProfiles.any { it.id == activeId }) activeId else safeProfiles.first().id
        val arr = JSONArray()
        val editor = prefs.edit()
        for (p in safeProfiles) {
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name.trim().ifEmpty { "Portal" })
                    put("avatarColor", p.avatarColor.trim().ifEmpty { "#E50914" })
                    put("portalUrl", p.config.portalUrl.trim())
                    put("stbModel", p.config.stbModel.trim().ifEmpty { DEFAULT_STB_MODEL })
                    put("createdAt", p.createdAt)
                }
            )
            val prefix = "$KEY_PORTAL_PROFILE_SECRET_PREFIX${p.id}_"
            putSecretToEditor(editor, "${prefix}mac", p.config.mac.trim())
            putSecretToEditor(editor, "${prefix}sn", p.config.sn.trim())
            putSecretToEditor(editor, "${prefix}did", p.config.deviceId.trim())
            putSecretToEditor(editor, "${prefix}did2", p.config.deviceId2.trim())
            putSecretToEditor(editor, "${prefix}sig", p.config.signature.trim())
        }
        editor.putString(KEY_PORTAL_PROFILES_META, arr.toString())
        editor.putString(KEY_ACTIVE_PORTAL_PROFILE_ID, safeActiveId)

        // Mirror active profile into legacy keys for seamless backwards compatibility
        val activeConfig = safeProfiles.first { it.id == safeActiveId }.config
        editor.putString(KEY_PORTAL_URL, activeConfig.portalUrl.trim())
        editor.putString(KEY_STB_MODEL, activeConfig.stbModel.trim().ifBlank { DEFAULT_STB_MODEL })
        editor.putBoolean(KEY_IS_CONFIGURED, activeConfig.isConfigured)
        putSecretToEditor(editor, KEY_PORTAL_MAC, activeConfig.mac.trim())
        putSecretToEditor(editor, KEY_PORTAL_SN, activeConfig.sn.trim())
        putSecretToEditor(editor, KEY_DEVICE_ID, activeConfig.deviceId.trim())
        putSecretToEditor(editor, KEY_DEVICE_ID2, activeConfig.deviceId2.trim())
        putSecretToEditor(editor, KEY_SIGNATURE, activeConfig.signature.trim())
        editor.apply()
    }

    fun getPortalProfiles(): List<PortalProfile> = synchronized(profileLock) {
        ensurePortalProfilesInitialized()
        val raw = prefs.getString(KEY_PORTAL_PROFILES_META, null).orEmpty()
        parsePortalProfileMetas(raw).map(::loadPortalProfileFromMeta)
    }

    fun getActivePortalProfileId(): String = synchronized(profileLock) {
        ensurePortalProfilesInitialized()
        prefs.getString(KEY_ACTIVE_PORTAL_PROFILE_ID, DEFAULT_PORTAL_PROFILE_ID)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: DEFAULT_PORTAL_PROFILE_ID
    }

    fun getActivePortalProfile(): PortalProfile = synchronized(profileLock) {
        val profiles = getPortalProfiles()
        val activeId = getActivePortalProfileId()
        profiles.firstOrNull { it.id == activeId } ?: profiles.first()
    }

    fun savePortalProfile(profile: PortalProfile, makeActive: Boolean = false): PortalProfile =
        synchronized(profileLock) {
            val current = getPortalProfiles().toMutableList()
            val clean = profile.copy(
                id = profile.id.trim().ifEmpty { "portal_${UUID.randomUUID().toString().take(8)}" },
                name = profile.name.trim().ifEmpty { deriveProfileName(profile.config.portalUrl, "Portal") },
                avatarColor = profile.avatarColor.trim().ifEmpty { "#E50914" },
                config = profile.config.copy(
                    portalUrl = profile.config.portalUrl.trim(),
                    mac = profile.config.mac.trim().ifEmpty { StbIdentityGenerator.generateMac() },
                    sn = profile.config.sn.trim(),
                    stbModel = profile.config.stbModel.trim().ifEmpty { DEFAULT_STB_MODEL },
                    deviceId = profile.config.deviceId.trim(),
                    deviceId2 = profile.config.deviceId2.trim(),
                    signature = profile.config.signature.trim()
                )
            )
            val idx = current.indexOfFirst { it.id == clean.id }
            if (idx >= 0) current[idx] = clean else current.add(clean)
            val activeId = if (makeActive) clean.id else getActivePortalProfileId()
            persistPortalProfilesLocked(current, activeId)
            clean
        }

    fun createPortalProfile(
        name: String,
        portalUrl: String = "",
        avatarColor: String = "#3B82F6",
        stbModel: String = DEFAULT_STB_MODEL,
        makeActive: Boolean = true
    ): PortalProfile = synchronized(profileLock) {
        val fresh = PortalProfile(
            id = "portal_${UUID.randomUUID().toString().take(8)}",
            name = name.trim().ifEmpty { deriveProfileName(portalUrl, "New Portal") },
            avatarColor = avatarColor.trim().ifEmpty { "#3B82F6" },
            config = PortalConfig(
                portalUrl = portalUrl.trim(),
                mac = StbIdentityGenerator.generateMac(),
                sn = StbIdentityGenerator.generateSerialNumber(),
                stbModel = stbModel.trim().ifEmpty { DEFAULT_STB_MODEL }
            ),
            createdAt = System.currentTimeMillis() / 1000L
        )
        savePortalProfile(fresh, makeActive = makeActive)
    }

    fun setActivePortalProfile(profileId: String): PortalProfile? = synchronized(profileLock) {
        val profiles = getPortalProfiles()
        val match = profiles.firstOrNull { it.id == profileId } ?: return@synchronized null
        persistPortalProfilesLocked(profiles, activeId = match.id)
        match
    }

    fun deletePortalProfile(profileId: String): Boolean = synchronized(profileLock) {
        val current = getPortalProfiles()
        if (current.size <= 1) return@synchronized false
        val remaining = current.filterNot { it.id == profileId }
        if (remaining.size == current.size) return@synchronized false

        val prefix = "$KEY_PORTAL_PROFILE_SECRET_PREFIX${profileId}_"
        prefs.edit()
            .remove("${prefix}mac")
            .remove("${prefix}sn")
            .remove("${prefix}did")
            .remove("${prefix}did2")
            .remove("${prefix}sig")
            .apply()

        val nextActive = if (getActivePortalProfileId() == profileId) {
            remaining.first().id
        } else {
            getActivePortalProfileId()
        }
        persistPortalProfilesLocked(remaining, activeId = nextActive)
        true
    }

    fun getPortalConfig(): PortalConfig = getActivePortalProfile().config

    fun savePortalConfig(config: PortalConfig) {
        synchronized(profileLock) {
            val active = getActivePortalProfile()
            val updatedName = if (active.name == "Main Portal" && config.portalUrl.isNotBlank()) {
                deriveProfileName(config.portalUrl, fallback = active.name)
            } else {
                active.name
            }
            savePortalProfile(
                active.copy(name = updatedName, config = config),
                makeActive = true
            )
        }
    }

    var adultPin: String
        get() = getSecretString(KEY_ADULT_PIN, "").trim()
        set(value) {
            val editor = prefs.edit()
            val clean = value.trim()
            if (clean.isEmpty()) {
                editor.remove(KEY_ADULT_PIN)
            } else {
                putSecretToEditor(editor, KEY_ADULT_PIN, clean)
            }
            editor.apply()
        }

    var adultUnlocked: Boolean
        get() = prefs.getBoolean(KEY_ADULT_UNLOCKED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_ADULT_UNLOCKED, value).apply()
        }

    var epgOffsetHours: Int
        get() = prefs.getInt(KEY_EPG_OFFSET_HOURS, 0).coerceIn(MIN_EPG_OFFSET_HOURS, MAX_EPG_OFFSET_HOURS)
        set(value) {
            prefs.edit()
                .putInt(KEY_EPG_OFFSET_HOURS, value.coerceIn(MIN_EPG_OFFSET_HOURS, MAX_EPG_OFFSET_HOURS))
                .apply()
        }

    var lastNavDestination: String?
        get() = prefs.getString(KEY_LAST_NAV_DESTINATION, null)?.trim()?.takeIf { it.isNotEmpty() }
        set(value) {
            val editor = prefs.edit()
            val clean = value?.trim()?.takeIf { it.isNotEmpty() }
            if (clean == null) {
                editor.remove(KEY_LAST_NAV_DESTINATION)
            } else {
                editor.putString(KEY_LAST_NAV_DESTINATION, clean)
            }
            editor.apply()
        }

    var lastLiveCategoryId: String?
        get() = prefs.getString(KEY_LAST_LIVE_CATEGORY_ID, null)?.trim()?.takeIf { it.isNotEmpty() }
        set(value) {
            val editor = prefs.edit()
            val clean = value?.trim()?.takeIf { it.isNotEmpty() }
            if (clean == null) {
                editor.remove(KEY_LAST_LIVE_CATEGORY_ID)
            } else {
                editor.putString(KEY_LAST_LIVE_CATEGORY_ID, clean)
            }
            editor.apply()
        }

    fun getLastLiveCategoryId(portalId: String): String? {
        if (portalId.isBlank()) return lastLiveCategoryId
        return prefs.getString("$KEY_LAST_LIVE_CATEGORY_PREFIX$portalId", null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    fun setLastLiveCategoryId(portalId: String, categoryId: String?) {
        lastLiveCategoryId = categoryId
        if (portalId.isBlank()) return
        val key = "$KEY_LAST_LIVE_CATEGORY_PREFIX$portalId"
        val clean = categoryId?.trim()?.takeIf { it.isNotEmpty() }
        val editor = prefs.edit()
        if (clean == null) editor.remove(key) else editor.putString(key, clean)
        editor.apply()
    }

    fun getLastVodCategoryId(portalId: String, kind: String): String? {
        if (portalId.isBlank()) return null
        return prefs.getString("${KEY_LAST_VOD_CATEGORY_PREFIX}${portalId}_$kind", null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    fun setLastVodCategoryId(portalId: String, kind: String, categoryId: String?) {
        if (portalId.isBlank()) return
        val key = "${KEY_LAST_VOD_CATEGORY_PREFIX}${portalId}_$kind"
        val clean = categoryId?.trim()?.takeIf { it.isNotEmpty() }
        val editor = prefs.edit()
        if (clean == null) editor.remove(key) else editor.putString(key, clean)
        editor.apply()
    }

    fun getLastPlayedChannelId(portalId: String): String? {
        if (portalId.isBlank()) return null
        return prefs.getString("$KEY_LAST_CH_PREFIX$portalId", null)?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun getPreviousPlayedChannelId(portalId: String): String? {
        if (portalId.isBlank()) return null
        return prefs.getString("$KEY_PREV_CH_PREFIX$portalId", null)?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun recordPlayedChannel(portalId: String, channelId: String) {
        val clean = channelId.trim()
        if (portalId.isBlank() || clean.isEmpty()) return
        val current = getLastPlayedChannelId(portalId)
        val editor = prefs.edit()
        if (!current.isNullOrBlank() && current != clean) {
            editor.putString("$KEY_PREV_CH_PREFIX$portalId", current)
        }
        editor.putString("$KEY_LAST_CH_PREFIX$portalId", clean)
        editor.apply()
    }

    fun getRecentSearches(): List<String> {
        val raw = prefs.getString(KEY_RECENT_SEARCHES, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                arr.optString(i)?.trim()?.takeIf { it.isNotEmpty() }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addRecentSearch(query: String) {
        val clean = query.trim()
        if (clean.length < 2) return
        val updated = buildList {
            add(clean)
            for (existing in getRecentSearches()) {
                if (!existing.equals(clean, ignoreCase = true) && size < MAX_RECENT_SEARCHES) {
                    add(existing)
                }
            }
        }
        val arr = JSONArray()
        updated.forEach { arr.put(it) }
        prefs.edit().putString(KEY_RECENT_SEARCHES, arr.toString()).apply()
    }

    fun clearRecentSearches() {
        prefs.edit().remove(KEY_RECENT_SEARCHES).apply()
    }

    fun isAllChannelsSupported(portalId: String): Boolean {
        if (portalId.isBlank()) return true
        return prefs.getBoolean("$KEY_ALL_CHANNELS_SUPPORTED_PREFIX$portalId", true)
    }

    fun setAllChannelsSupported(portalId: String, supported: Boolean) {
        if (portalId.isBlank()) return
        prefs.edit().putBoolean("$KEY_ALL_CHANNELS_SUPPORTED_PREFIX$portalId", supported).apply()
    }

    fun isSeriesUsesVod(portalId: String): Boolean {
        if (portalId.isBlank()) return false
        return prefs.getBoolean("$KEY_SERIES_USES_VOD_PREFIX$portalId", false)
    }

    fun setSeriesUsesVod(portalId: String, usesVod: Boolean) {
        if (portalId.isBlank()) return
        prefs.edit().putBoolean("$KEY_SERIES_USES_VOD_PREFIX$portalId", usesVod).apply()
    }

    fun getResolvedEndpoint(portalId: String): String? {
        if (portalId.isBlank()) return null
        return prefs.getString("$KEY_RESOLVED_ENDPOINT_PREFIX$portalId", null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    fun setResolvedEndpoint(portalId: String, endpoint: String) {
        if (portalId.isBlank()) return
        val clean = endpoint.trim()
        val key = "$KEY_RESOLVED_ENDPOINT_PREFIX$portalId"
        val editor = prefs.edit()
        if (clean.isEmpty()) editor.remove(key) else editor.putString(key, clean)
        editor.apply()
    }

    fun getActiveProfileId(): Long =
        prefs.getLong(KEY_ACTIVE_PROFILE_ID, 1L).coerceAtLeast(1L)

    fun setActiveProfileId(profileId: Long) {
        prefs.edit().putLong(KEY_ACTIVE_PROFILE_ID, profileId.coerceAtLeast(1L)).apply()
    }

    fun getLastSyncAt(): Long? {
        val value = prefs.getLong(KEY_LAST_SYNC_AT, -1L)
        return if (value > 0L) value else null
    }

    fun getLastSyncStatus(): String =
        prefs.getString(KEY_LAST_SYNC_STATUS, "idle")?.trim().orEmpty().ifBlank { "idle" }

    fun getLastSyncError(): String? =
        prefs.getString(KEY_LAST_SYNC_ERROR, null)?.takeIf { it.isNotBlank() }

    fun getLastSyncErrorCode(): String? =
        prefs.getString(KEY_LAST_SYNC_ERROR_CODE, null)?.takeIf { it.isNotBlank() }

    fun saveSyncResult(
        timestampSec: Long?,
        status: String,
        error: String?,
        errorCode: String? = null
    ) {
        val editor = prefs.edit()
            .putString(KEY_LAST_SYNC_STATUS, status)
        if (timestampSec != null && timestampSec > 0L) {
            editor.putLong(KEY_LAST_SYNC_AT, timestampSec)
        }
        if (error.isNullOrBlank()) {
            editor.remove(KEY_LAST_SYNC_ERROR)
        } else {
            editor.putString(KEY_LAST_SYNC_ERROR, error)
        }
        if (errorCode.isNullOrBlank()) {
            editor.remove(KEY_LAST_SYNC_ERROR_CODE)
        } else {
            editor.putString(KEY_LAST_SYNC_ERROR_CODE, errorCode)
        }
        editor.apply()
    }

    fun isConfigured(): Boolean = getPortalConfig().isConfigured

    fun setConfigured(configured: Boolean) {
        prefs.edit().putBoolean(KEY_IS_CONFIGURED, configured).apply()
    }

    private fun deriveProfileName(portalUrl: String, fallback: String): String {
        val clean = portalUrl.trim()
        if (clean.isEmpty()) return fallback
        return try {
            val withScheme = if ("://" in clean) clean else "http://$clean"
            URI(withScheme).host?.removePrefix("www.")?.takeIf { it.isNotBlank() } ?: fallback
        } catch (_: Exception) {
            fallback
        }
    }

    private fun getSecretString(key: String, default: String): String {
        val stored = prefs.getString(key, null) ?: return default
        if (stored.isEmpty()) return ""
        if (stored.startsWith(ENC_PREFIX)) {
            return secretCipher.decrypt(stored.removePrefix(ENC_PREFIX)) ?: ""
        }
        // Transparent one-time migration of legacy plaintext value into encrypted storage
        val encrypted = secretCipher.encrypt(stored)
        if (encrypted != null) {
            prefs.edit().putString(key, "$ENC_PREFIX$encrypted").apply()
        }
        return stored
    }

    private fun putSecretToEditor(editor: SharedPreferences.Editor, key: String, plaintext: String) {
        if (plaintext.isEmpty()) {
            editor.putString(key, "")
            return
        }
        val encrypted = secretCipher.encrypt(plaintext)
        if (encrypted != null) {
            editor.putString(key, "$ENC_PREFIX$encrypted")
        } else {
            editor.putString(key, plaintext)
        }
    }

    internal class PrefsSecretCipher(
        private val keyAlias: String = KEYSTORE_ALIAS
    ) {
        @Volatile
        private var keystoreUnavailable: Boolean = false

        fun encrypt(plaintext: String): String? {
            if (keystoreUnavailable) return null
            return try {
                val key = getOrCreateKey() ?: return null
                val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, key)
                val iv = cipher.iv
                val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
                val combined = ByteArray(iv.size + ciphertext.size)
                System.arraycopy(iv, 0, combined, 0, iv.size)
                System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
                combined.toByteString().base64()
            } catch (_: Throwable) {
                keystoreUnavailable = true
                null
            }
        }

        fun decrypt(encoded: String): String? {
            if (keystoreUnavailable) return null
            return try {
                val combined = encoded.decodeBase64()?.toByteArray() ?: return null
                if (combined.size <= GCM_IV_LENGTH_BYTES) return null
                val key = getOrCreateKey() ?: return null
                val iv = combined.copyOfRange(0, GCM_IV_LENGTH_BYTES)
                val ciphertext = combined.copyOfRange(GCM_IV_LENGTH_BYTES, combined.size)
                val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
                String(cipher.doFinal(ciphertext), Charsets.UTF_8)
            } catch (_: Throwable) {
                null
            }
        }

        @Synchronized
        private fun getOrCreateKey(): SecretKey? {
            return try {
                val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
                keyStore.load(null)
                val existing = keyStore.getKey(keyAlias, null) as? SecretKey
                if (existing != null) return existing

                val keyGenerator = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES,
                    ANDROID_KEYSTORE
                )
                val spec = KeyGenParameterSpec.Builder(
                    keyAlias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
                keyGenerator.init(spec)
                keyGenerator.generateKey()
            } catch (_: Throwable) {
                keystoreUnavailable = true
                null
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "stalker_ott_native_prefs"
        private const val DEFAULT_STB_MODEL = "MAG250"
        private const val DEFAULT_PORTAL_PROFILE_ID = "portal_default"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "stalker_ott_prefs_aes_gcm_v1"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val ENC_PREFIX = "enc:v1:"
        private const val GCM_IV_LENGTH_BYTES = 12
        private const val GCM_TAG_BITS = 128
        private const val MAX_RECENT_SEARCHES = 6

        const val MIN_EPG_OFFSET_HOURS = -12
        const val MAX_EPG_OFFSET_HOURS = 12

        private const val KEY_PORTAL_PROFILES_META = "portal_profiles_meta_v1"
        private const val KEY_ACTIVE_PORTAL_PROFILE_ID = "active_portal_profile_id_v1"
        private const val KEY_PORTAL_PROFILE_SECRET_PREFIX = "pprof_"

        private const val KEY_PORTAL_URL = "portal_url"
        private const val KEY_PORTAL_MAC = "portal_mac"
        private const val KEY_PORTAL_SN = "portal_sn"
        private const val KEY_STB_MODEL = "stb_model"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_DEVICE_ID2 = "device_id2"
        private const val KEY_LAST_NAV_DESTINATION = "last_nav_destination_v1"
        private const val KEY_SIGNATURE = "signature"
        private const val KEY_ADULT_PIN = "adult_pin"
        private const val KEY_ADULT_UNLOCKED = "adult_unlocked"
        private const val KEY_EPG_OFFSET_HOURS = "epg_offset_hours"
        private const val KEY_LAST_LIVE_CATEGORY_ID = "last_live_category_id"
        private const val KEY_LAST_LIVE_CATEGORY_PREFIX = "last_live_cat_"
        private const val KEY_LAST_VOD_CATEGORY_PREFIX = "last_vod_cat_"
        private const val KEY_LAST_CH_PREFIX = "last_ch_"
        private const val KEY_PREV_CH_PREFIX = "prev_ch_"
        private const val KEY_RECENT_SEARCHES = "recent_searches_v1"
        private const val KEY_ALL_CHANNELS_SUPPORTED_PREFIX = "portal_cap_all_ch_"
        private const val KEY_SERIES_USES_VOD_PREFIX = "portal_cap_series_vod_"
        private const val KEY_RESOLVED_ENDPOINT_PREFIX = "portal_endpoint_"
        private const val KEY_ACTIVE_PROFILE_ID = "active_profile_id"
        private const val KEY_LAST_SYNC_AT = "last_sync_at"
        private const val KEY_LAST_SYNC_STATUS = "last_sync_status"
        private const val KEY_LAST_SYNC_ERROR = "last_sync_error"
        private const val KEY_LAST_SYNC_ERROR_CODE = "last_sync_error_code"
        private const val KEY_IS_CONFIGURED = "is_configured"
    }
}
