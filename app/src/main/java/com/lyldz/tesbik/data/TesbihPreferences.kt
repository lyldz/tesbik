package com.lyldz.tesbik.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate

private val Context.tesbihDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "tesbih_preferences"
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
    val soundEnabled: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val leftHandMode: Boolean = false,
    val showArabic: Boolean = true,
    val tapToAdvanceEnabled: Boolean = true,
    val customZikirs: List<ZikirItem> = emptyList(),
    val activeTarget: Int? = null,
    val hasActiveTarget: Boolean = false
)

class TesbihPreferences(context: Context) {
    private val appContext = context.applicationContext
    private val store: DataStore<Preferences>
        get() = appContext.tesbihDataStore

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
            prefs[Keys.MATERIAL] = uiState.material.name
            prefs[Keys.SOUND_ENABLED] = uiState.soundEnabled
            prefs[Keys.HAPTICS_ENABLED] = uiState.hapticsEnabled
            prefs[Keys.LEFT_HAND_MODE] = uiState.leftHandMode
            prefs[Keys.SHOW_ARABIC] = uiState.showArabic
            prefs[Keys.TAP_TO_ADVANCE] = uiState.tapToAdvanceEnabled
            prefs[Keys.CUSTOM_ZIKIRS] = customZikirsJson
        }
    }

    private fun Preferences.toStoredState(): TesbihStoredState {
        val today = LocalDate.now().toEpochDay()
        val storedDay = this[Keys.DAILY_EPOCH_DAY] ?: today
        val sameDay = storedDay == today
        return TesbihStoredState(
            activeZikirId = this[Keys.ACTIVE_ZIKIR_ID],
            counter = (this[Keys.COUNTER] ?: 0).coerceAtLeast(0),
            completedRounds = (this[Keys.COMPLETED_ROUNDS] ?: 0).coerceAtLeast(0),
            dailyTotal = if (sameDay) (this[Keys.DAILY_TOTAL] ?: 0).coerceAtLeast(0) else 0,
            dailyEpochDay = today,
            seriesMode = parseEnum(this[Keys.SERIES_MODE], SeriesMode.M99),
            activeTarget = this[Keys.ACTIVE_TARGET]?.takeIf { it > 0 },
            hasActiveTarget = this[Keys.ACTIVE_TARGET] != null,
            material = parseEnum(this[Keys.MATERIAL], BeadMaterial.KEHRIBAR),
            soundEnabled = this[Keys.SOUND_ENABLED] ?: true,
            hapticsEnabled = this[Keys.HAPTICS_ENABLED] ?: true,
            leftHandMode = this[Keys.LEFT_HAND_MODE] ?: false,
            showArabic = this[Keys.SHOW_ARABIC] ?: true,
            tapToAdvanceEnabled = this[Keys.TAP_TO_ADVANCE] ?: true,
            customZikirs = decodeCustomZikirs(this[Keys.CUSTOM_ZIKIRS])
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
                val name = obj.optString("name").trim()
                if (name.isEmpty()) continue
                val id = obj.optString("id").trim().ifEmpty { "custom_${name.hashCode()}_$i" }
                val arabic = obj.optString("arabic")
                val target = if (obj.has("defaultTarget") && !obj.isNull("defaultTarget")) {
                    obj.optInt("defaultTarget", 0).takeIf { it > 0 }
                } else {
                    null
                }
                result.add(
                    ZikirItem(
                        id = id,
                        name = name,
                        arabic = arabic,
                        defaultTarget = target,
                        isCustom = true
                    )
                )
            }
            result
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

    private object Keys {
        val ACTIVE_ZIKIR_ID = stringPreferencesKey("active_zikir_id")
        val COUNTER = intPreferencesKey("counter")
        val COMPLETED_ROUNDS = intPreferencesKey("completed_rounds")
        val DAILY_TOTAL = intPreferencesKey("daily_total")
        val DAILY_EPOCH_DAY = longPreferencesKey("daily_epoch_day")
        val SERIES_MODE = stringPreferencesKey("series_mode")
        val ACTIVE_TARGET = intPreferencesKey("active_target")
        val MATERIAL = stringPreferencesKey("material")
        val SOUND_ENABLED = booleanPreferencesKey("sound_enabled")
        val HAPTICS_ENABLED = booleanPreferencesKey("haptics_enabled")
        val LEFT_HAND_MODE = booleanPreferencesKey("left_hand_mode")
        val SHOW_ARABIC = booleanPreferencesKey("show_arabic")
        val TAP_TO_ADVANCE = booleanPreferencesKey("tap_to_advance")
        val CUSTOM_ZIKIRS = stringPreferencesKey("custom_zikirs_json")
    }

    companion object {
        private const val FREE_TARGET_SENTINEL = -1

        /**
         * Target implied by a state snapshot when no explicit physics target
         * override is supplied. Presets map through [SeriesMode]; custom
         * zikirs may carry an arbitrary target in SERBEST mode.
         */
        fun resolveActiveTarget(uiState: TesbihUiState): Int? = when {
            uiState.seriesMode != SeriesMode.SERBEST -> uiState.seriesMode.target
            uiState.activeZikir.isCustom -> uiState.activeZikir.defaultTarget?.takeIf { it > 0 }
            else -> null
        }
    }
}
