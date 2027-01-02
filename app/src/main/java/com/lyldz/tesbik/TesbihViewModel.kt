package com.lyldz.tesbik

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lyldz.tesbik.audio.TesbihSoundEngine
import com.lyldz.tesbik.data.AcceptedCountUpdate
import com.lyldz.tesbik.data.BeadCut
import com.lyldz.tesbik.data.BeadMaterial
import com.lyldz.tesbik.data.HapticsLevel
import com.lyldz.tesbik.data.SeriesMode
import com.lyldz.tesbik.data.TesbihPreferences
import com.lyldz.tesbik.data.TesbihPresets
import com.lyldz.tesbik.data.TesbihStoredState
import com.lyldz.tesbik.data.TesbihUiState
import com.lyldz.tesbik.data.ZikirItem
import com.lyldz.tesbik.data.isValidCustomSeriesTarget
import com.lyldz.tesbik.data.nextLastNonOffHapticsLevel
import com.lyldz.tesbik.data.planSeriesModeTransition
import com.lyldz.tesbik.data.planZikirSelectionTransition
import com.lyldz.tesbik.data.resolveSeriesModeTarget
import com.lyldz.tesbik.data.resolveStoredSeriesState
import com.lyldz.tesbik.data.resolveStoredZikirs
import com.lyldz.tesbik.data.seriesModeForTarget
import com.lyldz.tesbik.data.toggleHapticsLevel
import com.lyldz.tesbik.domain.LaunchMaterialQueue
import com.lyldz.tesbik.domain.TesbihatPhases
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
import java.security.SecureRandom
import java.time.LocalDate
import java.util.UUID

private sealed interface PersistRequest {
    data class Snapshot(val state: TesbihUiState) : PersistRequest
    data class Count(val update: AcceptedCountUpdate) : PersistRequest
    data class EnsureSeeds(val seeds: Map<BeadMaterial, Long>) : PersistRequest
}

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
            isLoaded = false,
            activeTarget = resolveSeriesModeTarget(
                zikir = TesbihPresets.PRESETS.first(),
                mode = SeriesMode.M99
            )
        )
    )
    val uiState: StateFlow<TesbihUiState> = _uiState.asStateFlow()

    private val _keepScreenOnActive = MutableStateFlow(false)
    val keepScreenOnActive: StateFlow<Boolean> = _keepScreenOnActive.asStateFlow()

    private val _idleExpired = MutableStateFlow(true)
    val idleExpired: StateFlow<Boolean> = _idleExpired.asStateFlow()

    private val persistRequests = Channel<PersistRequest>(Channel.UNLIMITED)
    private val wearSeedRandom = SecureRandom()
    private val pendingLaunchMaterials = LaunchMaterialQueue()
    private var idleJob: Job? = null
    private var lastInteractionAtMs: Long = 0L
    private var currentEpochDay: Long = LocalDate.now().toEpochDay()
    private var isLoaded: Boolean = false

    init {
        viewModelScope.launch(Dispatchers.IO) {
            for (request in persistRequests) {
                if (!isLoaded) continue
                runCatching {
                    when (request) {
                        is PersistRequest.Snapshot ->
                            preferences.save(request.state, request.state.activeTarget)
                        is PersistRequest.Count ->
                            preferences.recordCount(request.update)
                        is PersistRequest.EnsureSeeds ->
                            preferences.ensureSeeds(request.seeds)
                    }
                }
            }
        }
        viewModelScope.launch {
            val stored = runCatching { preferences.load() }.getOrElse { TesbihStoredState() }
            applyStoredState(stored)
        }
    }

    private fun applyStoredState(stored: TesbihStoredState) {
        val today = LocalDate.now().toEpochDay()
        val allZikirs = resolveStoredZikirs(stored)
        val active = allZikirs.firstOrNull { it.id == stored.activeZikirId } ?: allZikirs.first()
        val dailyTotal = if (stored.dailyEpochDay == today) {
            stored.dailyTotal.coerceAtLeast(0)
        } else {
            0
        }
        currentEpochDay = today
        val resolvedSeries = resolveStoredSeriesState(stored, active)

        // Old installs may already have lifetime wear without a stored seed.
        // Generate and persist one once, without touching any other data.
        var wearCounters = stored.wearCounters
        val missingSeeds = HashMap<BeadMaterial, Long>()
        for (material in BeadMaterial.values()) {
            if (wearCounters.lifetimeTotal(material) > 0L && wearCounters.seed(material) == 0L) {
                val seed = newWearSeed()
                missingSeeds[material] = seed
                wearCounters = wearCounters.withMissingSeed(material, seed)
            }
        }
        pendingLaunchMaterials.clear()
        val state = TesbihUiState(
            activeZikir = active,
            zikirs = allZikirs,
            counter = resolvedSeries.counter,
            completedRounds = resolvedSeries.completedRounds,
            dailyTotal = dailyTotal,
            seriesMode = resolvedSeries.seriesMode,
            material = stored.material,
            beadCut = stored.beadCut,
            soundEnabled = stored.soundEnabled,
            hapticsLevel = stored.hapticsLevel,
            lastNonOffHapticsLevel = stored.lastNonOffHapticsLevel,
            leftHandMode = stored.leftHandMode,
            showArabic = stored.showArabic,
            tapToAdvanceEnabled = stored.tapToAdvanceEnabled,
            wearEnabled = stored.wearEnabled,
            wearAlgorithmVersion = stored.wearAlgorithmVersion,
            wearCounters = wearCounters,
            isLoaded = true,
            customSeriesTarget = resolvedSeries.customSeriesTarget,
            activeTarget = resolvedSeries.target,
            volumeKeyAdvanceEnabled = stored.volumeKeyAdvanceEnabled,
            keepScreenOnEnabled = stored.keepScreenOnEnabled,
            oledBlackEnabled = stored.oledBlackEnabled,
            resetProtectionEnabled = stored.resetProtectionEnabled
        )
        _uiState.value = state
        isLoaded = true
        physicsEngine.configure(state.counter, state.completedRounds, resolvedSeries.target)
        if (missingSeeds.isNotEmpty()) {
            persistRequests.trySend(PersistRequest.EnsureSeeds(missingSeeds))
        }
        if (resolvedSeries.repaired) {
            persist()
        }
    }

    private fun persist() {
        if (!isLoaded) return
        ensureCurrentDay()
        persistRequests.trySend(PersistRequest.Snapshot(_uiState.value))
    }

    private fun newWearSeed(): Long {
        var candidate = wearSeedRandom.nextLong()
        while (candidate == 0L) candidate = wearSeedRandom.nextLong()
        return candidate
    }

    /**
     * Captures the active material when a forward bead is launched by a touch,
     * so a theme change while that bead is in flight cannot credit wear to the
     * wrong material.
     */
    fun onBeadLaunched() {
        if (!isLoaded) return
        pendingLaunchMaterials.enqueue(_uiState.value.material)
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
        for (event in events) {
            if (event.kind == PhysicsEventKind.DURAK_LANDED) {
                // The separator landed later than the bead: only a lighter
                // secondary tick/click, never a counter or wear update.
                val current = _uiState.value
                soundEngine.playDurakLanded(
                    impactSpeedNormalized = event.impactSpeedNormalized,
                    soundEnabled = current.soundEnabled,
                    material = current.material
                )
                if (current.hapticsLevel != HapticsLevel.OFF) {
                    hapticsEngine.playDurakLanded(
                        impactSpeedNormalized = event.impactSpeedNormalized,
                        level = current.hapticsLevel
                    )
                }
                continue
            }
            if (event.kind == PhysicsEventKind.SNAPPED_BACK) {
                // A rejected forward imame launch (99/100 mode) must not leave
                // its material tag queued for the next counted bead.
                if (event.isEliminatedForwardLaunch) {
                    pendingLaunchMaterials.discardFirst()
                }
                continue
            }
            if (event.kind != PhysicsEventKind.COUNT_CHANGED) {
                continue
            }
            ensureCurrentDay()
            val delta = event.delta
            val previousCounter = _uiState.value.counter
            // Undo/negative events never pop a forward launch tag.
            val fallbackMaterial = _uiState.value.material
            val materialAtCount = when {
                delta > 0 -> pendingLaunchMaterials.materialForDelta(
                    delta = delta,
                    fallback = fallbackMaterial,
                )
                // A non-counted imame pass (99 mode) still had a forward
                // launch tag queued; consume it so the next real bead does
                // not inherit the wrong material across a theme switch.
                delta == 0 && event.isRoundComplete -> {
                    pendingLaunchMaterials.discardFirst()
                    fallbackMaterial
                }
                else -> fallbackMaterial
            }
            val lifetimeDelta = if (delta > 0) delta else 0
            val generatedSeed = if (
                lifetimeDelta > 0 && _uiState.value.wearCounters.seed(materialAtCount) == 0L
            ) {
                newWearSeed()
            } else {
                0L
            }
            _uiState.update { state ->
                state.copy(
                    counter = event.newCounter.coerceAtLeast(0),
                    completedRounds = event.newCompletedRounds.coerceAtLeast(0),
                    dailyTotal = (state.dailyTotal + delta).coerceAtLeast(0),
                    wearCounters = state.wearCounters.withAcceptedCount(
                        material = materialAtCount,
                        delta = delta,
                        seedCandidate = generatedSeed
                    )
                )
            }

            val current = _uiState.value
            persistRequests.trySend(
                PersistRequest.Count(
                    AcceptedCountUpdate(
                        material = materialAtCount,
                        counter = current.counter,
                        completedRounds = current.completedRounds,
                        dailyTotal = current.dailyTotal,
                        lifetimeDelta = lifetimeDelta,
                        seedCandidate = generatedSeed
                    )
                )
            )
            soundEngine.playCollision(
                material = current.material,
                impactSpeedNormalized = event.impactSpeedNormalized,
                isMilestone = event.isMilestone,
                isRoundComplete = event.isRoundComplete,
                soundEnabled = current.soundEnabled
            )
            if (current.hapticsLevel != HapticsLevel.OFF) {
                val isPhaseTransition = TesbihatPhases.shouldTriggerPhaseTransition(
                    seriesMode = current.seriesMode,
                    kind = event.kind,
                    delta = delta,
                    previousCounter = previousCounter,
                    newCounter = event.newCounter
                )
                if (isPhaseTransition) {
                    // At forward 32->33 / 65->66 the Tesbihat phase transition
                    // replaces the milestone durak haptic instead of stacking
                    // two vibrations on the same event.
                    hapticsEngine.playPhaseTransition(level = current.hapticsLevel)
                } else {
                    hapticsEngine.playBead(
                        impactSpeedNormalized = event.impactSpeedNormalized,
                        isMilestone = event.isMilestone,
                        isRoundComplete = event.isRoundComplete,
                        level = current.hapticsLevel
                    )
                }
            }
        }
    }

    fun onUserInteraction() {
        lastInteractionAtMs = SystemClock.elapsedRealtime()
        if (_idleExpired.value) {
            _idleExpired.value = false
            _keepScreenOnActive.value = true
        }
        idleJob?.cancel()
        idleJob = viewModelScope.launch {
            delay(IDLE_TIMEOUT_MS)
            checkIdleTimeout()
        }
    }

    fun checkIdleTimeout() {
        if (_idleExpired.value) return
        if (lastInteractionAtMs <= 0L) return
        val elapsed = SystemClock.elapsedRealtime() - lastInteractionAtMs
        if (elapsed >= IDLE_TIMEOUT_MS) {
            _idleExpired.value = true
            _keepScreenOnActive.value = false
            idleJob?.cancel()
            idleJob = null
        }
    }

    /**
     * Volume-key advance shares the tap-to-advance and bead-launch path, and
     * refreshes the idle / keep-screen-on interaction window.
     */
    fun onVolumeKeyAdvance() {
        if (!_uiState.value.volumeKeyAdvanceEnabled) return
        onUserInteraction()
        val inFlightBefore = physicsEngine.snapshot.inFlightBeads.size
        physicsEngine.triggerTapAdvance()
        val inFlightAfter = physicsEngine.snapshot.inFlightBeads
        if (inFlightAfter.size > inFlightBefore && inFlightAfter.last().direction > 0) {
            onBeadLaunched()
        }
    }

    fun selectZikir(zikir: ZikirItem) {
        val current = _uiState.value
        val transition = planZikirSelectionTransition(
            currentZikir = current.activeZikir,
            currentMode = current.seriesMode,
            currentTarget = current.activeTarget,
            newZikir = zikir,
            customSeriesTarget = current.customSeriesTarget
        ) ?: return
        _uiState.update { state ->
            state.copy(
                activeZikir = zikir,
                counter = 0,
                completedRounds = 0,
                seriesMode = transition.mode,
                activeTarget = transition.target
            )
        }
        pendingLaunchMaterials.clear()
        physicsEngine.configure(0, 0, transition.target)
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
                    seriesMode = mode,
                    activeTarget = target
                )
            }
            pendingLaunchMaterials.clear()
            physicsEngine.configure(0, 0, target)
        } else {
            _uiState.update { state -> state.copy(zikirs = remaining) }
        }
        persist()
    }

    fun setSeriesMode(mode: SeriesMode) {
        val current = _uiState.value
        val transition = planSeriesModeTransition(
            currentMode = current.seriesMode,
            currentTarget = current.activeTarget,
            activeZikir = current.activeZikir,
            newMode = mode,
            customSeriesTarget = current.customSeriesTarget
        ) ?: return
        _uiState.update { state ->
            state.copy(
                seriesMode = mode,
                activeTarget = transition.target,
                counter = 0,
                completedRounds = 0
            )
        }
        pendingLaunchMaterials.clear()
        physicsEngine.configure(0, 0, transition.target)
        persist()
    }

    fun setCustomSeriesTarget(value: Int) {
        if (!isValidCustomSeriesTarget(value)) return
        val current = _uiState.value
        val transition = planSeriesModeTransition(
            currentMode = current.seriesMode,
            currentTarget = current.activeTarget,
            activeZikir = current.activeZikir,
            newMode = SeriesMode.OZEL,
            customSeriesTarget = value
        )
        if (transition == null) {
            // Same mode and target: keep the round untouched, but make sure a
            // valid stored target is written if it was missing.
            if (current.seriesMode == SeriesMode.OZEL && current.customSeriesTarget != value) {
                _uiState.update { state -> state.copy(customSeriesTarget = value) }
                persist()
            }
            return
        }
        _uiState.update { state ->
            state.copy(
                seriesMode = SeriesMode.OZEL,
                customSeriesTarget = value,
                activeTarget = transition.target,
                counter = 0,
                completedRounds = 0
            )
        }
        pendingLaunchMaterials.clear()
        physicsEngine.configure(0, 0, transition.target)
        persist()
    }

    fun setMaterial(material: BeadMaterial) {
        _uiState.update { state -> state.copy(material = material) }
        persist()
    }

    fun setBeadCut(cut: BeadCut) {
        _uiState.update { state -> state.copy(beadCut = cut) }
        persist()
    }

    fun setWearEnabled(enabled: Boolean) {
        // Only the visual layer is toggled; wearCounters stay untouched.
        _uiState.update { state -> state.copy(wearEnabled = enabled) }
        persist()
    }

    fun toggleSound() {
        _uiState.update { state -> state.copy(soundEnabled = !state.soundEnabled) }
        persist()
    }

    fun setSoundEnabled(enabled: Boolean) {
        _uiState.update { state -> state.copy(soundEnabled = enabled) }
        persist()
    }

    fun setHapticsLevel(level: HapticsLevel) {
        _uiState.update { state ->
            state.copy(
                hapticsLevel = level,
                lastNonOffHapticsLevel = nextLastNonOffHapticsLevel(
                    selected = level,
                    previousLastNonOff = state.lastNonOffHapticsLevel
                )
            )
        }
        if (level == HapticsLevel.OFF) {
            hapticsEngine.cancel()
        }
        persist()
    }

    fun toggleHaptics() {
        val current = _uiState.value
        setHapticsLevel(
            toggleHapticsLevel(
                current = current.hapticsLevel,
                lastNonOff = current.lastNonOffHapticsLevel
            )
        )
    }

    /** Host lifecycle hooks: read ringer mode and bind the ringer receiver. */
    fun onAppForeground() {
        soundEngine.onForeground()
    }

    fun onAppBackground() {
        soundEngine.onBackground()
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

    fun setVolumeKeyAdvanceEnabled(enabled: Boolean) {
        _uiState.update { state -> state.copy(volumeKeyAdvanceEnabled = enabled) }
        persist()
    }

    fun setKeepScreenOnEnabled(enabled: Boolean) {
        _uiState.update { state -> state.copy(keepScreenOnEnabled = enabled) }
        persist()
    }

    fun setOledBlackEnabled(enabled: Boolean) {
        _uiState.update { state -> state.copy(oledBlackEnabled = enabled) }
        persist()
    }

    fun setResetProtectionEnabled(enabled: Boolean) {
        _uiState.update { state -> state.copy(resetProtectionEnabled = enabled) }
        persist()
    }

    fun resetActiveCounter() {
        // Daily total intentionally survives a counter reset.
        // Permanent wear lifetime and seeds are stored separately and survive too.
        _uiState.update { state -> state.copy(counter = 0, completedRounds = 0) }
        pendingLaunchMaterials.clear()
        physicsEngine.setCounter(0, 0)
        persist()
    }

    override fun onCleared() {
        idleJob?.cancel()
        idleJob = null
        persistRequests.close()
        try {
            hapticsEngine.cancel()
        } catch (_: Throwable) {
            // Never fail ViewModel teardown because of haptics shutdown.
        }
        try {
            soundEngine.release()
        } catch (_: Throwable) {
            // Never fail ViewModel teardown because of audio shutdown.
        }
        super.onCleared()
    }

    /**
     * Resolves the physics target for [zikir] under [mode]. Presets map through
     * their [SeriesMode]; custom zikirs can carry any positive target even
     * though the generic series chips only expose 33/99/100/Serbest.
     */
    private fun resolveTarget(zikir: ZikirItem, mode: SeriesMode): Int? {
        return resolveSeriesModeTarget(
            zikir = zikir,
            mode = mode,
            customSeriesTarget = _uiState.value.customSeriesTarget
        )
    }
}
