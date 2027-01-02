package com.lyldz.tesbik.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lyldz.tesbik.domain.BeadWearModel
import com.lyldz.tesbik.domain.TesbihRoundModel
import com.lyldz.tesbik.domain.WearCounters
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate
import java.util.Locale

private val Context.tesbihDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "tesbih_preferences",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

/**
 * Snapshot read from (or written to) Jetpack DataStore Preferences.
 * Contains only primitive values and a small JSON payload for custom zikirs.
 */
data class TesbihStoredState(
    val activeZikirId: String? = null,
    val counter: Int = 0,
    val completedRounds: Int = 0,
    val dailyTotal: Int = 0,
    val dailyEpochDay: Long = 0L,
    val seriesMode: SeriesMode = SeriesMode.M99,
    val material: BeadMaterial = BeadMaterial.KEHRIBAR,
    val beadCut: BeadCut = BeadCut.KURE,
    val soundEnabled: Boolean = true,
    val hapticsLevel: HapticsLevel = DEFAULT_HAPTICS_LEVEL,
    val lastNonOffHapticsLevel: HapticsLevel = DEFAULT_HAPTICS_LEVEL,
    val leftHandMode: Boolean = false,
    val showArabic: Boolean = true,
    val tapToAdvanceEnabled: Boolean = true,
    val customZikirs: List<ZikirItem> = emptyList(),
    val activeTarget: Int? = null,
    val hasActiveTarget: Boolean = false,
    val wearEnabled: Boolean = true,
    val wearAlgorithmVersion: Int = BeadWearModel.WEAR_ALGORITHM_VERSION,
    val wearCounters: WearCounters = WearCounters(),
    val customSeriesTarget: Int? = null,
    val volumeKeyAdvanceEnabled: Boolean = true,
    val keepScreenOnEnabled: Boolean = true,
    val oledBlackEnabled: Boolean = false,
    val resetProtectionEnabled: Boolean = true
)

/**
 * Accepted count snapshot written atomically together with the material's
 * permanent wear lifetime and seed.
 */
data class AcceptedCountUpdate(
    val material: BeadMaterial,
    val counter: Int,
    val completedRounds: Int,
    val dailyTotal: Int,
    val lifetimeDelta: Int,
    val seedCandidate: Long = 0L
)

class TesbihPreferences internal constructor(
    private val store: DataStore<Preferences>
) {
    constructor(context: Context) : this(context.applicationContext.tesbihDataStore)

    /** Reactive view of the persisted state, with daily total reset on day change. */
    val state: Flow<TesbihStoredState> = store.data
        .catch { error ->
            if (error is IOException) {
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs -> prefs.toStoredState() }

    suspend fun load(): TesbihStoredState = state.first()

    /** Persists the full user-visible state with the target implied by [uiState]. */
    suspend fun save(uiState: TesbihUiState) {
        save(uiState, resolveActiveTarget(uiState))
    }

    /**
     * Persists the full user-visible state. The surround date is written as
     * today's epoch day so the daily total naturally rolls over on next launch.
     * [activeTarget] carries the resolved physics target (which can differ
     * from the generic [SeriesMode] for custom zikirs with custom targets).
     */
    suspend fun save(uiState: TesbihUiState, activeTarget: Int?) {
        val today = LocalDate.now().toEpochDay()
        val customZikirsJson = encodeCustomZikirs(uiState.zikirs.filter { it.isCustom })
        store.edit { prefs ->
            prefs[Keys.ACTIVE_ZIKIR_ID] = uiState.activeZikir.id
            prefs[Keys.COUNTER] = uiState.counter.coerceAtLeast(0)
            prefs[Keys.COMPLETED_ROUNDS] = uiState.completedRounds.coerceAtLeast(0)
            prefs[Keys.DAILY_TOTAL] = uiState.dailyTotal.coerceAtLeast(0)
            prefs[Keys.DAILY_EPOCH_DAY] = today
            prefs[Keys.SERIES_MODE] = uiState.seriesMode.name
            prefs[Keys.ACTIVE_TARGET] = activeTarget ?: FREE_TARGET_SENTINEL
            prefs[Keys.CUSTOM_SERIES_TARGET] =
                customSeriesTargetPreferenceValue(uiState.customSeriesTarget)
            prefs[Keys.MATERIAL] = uiState.material.name
            prefs[Keys.BEAD_CUT] = beadCutPreferenceName(uiState.beadCut)
            prefs[Keys.SOUND_ENABLED] = uiState.soundEnabled
            prefs[Keys.HAPTICS_LEVEL] = hapticsLevelPreferenceName(uiState.hapticsLevel)
            // Selecting OFF never clears the last non-off level; the sanitizer
            // keeps this key restricted to LIGHT/STRONG.
            prefs[Keys.LAST_NON_OFF_HAPTICS_LEVEL] = hapticsLevelPreferenceName(
                sanitizeLastNonOffHapticsLevel(uiState.lastNonOffHapticsLevel)
            )
            prefs[Keys.LEFT_HAND_MODE] = uiState.leftHandMode
            prefs[Keys.SHOW_ARABIC] = uiState.showArabic
            prefs[Keys.TAP_TO_ADVANCE] = uiState.tapToAdvanceEnabled
            prefs[Keys.CUSTOM_ZIKIRS] = customZikirsJson
            prefs[Keys.WEAR_ENABLED] = uiState.wearEnabled
            prefs[Keys.WEAR_ALGORITHM_VERSION] = uiState.wearAlgorithmVersion
            prefs[Keys.VOLUME_KEY_ADVANCE] = uiState.volumeKeyAdvanceEnabled
            prefs[Keys.KEEP_SCREEN_ON] = uiState.keepScreenOnEnabled
            prefs[Keys.OLED_BLACK] = uiState.oledBlackEnabled
            prefs[Keys.RESET_PROTECTION] = uiState.resetProtectionEnabled
        }
    }

    /**
     * Persists one accepted count atomically: counter, completed rounds, daily
     * total, the captured material's lifetime total and its first seed all go
     * into the same DataStore edit. Permanent wear keys are intentionally not
     * touched by [save], so counter resets can never clear them.
     */
    suspend fun recordCount(update: AcceptedCountUpdate) {
        val today = LocalDate.now().toEpochDay()
        store.edit { prefs ->
            val raw = prefs.asNameMap()
            prefs[Keys.COUNTER] = update.counter.coerceAtLeast(0)
            prefs[Keys.COMPLETED_ROUNDS] = update.completedRounds.coerceAtLeast(0)
            prefs[Keys.DAILY_TOTAL] = update.dailyTotal.coerceAtLeast(0)
            prefs[Keys.DAILY_EPOCH_DAY] = today
            val lifetimeKey = Keys.wearLifetime(update.material)
            if (update.lifetimeDelta > 0) {
                prefs[lifetimeKey] = WearCounters.incrementLifetimeTotal(
                    readLongSafe(raw, lifetimeKey),
                    update.lifetimeDelta
                )
            } else if (update.lifetimeDelta == 0 && raw.hasNonLongValue(lifetimeKey)) {
                prefs[lifetimeKey] = 0L
            }
            val seedKey = Keys.wearSeed(update.material)
            val existingSeed = readLongSafe(raw, seedKey)
            if (existingSeed == 0L) {
                if (update.seedCandidate != 0L) {
                    prefs[seedKey] = update.seedCandidate
                } else if (raw.hasNonLongValue(seedKey)) {
                    prefs[seedKey] = 0L
                }
            }
        }
    }

    /**
     * Backfills missing seeds for installs that already accumulated lifetime
     * wear before seeds were stored. Existing seeds are never overwritten.
     */
    suspend fun ensureSeeds(seeds: Map<BeadMaterial, Long>) {
        if (seeds.isEmpty()) return
        store.edit { prefs ->
            val raw = prefs.asNameMap()
            for ((material, seed) in seeds) {
                if (seed == 0L) continue
                val key = Keys.wearSeed(material)
                if (readLongSafe(raw, key) == 0L) {
                    prefs[key] = seed
                }
            }
        }
    }

    private fun Preferences.toStoredState(): TesbihStoredState {
        val today = LocalDate.now().toEpochDay()
        // Read through the name->value map and check each wire type so a
        // mismatched preference value falls back safely instead of throwing
        // ClassCastException and wiping every setting in the ViewModel.
        val raw = asNameMap()
        fun readString(key: Preferences.Key<String>): String? = raw[key.name] as? String
        fun readInt(key: Preferences.Key<Int>): Int? = raw[key.name] as? Int
        fun readLong(key: Preferences.Key<Long>): Long? = raw[key.name] as? Long
        fun readBoolean(key: Preferences.Key<Boolean>): Boolean? = raw[key.name] as? Boolean

        val storedDay = readLong(Keys.DAILY_EPOCH_DAY) ?: today
        val sameDay = storedDay == today
        val lifetimeTotals = HashMap<BeadMaterial, Long>(BeadMaterial.values().size)
        val seeds = HashMap<BeadMaterial, Long>(BeadMaterial.values().size)
        for (material in BeadMaterial.values()) {
            lifetimeTotals[material] =
                readLongSafe(raw, Keys.wearLifetime(material)).coerceAtLeast(0L)
            seeds[material] = readLongSafe(raw, Keys.wearSeed(material))
        }
        val seriesMode = parseEnum(readString(Keys.SERIES_MODE), SeriesMode.M99)
        val storedActiveTarget = readInt(Keys.ACTIVE_TARGET)
        val hasActiveTarget = storedActiveTarget != null
        val activeTarget = storedActiveTarget?.takeIf { it > 0 }
        val customSeriesTarget =
            parseCustomSeriesTargetPreference(readInt(Keys.CUSTOM_SERIES_TARGET))
        val counterTarget = when {
            seriesMode == SeriesMode.TESBIHAT -> 99
            seriesMode == SeriesMode.OZEL -> customSeriesTarget
            hasActiveTarget -> activeTarget
            raw.containsKey(Keys.SERIES_MODE.name) -> seriesMode.target
            else -> null
        }
        val storedCounter = (readInt(Keys.COUNTER) ?: 0).coerceAtLeast(0)
        val hapticsLevel = resolveStoredHapticsLevel(
            storedLevelName = readString(Keys.HAPTICS_LEVEL),
            legacyHapticsEnabled = readBoolean(Keys.HAPTICS_ENABLED)
        )
        val lastNonOffHapticsLevel = resolveStoredLastNonOffHapticsLevel(
            storedName = readString(Keys.LAST_NON_OFF_HAPTICS_LEVEL),
            currentLevel = hapticsLevel
        )
        return TesbihStoredState(
            activeZikirId = readString(Keys.ACTIVE_ZIKIR_ID),
            counter = TesbihRoundModel.sanitizeCounterForTarget(storedCounter, counterTarget),
            completedRounds = (readInt(Keys.COMPLETED_ROUNDS) ?: 0).coerceAtLeast(0),
            dailyTotal = if (sameDay) (readInt(Keys.DAILY_TOTAL) ?: 0).coerceAtLeast(0) else 0,
            dailyEpochDay = today,
            seriesMode = seriesMode,
            activeTarget = activeTarget,
            hasActiveTarget = hasActiveTarget,
            material = parseEnum(readString(Keys.MATERIAL), BeadMaterial.KEHRIBAR),
            beadCut = parseBeadCutPreference(readString(Keys.BEAD_CUT)),
            soundEnabled = readBoolean(Keys.SOUND_ENABLED) ?: true,
            hapticsLevel = hapticsLevel,
            lastNonOffHapticsLevel = lastNonOffHapticsLevel,
            leftHandMode = readBoolean(Keys.LEFT_HAND_MODE) ?: false,
            showArabic = readBoolean(Keys.SHOW_ARABIC) ?: true,
            tapToAdvanceEnabled = readBoolean(Keys.TAP_TO_ADVANCE) ?: true,
            customZikirs = decodeCustomZikirs(readString(Keys.CUSTOM_ZIKIRS)),
            wearEnabled = readBoolean(Keys.WEAR_ENABLED) ?: true,
            wearAlgorithmVersion = (
                readInt(Keys.WEAR_ALGORITHM_VERSION) ?: BeadWearModel.WEAR_ALGORITHM_VERSION
                )
                .takeIf { it >= 1 } ?: BeadWearModel.WEAR_ALGORITHM_VERSION,
            wearCounters = WearCounters(
                lifetimeTotals = lifetimeTotals,
                seeds = seeds
            ),
            customSeriesTarget = customSeriesTarget,
            volumeKeyAdvanceEnabled = resolveStoredBooleanPreference(
                rawValue = raw[Keys.VOLUME_KEY_ADVANCE.name],
                defaultValue = true
            ),
            keepScreenOnEnabled = resolveStoredBooleanPreference(
                rawValue = raw[Keys.KEEP_SCREEN_ON.name],
                defaultValue = true
            ),
            oledBlackEnabled = resolveStoredBooleanPreference(
                rawValue = raw[Keys.OLED_BLACK.name],
                defaultValue = false
            ),
            resetProtectionEnabled = resolveStoredBooleanPreference(
                rawValue = raw[Keys.RESET_PROTECTION.name],
                defaultValue = true
            )
        )
    }

    private inline fun <reified T : Enum<T>> parseEnum(name: String?, fallback: T): T {
        if (name.isNullOrBlank()) return fallback
        return runCatching { enumValueOf<T>(name) }.getOrDefault(fallback)
    }

    private fun decodeCustomZikirs(raw: String?): List<ZikirItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            val result = ArrayList<ZikirItem>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val rawName = obj.opt("name")
                if (rawName !is String) continue
                val name = rawName.trim()
                if (name.isEmpty()) continue
                val rawId = obj.opt("id") as? String
                val baseId = rawId?.trim()?.takeIf { it.isNotEmpty() }
                    ?: "custom_${name.hashCode()}_$i"
                val arabic = (obj.opt("arabic") as? String) ?: ""
                val target = if (obj.has("defaultTarget") && !obj.isNull("defaultTarget")) {
                    (obj.opt("defaultTarget") as? Int)?.takeIf { it > 0 }
                } else {
                    null
                }
                result.add(
                    ZikirItem(
                        id = baseId,
                        name = name,
                        arabic = arabic,
                        defaultTarget = target,
                        isCustom = true
                    )
                )
            }
            deduplicateCustomZikirs(result)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun encodeCustomZikirs(items: List<ZikirItem>): String {
        val array = JSONArray()
        for (item in items) {
            val obj = JSONObject()
            obj.put("id", item.id)
            obj.put("name", item.name)
            obj.put("arabic", item.arabic)
            obj.put("defaultTarget", item.defaultTarget ?: JSONObject.NULL)
            array.put(obj)
        }
        return array.toString()
    }

    internal object Keys {
        val ACTIVE_ZIKIR_ID = stringPreferencesKey("active_zikir_id")
        val COUNTER = intPreferencesKey("counter")
        val COMPLETED_ROUNDS = intPreferencesKey("completed_rounds")
        val DAILY_TOTAL = intPreferencesKey("daily_total")
        val DAILY_EPOCH_DAY = longPreferencesKey("daily_epoch_day")
        val SERIES_MODE = stringPreferencesKey("series_mode")
        val ACTIVE_TARGET = intPreferencesKey("active_target")
        val CUSTOM_SERIES_TARGET = intPreferencesKey("custom_series_target")
        val MATERIAL = stringPreferencesKey("material")
        val BEAD_CUT = stringPreferencesKey("bead_cut")
        val SOUND_ENABLED = booleanPreferencesKey("sound_enabled")
        // Legacy boolean kept for one-way migration when haptics_level is absent.
        val HAPTICS_ENABLED = booleanPreferencesKey("haptics_enabled")
        val HAPTICS_LEVEL = stringPreferencesKey("haptics_level")
        val LAST_NON_OFF_HAPTICS_LEVEL = stringPreferencesKey("last_non_off_haptics_level")
        val LEFT_HAND_MODE = booleanPreferencesKey("left_hand_mode")
        val SHOW_ARABIC = booleanPreferencesKey("show_arabic")
        val TAP_TO_ADVANCE = booleanPreferencesKey("tap_to_advance")
        val CUSTOM_ZIKIRS = stringPreferencesKey("custom_zikirs_json")
        val WEAR_ENABLED = booleanPreferencesKey("wear_enabled")
        val WEAR_ALGORITHM_VERSION = intPreferencesKey("wear_algorithm_version")
        val VOLUME_KEY_ADVANCE = booleanPreferencesKey("volume_key_advance")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        val OLED_BLACK = booleanPreferencesKey("oled_black")
        val RESET_PROTECTION = booleanPreferencesKey("reset_protection")

        fun wearLifetime(material: BeadMaterial): Preferences.Key<Long> =
            longPreferencesKey("wear_lifetime_${material.name.lowercase(Locale.ROOT)}")

        fun wearSeed(material: BeadMaterial): Preferences.Key<Long> =
            longPreferencesKey("wear_seed_${material.name.lowercase(Locale.ROOT)}")
    }

    companion object {
        private const val FREE_TARGET_SENTINEL = -1

        /**
         * Target implied by a state snapshot when no explicit physics target
         * override is supplied. Delegates to [resolveSeriesModeTarget] so
         * TESBIHAT always resolves to 99 and OZEL uses its validated custom
         * target while the original four modes keep their behavior.
         */
        fun resolveActiveTarget(uiState: TesbihUiState): Int? = resolveSeriesModeTarget(
            zikir = uiState.activeZikir,
            mode = uiState.seriesMode,
            customSeriesTarget = uiState.customSeriesTarget
        )
    }
}

/** 0 means "no custom target" in the persisted int preference. */
internal fun customSeriesTargetPreferenceValue(target: Int?): Int =
    sanitizeCustomSeriesTarget(target) ?: 0

/** Reads the persisted int preference back into a validated target or null. */
internal fun parseCustomSeriesTargetPreference(raw: Int?): Int? =
    sanitizeCustomSeriesTarget(raw)

/**
 * Reserves preset IDs and makes every custom zikir ID unique. Colliding or
 * blank IDs get deterministic `_1`, `_2`, ... suffixes; non-colliding IDs and
 * all other [ZikirItem] fields are preserved unchanged. Only custom entries
 * are kept, so a stale `isCustom = false` record cannot shadow a preset.
 */
internal fun deduplicateCustomZikirs(
    customZikirs: List<ZikirItem>,
    presetIds: Set<String> = TesbihPresets.PRESETS.mapTo(HashSet()) { it.id }
): List<ZikirItem> {
    val usedIds = HashSet<String>(presetIds.size + customZikirs.size)
    usedIds.addAll(presetIds)
    val result = ArrayList<ZikirItem>(customZikirs.size)
    var customIndex = 0
    for (item in customZikirs) {
        if (!item.isCustom) continue
        val index = customIndex++
        val baseId = item.id.trim().takeIf { it.isNotEmpty() }
            ?: "custom_${item.name.hashCode()}_$index"
        var id = baseId
        var suffix = 1
        while (!usedIds.add(id)) {
            id = "${baseId}_$suffix"
            suffix++
        }
        result.add(if (id == item.id) item else item.copy(id = id))
    }
    return result
}

/** Merges presets with deduplicated custom zikirs, keeping preset order/IDs intact. */
internal fun mergeZikirsWithPresets(
    customZikirs: List<ZikirItem>,
    presets: List<ZikirItem> = TesbihPresets.PRESETS
): List<ZikirItem> {
    val reservedPresetIds = presets.mapTo(HashSet()) { it.id }
    return presets + deduplicateCustomZikirs(customZikirs, reservedPresetIds)
}

/** Single source of truth for the UI zikir list rebuilt from stored state. */
internal fun resolveStoredZikirs(
    stored: TesbihStoredState,
    presets: List<ZikirItem> = TesbihPresets.PRESETS
): List<ZikirItem> = mergeZikirsWithPresets(stored.customZikirs, presets)

/**
 * Pure enum wire mapping for the bead cut preference. Kept outside the
 * DataStore class so persistence round-trips and corrupt-value fallbacks can
 * be unit tested without an Android device/DataStore.
 */
internal fun beadCutPreferenceName(cut: BeadCut): String = cut.name

/**
 * Parses the stored bead cut name. Missing, blank, unknown or otherwise
 * corrupt values fall back to [BeadCut.KURE] without requiring migration of
 * older preference files.
 */
internal fun parseBeadCutPreference(rawName: String?): BeadCut {
    if (rawName.isNullOrBlank()) return BeadCut.KURE
    return BeadCut.values().firstOrNull { it.name == rawName } ?: BeadCut.KURE
}

/**
 * Pure enum wire mapping for the graduated haptics level. Kept outside the
 * DataStore class so migration and corrupt-value fallbacks can be unit tested
 * without an Android device/DataStore.
 */
internal fun hapticsLevelPreferenceName(level: HapticsLevel): String = level.name

/**
 * Parses a stored haptics level name. Returns null when missing or invalid so
 * callers can distinguish a legacy install from a corrupt value.
 */
internal fun parseHapticsLevelPreference(rawName: String?): HapticsLevel? {
    if (rawName == null) return null
    return HapticsLevel.values().firstOrNull { it.name == rawName }
}

/**
 * Safe one-read migration for the haptics level:
 * - A valid `haptics_level` string always wins.
 * - A present but corrupt/unknown string falls back to STRONG.
 * - A missing `haptics_level` maps the legacy `haptics_enabled` boolean:
 *   `false` -> OFF, `true`/missing -> STRONG.
 */
internal fun resolveStoredHapticsLevel(
    storedLevelName: String?,
    legacyHapticsEnabled: Boolean?
): HapticsLevel {
    if (storedLevelName == null) {
        return if (legacyHapticsEnabled == false) HapticsLevel.OFF else HapticsLevel.STRONG
    }
    return parseHapticsLevelPreference(storedLevelName) ?: HapticsLevel.STRONG
}

/** Parses the aux key; only LIGHT/STRONG are legal, anything else is null. */
internal fun parseLastNonOffHapticsLevelPreference(rawName: String?): HapticsLevel? =
    parseHapticsLevelPreference(rawName)?.takeIf { it != HapticsLevel.OFF }

/**
 * Resolves the last non-off level, keeping it restricted to LIGHT/STRONG.
 * A missing/corrupt key inherits the current enabled level (or STRONG when the
 * current level is OFF).
 */
internal fun resolveStoredLastNonOffHapticsLevel(
    storedName: String?,
    currentLevel: HapticsLevel
): HapticsLevel =
    parseLastNonOffHapticsLevelPreference(storedName)
        ?: sanitizeLastNonOffHapticsLevel(currentLevel)

/**
 * Pure safe read for the boolean preference keys added with #20. A missing
 * key or a corrupt/wrongly-typed stored value (String, Int, Long, ...) falls
 * back to [defaultValue] instead of crashing or wiping the remaining state.
 */
internal fun resolveStoredBooleanPreference(rawValue: Any?, defaultValue: Boolean): Boolean =
    rawValue as? Boolean ?: defaultValue

/**
 * Flattens preference keys by name so reads match by wire name rather than by
 * a typed [Preferences.Key] instance and can safely reject mismatched types.
 */
internal fun Preferences.asNameMap(): Map<String, Any> =
    asMap().entries.associate { it.key.name to it.value }

/** Reads a [Long] preference by name, returning 0 for missing or corrupt types. */
internal fun readLongSafe(raw: Map<String, Any>, key: Preferences.Key<Long>): Long =
    raw[key.name] as? Long ?: 0L

internal fun Map<String, Any>.hasNonLongValue(key: Preferences.Key<Long>): Boolean =
    containsKey(key.name) && this[key.name] !is Long
