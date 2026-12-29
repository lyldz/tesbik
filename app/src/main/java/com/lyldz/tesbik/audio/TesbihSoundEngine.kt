package com.lyldz.tesbik.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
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
 * level. The independent separator landing ([playDurakLanded]) reuses the
 * durak clips at a softer level and stops/skips any overlapping durak stream
 * so a bead collision and a separator landing never stack two durak clips.
 * Selection, shuffled no-repeat order, micro pitch and level variation live in
 * [BeadSampleSelector].
 *
 * Every public entry point is crash-protected: if the device refuses to create
 * a SoundPool (or no Context was supplied) the engine silently becomes a no-op.
 */
class TesbihSoundEngine(context: Context? = null) {

    private val appContext: Context? = context?.applicationContext
    private val selector = BeadSampleSelector()
    private val playbackLock = Any()

    @Volatile
    private var released = false

    private val loadedIds: MutableSet<Int> = Collections.synchronizedSet(HashSet())
    private var activeDurakStreamId: Int = 0
    private var lastDurakStartMs: Long = 0L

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
    }

    /**
     * Plays one collision. Milestone / round-complete hits play the durak
     * clip (priority 2) instead of a normal bead click.
     */
    fun playCollision(
        material: BeadMaterial,
        impactSpeedNormalized: Float,
        isMilestone: Boolean = false,
        isRoundComplete: Boolean = false
    ) {
        if (released) return
        val pool = soundPool ?: return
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
        val sampleId = firstLoadedSampleId(sampleIds, selection.clipIndex) ?: return
        try {
            synchronized(playbackLock) {
                if (released) return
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
                    selection.volume,
                    selection.volume,
                    priority,
                    0,
                    selection.playbackRate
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
     * on the lower stack. Never stacks on top of a just-played milestone durak:
     * any active durak stream is stopped and a very close event is skipped.
     */
    fun playDurakLanded(impactSpeedNormalized: Float) {
        if (released) return
        val pool = soundPool ?: return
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
                val now = SystemClock.elapsedRealtime()
                if (
                    lastDurakStartMs != 0L &&
                    now - lastDurakStartMs < DURAK_LANDED_MIN_GAP_MS
                ) {
                    return
                }
                val selection = selector.selectDurakLanded(impact, sampleIds.size)
                val sampleId = firstLoadedSampleId(sampleIds, selection.clipIndex) ?: return
                if (activeDurakStreamId != 0) {
                    try {
                        pool.stop(activeDurakStreamId)
                    } catch (_: Throwable) {
                        // Ignore a stale stream id.
                    }
                    activeDurakStreamId = 0
                }
                val streamId = pool.play(
                    sampleId,
                    selection.volume,
                    selection.volume,
                    PRIORITY_DURAK_LANDED,
                    0,
                    selection.playbackRate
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

    private fun firstLoadedSampleId(sampleIds: IntArray, preferredIndex: Int): Int? {
        val preferred = sampleIds.getOrNull(preferredIndex)
        if (preferred != null && loadedIds.contains(preferred)) return preferred
        for (sampleId in sampleIds) {
            if (loadedIds.contains(sampleId)) return sampleId
        }
        return null
    }

    private fun beadResources(material: BeadMaterial): IntArray = when (material) {
        BeadMaterial.KEHRIBAR -> intArrayOf(
            R.raw.bead_kehribar_0, R.raw.bead_kehribar_1,
            R.raw.bead_kehribar_2, R.raw.bead_kehribar_3,
            R.raw.bead_kehribar_4, R.raw.bead_kehribar_5,
            R.raw.bead_kehribar_6, R.raw.bead_kehribar_7
        )
        BeadMaterial.INCI -> intArrayOf(
            R.raw.bead_inci_0, R.raw.bead_inci_1,
            R.raw.bead_inci_2, R.raw.bead_inci_3,
            R.raw.bead_inci_4, R.raw.bead_inci_5,
            R.raw.bead_inci_6, R.raw.bead_inci_7
        )
        BeadMaterial.OLTU -> intArrayOf(
            R.raw.bead_oltu_0, R.raw.bead_oltu_1,
            R.raw.bead_oltu_2, R.raw.bead_oltu_3,
            R.raw.bead_oltu_4, R.raw.bead_oltu_5,
            R.raw.bead_oltu_6, R.raw.bead_oltu_7
        )
        BeadMaterial.KUKA -> intArrayOf(
            R.raw.bead_kuka_0, R.raw.bead_kuka_1,
            R.raw.bead_kuka_2, R.raw.bead_kuka_3,
            R.raw.bead_kuka_4, R.raw.bead_kuka_5,
            R.raw.bead_kuka_6, R.raw.bead_kuka_7
        )
        BeadMaterial.YESIM -> intArrayOf(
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
