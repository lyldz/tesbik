package com.lyldz.tesbik

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lyldz.tesbik.audio.TesbihSoundEngine
import com.lyldz.tesbik.data.BeadMaterial
import com.lyldz.tesbik.data.SeriesMode
import com.lyldz.tesbik.data.TesbihPreferences
import com.lyldz.tesbik.data.TesbihPresets
import com.lyldz.tesbik.data.TesbihStoredState
import com.lyldz.tesbik.data.TesbihUiState
import com.lyldz.tesbik.data.ZikirItem
import com.lyldz.tesbik.haptics.TesbihHapticsEngine
import com.lyldz.tesbik.physics.PhysicsEvent
import com.lyldz.tesbik.physics.PhysicsEventKind
import com.lyldz.tesbik.physics.TesbihPhysicsEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID

class TesbihViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        const val IDLE_TIMEOUT_MS = 120_000L
    }

    private val preferences = TesbihPreferences(application)
    private val soundEngine = TesbihSoundEngine(application)
    private val hapticsEngine = TesbihHapticsEngine(application)

    val physicsEngine: TesbihPhysicsEngine = TesbihPhysicsEngine()

    private val _uiState = MutableStateFlow(
        TesbihUiState(
            activeZikir = TesbihPresets.PRESETS.first(),
            zikirs = TesbihPresets.PRESETS,
            isLoaded = false
        )
    )
    val uiState: StateFlow<TesbihUiState> = _uiState.asStateFlow()

    private val _keepScreenOnActive = MutableStateFlow(false)
    val keepScreenOnActive: StateFlow<Boolean> = _keepScreenOnActive.asStateFlow()

    private val persistRequests = Channel<Unit>(Channel.CONFLATED)
    private var idleJob: Job? = null
    private var lastInteractionAtMs: Long = 0L
    private var currentEpochDay: Long = LocalDate.now().toEpochDay()
    private var isLoaded: Boolean = false
    private var activeTarget: Int? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            for (request in persistRequests) {
                if (!isLoaded) continue
                runCatching { preferences.save(_uiState.value, activeTarget) }
            }
        }
        viewModelScope.launch {
            val stored = runCatching { preferences.load() }.getOrElse { TesbihStoredState() }
            applyStoredState(stored)
        }
    }

    private fun applyStoredState(stored: TesbihStoredState) {
        val today = LocalDate.now().toEpochDay()
        val custom = stored.customZikirs.filter { it.isCustom }
        val allZikirs = TesbihPresets.PRESETS + custom
        val active = allZikirs.firstOrNull { it.id == stored.activeZikirId } ?: allZikirs.first()
        val dailyTotal = if (stored.dailyEpochDay == today) {
            stored.dailyTotal.coerceAtLeast(0)
        } else {
            0
        }
        currentEpochDay = today
        val resolvedTarget = if (stored.hasActiveTarget) {
            stored.activeTarget
        } else {
            resolveTarget(active, stored.seriesMode)
        }
        activeTarget = resolvedTarget
        val state = TesbihUiState(
            activeZikir = active,
            zikirs = allZikirs,
            counter = stored.counter.coerceAtLeast(0),
            completedRounds = stored.completedRounds.coerceAtLeast(0),
            dailyTotal = dailyTotal,
            seriesMode = stored.seriesMode,
            material = stored.material,
            soundEnabled = stored.soundEnabled,
            hapticsEnabled = stored.hapticsEnabled,
            leftHandMode = stored.leftHandMode,
            showArabic = stored.showArabic,
            tapToAdvanceEnabled = stored.tapToAdvanceEnabled,
            isLoaded = true
        )
        _uiState.value = state
        isLoaded = true
        physicsEngine.configure(state.counter, state.completedRounds, resolvedTarget)
    }

    private fun persist() {
        if (!isLoaded) return
        persistRequests.trySend(Unit)
    }

    private fun ensureCurrentDay() {
        val today = LocalDate.now().toEpochDay()
        if (today != currentEpochDay) {
            currentEpochDay = today
            _uiState.update { it.copy(dailyTotal = 0) }
        }
    }

    fun onPhysicsEvents(events: List<PhysicsEvent>) {
        if (events.isEmpty()) return
        var stateChanged = false
        for (event in events) {
            if (event.kind != PhysicsEventKind.COUNT_CHANGED || event.delta == 0) {
                continue
            }
            ensureCurrentDay()
            _uiState.update { state ->
                state.copy(
                    counter = event.newCounter.coerceAtLeast(0),
                    completedRounds = event.newCompletedRounds.coerceAtLeast(0),
                    dailyTotal = (state.dailyTotal + event.delta).coerceAtLeast(0)
                )
            }
            stateChanged = true

            val current = _uiState.value
            if (current.soundEnabled) {
                soundEngine.playCollision(
                    material = current.material,
                    impactSpeedNormalized = event.impactSpeedNormalized,
                    isMilestone = event.isMilestone,
                    isRoundComplete = event.isRoundComplete
                )
            }
            if (current.hapticsEnabled) {
                hapticsEngine.playBead(
                    impactSpeedNormalized = event.impactSpeedNormalized,
                    isMilestone = event.isMilestone,
                    isRoundComplete = event.isRoundComplete
                )
            }
        }
        if (stateChanged) {
            persist()
        }
    }

    fun onUserInteraction() {
        lastInteractionAtMs = SystemClock.elapsedRealtime()
        if (!_keepScreenOnActive.value) {
            _keepScreenOnActive.value = true
        }
        idleJob?.cancel()
        idleJob = viewModelScope.launch {
            delay(IDLE_TIMEOUT_MS)
            checkIdleTimeout()
        }
    }

    fun checkIdleTimeout() {
        if (!_keepScreenOnActive.value) return
        if (lastInteractionAtMs <= 0L) return
        val elapsed = SystemClock.elapsedRealtime() - lastInteractionAtMs
        if (elapsed >= IDLE_TIMEOUT_MS) {
            _keepScreenOnActive.value = false
            idleJob?.cancel()
            idleJob = null
        }
    }

    fun selectZikir(zikir: ZikirItem) {
        val mode = seriesModeForTarget(zikir.defaultTarget)
        val target = resolveTarget(zikir, mode)
        _uiState.update { state ->
            state.copy(
                activeZikir = zikir,
                counter = 0,
                completedRounds = 0,
                seriesMode = mode
            )
        }
        activeTarget = target
        physicsEngine.configure(0, 0, target)
        persist()
    }

    fun addCustomZikir(name: String, arabic: String, target: Int?) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return
        val cleanArabic = arabic.trim()
        val cleanTarget = target?.takeIf { it > 0 }
        val item = ZikirItem(
            id = "custom_${UUID.randomUUID()}",
            name = cleanName,
            arabic = cleanArabic,
            defaultTarget = cleanTarget,
            isCustom = true
        )
        _uiState.update { state -> state.copy(zikirs = state.zikirs + item) }
        persist()
    }

    fun deleteCustomZikir(id: String) {
        val current = _uiState.value
        val target = current.zikirs.firstOrNull { it.id == id } ?: return
        if (!target.isCustom) return
        val remaining = current.zikirs.filterNot { it.id == id }
        if (current.activeZikir.id == id) {
            val fallback = remaining.firstOrNull { !it.isCustom } ?: remaining.first()
            val mode = seriesModeForTarget(fallback.defaultTarget)
            val target = resolveTarget(fallback, mode)
            _uiState.update { state ->
                state.copy(
                    zikirs = remaining,
                    activeZikir = fallback,
                    counter = 0,
                    completedRounds = 0,
                    seriesMode = mode
                )
            }
            activeTarget = target
            physicsEngine.configure(0, 0, target)
        } else {
            _uiState.update { state -> state.copy(zikirs = remaining) }
        }
        persist()
    }

    fun setSeriesMode(mode: SeriesMode) {
        _uiState.update { state -> state.copy(seriesMode = mode) }
        activeTarget = mode.target
        physicsEngine.setTarget(mode.target)
        persist()
    }

    fun setMaterial(material: BeadMaterial) {
        _uiState.update { state -> state.copy(material = material) }
        persist()
    }

    fun toggleSound() {
        _uiState.update { state -> state.copy(soundEnabled = !state.soundEnabled) }
        persist()
    }

    fun toggleHaptics() {
        _uiState.update { state -> state.copy(hapticsEnabled = !state.hapticsEnabled) }
        persist()
    }

    fun setLeftHandMode(enabled: Boolean) {
        _uiState.update { state -> state.copy(leftHandMode = enabled) }
        persist()
    }

    fun setShowArabic(enabled: Boolean) {
        _uiState.update { state -> state.copy(showArabic = enabled) }
        persist()
    }

    fun setTapToAdvanceEnabled(enabled: Boolean) {
        _uiState.update { state -> state.copy(tapToAdvanceEnabled = enabled) }
        persist()
    }

    fun resetActiveCounter() {
        // Daily total intentionally survives a counter reset.
        _uiState.update { state -> state.copy(counter = 0, completedRounds = 0) }
        physicsEngine.setCounter(0, 0)
        persist()
    }

    override fun onCleared() {
        idleJob?.cancel()
        idleJob = null
        persistRequests.close()
        try {
            soundEngine.release()
        } catch (_: Throwable) {
            // Never fail ViewModel teardown because of audio shutdown.
        }
        super.onCleared()
    }

    private fun seriesModeForTarget(target: Int?): SeriesMode = when (target) {
        33 -> SeriesMode.M33
        99 -> SeriesMode.M99
        100 -> SeriesMode.M100
        else -> SeriesMode.SERBEST
    }

    /**
     * Resolves the physics target for [zikir] under [mode]. Presets map through
     * their [SeriesMode]; custom zikirs can carry any positive target even
     * though the generic series chips only expose 33/99/100/Serbest.
     */
    private fun resolveTarget(zikir: ZikirItem, mode: SeriesMode): Int? {
        return when {
            mode != SeriesMode.SERBEST -> mode.target
            zikir.isCustom -> zikir.defaultTarget?.takeIf { it > 0 }
            else -> null
        }
    }
}
