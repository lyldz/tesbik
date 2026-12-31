package com.lyldz.tesbik.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.lyldz.tesbik.R
import com.lyldz.tesbik.data.BeadMaterial
import java.util.Collections

/**
 * Low-latency sample playback engine backed by [SoundPool].
 *
 * All 40 bead clips (8 per material) and the 3 durak/milestone clips are
 * decoded from `res/raw` at startup. A clip only plays once its SoundPool id
 * has been reported through [SoundPool.OnLoadCompleteListener], so a partially
 * loaded bank never crashes or plays silence. Normal bead hits use priority 1;
 * milestone/round-complete durak hits use priority 2 and a clearer baseline
 * level. Both milestone hits and the independent separator landing
 * ([playDurakLanded]) apply the selected material's pure durak acoustic trim
 * ([DurakAcousticProfiles]) so each tesbih family has its own divider ring.
 * The separator landing reuses the durak clips at a softer level and
 * rate-limits very close triggers so a bead collision and a separator landing
 * never clip or stack two durak clips; it never stops the preceding stream
 * mid-ring.
 * Selection, shuffled no-repeat order, micro pitch and level variation live in
 * [BeadSampleSelector].
 *
 * Silent/vibrate ringer modes suppress new playback and stop active streams.
 * The ringer mode is cached from `AudioManager.ringerMode` on start and on
 * foreground return, and kept current by one lifecycle-bound
 * `RINGER_MODE_CHANGED_ACTION` receiver. The hot playback path only reads the
 * cached mode and the caller's `soundEnabled` flag via [shouldPlaySound]; it
 * never queries AudioManager or requests DND access.
 *
 * Every public entry point is crash-protected: if the device refuses to create
 * a SoundPool (or no Context was supplied) the engine silently becomes a no-op.
 */
class TesbihSoundEngine(context: Context? = null) {

    private val appContext: Context? = context?.applicationContext
    private val audioManager: AudioManager? = try {
        appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    } catch (_: Throwable) {
        null
    }
    private val selector = BeadSampleSelector()
    private val playbackLock = Any()

    @Volatile
    private var released = false

    @Volatile
    private var cachedRingerMode: Int = AudioManager.RINGER_MODE_NORMAL

    @Volatile
    private var ringerReceiverRegistered = false

    private val loadedIds: MutableSet<Int> = Collections.synchronizedSet(HashSet())
    private var activeDurakStreamId: Int = 0
    private var lastDurakStartMs: Long = 0L

    private val ringerModeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (released) return
            if (intent?.action != AudioManager.RINGER_MODE_CHANGED_ACTION) return
            val modeFromIntent = intent.getIntExtra(AudioManager.EXTRA_RINGER_MODE, -1)
            val mode = if (modeFromIntent >= 0) modeFromIntent else readRingerMode()
            updateRingerMode(mode)
        }
    }

    private val soundPool: SoundPool?
    private val materialSampleIds: Map<BeadMaterial, IntArray>
    private val durakSampleIds: IntArray

    init {
        var created: SoundPool? = null
        var materialIds: Map<BeadMaterial, IntArray> = emptyMap()
        var durakIds: IntArray = IntArray(0)
        try {
            val targetContext = appContext
            if (targetContext != null) {
                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val pool = SoundPool.Builder()
                    .setMaxStreams(MAX_STREAMS)
                    .setAudioAttributes(attributes)
                    .build()
                pool.setOnLoadCompleteListener { _, sampleId, status ->
                    if (status == 0) {
                        loadedIds.add(sampleId)
                    }
                }
                created = pool
                materialIds = BeadMaterial.values().associateWith { material ->
                    beadResources(material).map { resId ->
                        pool.load(targetContext, resId, PRIORITY_BEAD)
                    }.toIntArray()
                }
                durakIds = durakResources().map { resId ->
                    pool.load(targetContext, resId, PRIORITY_DURAK)
                }.toIntArray()
            }
        } catch (_: Throwable) {
            // Audio must never crash the app; fall back to a silent no-op.
            try {
                created?.release()
            } catch (_: Throwable) {
                // Ignore.
            }
            created = null
            materialIds = emptyMap()
            durakIds = IntArray(0)
        }
        soundPool = created
        materialSampleIds = materialIds
        durakSampleIds = durakIds
        if (appContext != null) {
            cachedRingerMode = readRingerMode()
        }
    }

    /**
     * Refreshes the cached ringer mode and registers the single ringer-mode
     * receiver. Call from the host lifecycle's foreground start.
     */
    fun onForeground() {
        if (released) return
        refreshRingerMode()
        registerRingerReceiver()
    }

    /** Unregisters the ringer receiver when the host leaves the foreground. */
    fun onBackground() {
        unregisterRingerReceiver()
    }

    /** Reads AudioManager.ringerMode once and updates the cached mode. */
    fun refreshRingerMode() {
        if (released) return
        updateRingerMode(readRingerMode())
    }

    /**
     * Plays one collision. Milestone / round-complete hits play the durak
     * clip (priority 2) instead of a normal bead click.
     */
    fun playCollision(
        material: BeadMaterial,
        impactSpeedNormalized: Float,
        isMilestone: Boolean = false,
        isRoundComplete: Boolean = false,
        soundEnabled: Boolean = true
    ) {
        if (released) return
        val pool = soundPool ?: return
        if (!allowPlayback(soundEnabled)) return
        val impact = if (impactSpeedNormalized.isFinite()) {
            impactSpeedNormalized.coerceIn(0f, 1f)
        } else {
            0.5f
        }
        val isDurak = isMilestone || isRoundComplete
        val sampleIds: IntArray
        val selection: BeadSampleSelector.Selection
        val priority: Int
        if (isDurak) {
            sampleIds = durakSampleIds
            if (sampleIds.isEmpty()) return
            selection = selector.selectDurak(impact, sampleIds.size)
            priority = PRIORITY_DURAK
        } else {
            sampleIds = materialSampleIds[material] ?: return
            if (sampleIds.isEmpty()) return
            selection = selector.selectBead(material, impact, sampleIds.size)
            priority = PRIORITY_BEAD
        }
        // Normal bead trims apply only to the #17 fallback clips; durak hits
        // get the per-material durak trim on top of the shared durak deck.
        // The 43 raw recordings and the selector's +/-2% drift stay untouched.
        val effectiveSelection = if (isDurak) {
            DurakAcousticProfiles.applyToSelection(selection, material)
        } else {
            BeadAcousticProfiles.applyToSelection(selection, material)
        }
        val sampleId = firstLoadedSampleId(sampleIds, effectiveSelection.clipIndex) ?: return
        try {
            synchronized(playbackLock) {
                if (released) return
                if (!shouldPlaySound(soundEnabled, cachedRingerMode)) {
                    if (isSilencingRingerMode(cachedRingerMode)) {
                        stopActiveStreamsLocked(pool)
                    }
                    return
                }
                if (isDurak) {
                    if (activeDurakStreamId != 0) {
                        try {
                            pool.stop(activeDurakStreamId)
                        } catch (_: Throwable) {
                            // Ignore a stale stream id.
                        }
                        activeDurakStreamId = 0
                    }
                }
                val streamId = pool.play(
                    sampleId,
                    effectiveSelection.volume,
                    effectiveSelection.volume,
                    priority,
                    0,
                    effectiveSelection.playbackRate
                )
                if (isDurak && streamId != 0) {
                    activeDurakStreamId = streamId
                    lastDurakStartMs = SystemClock.elapsedRealtime()
                }
            }
        } catch (_: Throwable) {
            // Playback failures (e.g. a race with release()) must never crash.
        }
    }

    /**
     * Plays the softer second tick when the independent durak/separator lands
     * on the lower stack. A very close event (within 70 ms of the previous
     * durak start) is skipped so rapid double triggers stay suppressed, and any
     * preceding durak/bead stream is left to ring out uncut instead of being
     * stopped abruptly.
     */
    fun playDurakLanded(
        impactSpeedNormalized: Float,
        soundEnabled: Boolean = true,
        material: BeadMaterial = BeadMaterial.KEHRIBAR,
    ) {
        if (released) return
        val pool = soundPool ?: return
        if (!allowPlayback(soundEnabled)) return
        val sampleIds = durakSampleIds
        if (sampleIds.isEmpty()) return
        val impact = if (impactSpeedNormalized.isFinite()) {
            impactSpeedNormalized.coerceIn(0f, 1f)
        } else {
            0.5f
        }
        try {
            synchronized(playbackLock) {
                if (released) return
                if (!shouldPlaySound(soundEnabled, cachedRingerMode)) {
                    if (isSilencingRingerMode(cachedRingerMode)) {
                        stopActiveStreamsLocked(pool)
                    }
                    return
                }
                val now = SystemClock.elapsedRealtime()
                if (
                    lastDurakStartMs != 0L &&
                    now - lastDurakStartMs < DURAK_LANDED_MIN_GAP_MS
                ) {
                    return
                }
                val selection = selector.selectDurakLanded(impact, sampleIds.size)
                val effectiveSelection =
                    DurakAcousticProfiles.applyToSelection(selection, material)
                val sampleId = firstLoadedSampleId(sampleIds, effectiveSelection.clipIndex) ?: return
                val streamId = pool.play(
                    sampleId,
                    effectiveSelection.volume,
                    effectiveSelection.volume,
                    PRIORITY_DURAK_LANDED,
                    0,
                    effectiveSelection.playbackRate
                )
                if (streamId != 0) {
                    activeDurakStreamId = streamId
                    lastDurakStartMs = now
                }
            }
        } catch (_: Throwable) {
            // Playback failures (e.g. a race with release()) must never crash.
        }
    }

    /** Stops playback and releases the native SoundPool. Safe to call twice. */
    fun release() {
        unregisterRingerReceiver()
        val pool: SoundPool?
        synchronized(playbackLock) {
            if (released) return
            released = true
            pool = soundPool
            activeDurakStreamId = 0
            lastDurakStartMs = 0L
        }
        try {
            pool?.release()
        } catch (_: Throwable) {
            // Ignore shutdown errors.
        }
        loadedIds.clear()
    }

    private fun readRingerMode(): Int = try {
        audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
    } catch (_: Throwable) {
        AudioManager.RINGER_MODE_NORMAL
    }

    private fun updateRingerMode(mode: Int) {
        val previous = cachedRingerMode
        cachedRingerMode = mode
        if (isSilencingRingerMode(mode) || isSilencingRingerMode(previous)) {
            // Stop active streams whenever the device is (or was) silent or
            // vibrating; entering normal mode never resumes stale streams.
            stopActiveStreams()
        }
    }

    private fun registerRingerReceiver() {
        if (ringerReceiverRegistered) return
        val context = appContext ?: return
        try {
            val filter = IntentFilter(AudioManager.RINGER_MODE_CHANGED_ACTION)
            ContextCompat.registerReceiver(
                context,
                ringerModeReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            ringerReceiverRegistered = true
        } catch (_: Throwable) {
            ringerReceiverRegistered = false
        }
    }

    private fun unregisterRingerReceiver() {
        if (!ringerReceiverRegistered) return
        ringerReceiverRegistered = false
        try {
            appContext?.unregisterReceiver(ringerModeReceiver)
        } catch (_: Throwable) {
            // Already unregistered or context is gone: never crash teardown.
        }
    }

    /**
     * Hot-path gate: only the cached ringer mode and soundEnabled are read.
     * Silent/vibrate modes also stop any currently ringing stream.
     */
    private fun allowPlayback(soundEnabled: Boolean): Boolean {
        val mode = cachedRingerMode
        if (shouldPlaySound(soundEnabled, mode)) return true
        if (isSilencingRingerMode(mode)) stopActiveStreams()
        return false
    }

    private fun stopActiveStreams() {
        if (released) return
        val pool = soundPool ?: return
        try {
            synchronized(playbackLock) {
                if (released) return
                stopActiveStreamsLocked(pool)
            }
        } catch (_: Throwable) {
            // Ignore stop failures.
        }
    }

    private fun stopActiveStreamsLocked(pool: SoundPool) {
        try {
            pool.autoPause()
        } catch (_: Throwable) {
            // Ignore pause failures.
        }
        activeDurakStreamId = 0
        lastDurakStartMs = 0L
    }

    private fun firstLoadedSampleId(sampleIds: IntArray, preferredIndex: Int): Int? {
        val preferred = sampleIds.getOrNull(preferredIndex)
        if (preferred != null && loadedIds.contains(preferred)) return preferred
        for (sampleId in sampleIds) {
            if (loadedIds.contains(sampleId)) return sampleId
        }
        return null
    }

    private fun beadResources(material: BeadMaterial): IntArray =
        when (BeadSoundCatalog.familyFor(material)) {
        BeadSoundFamily.KEHRIBAR -> intArrayOf(
            R.raw.bead_kehribar_0, R.raw.bead_kehribar_1,
            R.raw.bead_kehribar_2, R.raw.bead_kehribar_3,
            R.raw.bead_kehribar_4, R.raw.bead_kehribar_5,
            R.raw.bead_kehribar_6, R.raw.bead_kehribar_7
        )
        BeadSoundFamily.INCI -> intArrayOf(
            R.raw.bead_inci_0, R.raw.bead_inci_1,
            R.raw.bead_inci_2, R.raw.bead_inci_3,
            R.raw.bead_inci_4, R.raw.bead_inci_5,
            R.raw.bead_inci_6, R.raw.bead_inci_7
        )
        BeadSoundFamily.OLTU -> intArrayOf(
            R.raw.bead_oltu_0, R.raw.bead_oltu_1,
            R.raw.bead_oltu_2, R.raw.bead_oltu_3,
            R.raw.bead_oltu_4, R.raw.bead_oltu_5,
            R.raw.bead_oltu_6, R.raw.bead_oltu_7
        )
        BeadSoundFamily.KUKA -> intArrayOf(
            R.raw.bead_kuka_0, R.raw.bead_kuka_1,
            R.raw.bead_kuka_2, R.raw.bead_kuka_3,
            R.raw.bead_kuka_4, R.raw.bead_kuka_5,
            R.raw.bead_kuka_6, R.raw.bead_kuka_7
        )
        BeadSoundFamily.YESIM -> intArrayOf(
            R.raw.bead_yesim_0, R.raw.bead_yesim_1,
            R.raw.bead_yesim_2, R.raw.bead_yesim_3,
            R.raw.bead_yesim_4, R.raw.bead_yesim_5,
            R.raw.bead_yesim_6, R.raw.bead_yesim_7
        )
    }

    private fun durakResources(): IntArray = intArrayOf(
        R.raw.durak_hit_0,
        R.raw.durak_hit_1,
        R.raw.durak_hit_2
    )

    internal companion object {
        const val MAX_STREAMS = 4
        const val PRIORITY_BEAD = 1
        const val PRIORITY_DURAK = 2
        const val PRIORITY_DURAK_LANDED = 1
        const val DURAK_LANDED_MIN_GAP_MS = 70L
    }
}

/**
 * Pure playback gate. New sounds are allowed only when the user enabled sound
 * and the ringer is not silent or vibrate-only. Unknown ringer values do not
 * block audio, matching the previous always-play behavior on non-standard ROMs.
 */
fun shouldPlaySound(soundEnabled: Boolean, ringerMode: Int): Boolean =
    soundEnabled &&
        ringerMode != AudioManager.RINGER_MODE_SILENT &&
        ringerMode != AudioManager.RINGER_MODE_VIBRATE

/** True when the ringer mode must cut off new and currently ringing audio. */
fun isSilencingRingerMode(ringerMode: Int): Boolean =
    ringerMode == AudioManager.RINGER_MODE_SILENT ||
        ringerMode == AudioManager.RINGER_MODE_VIBRATE
