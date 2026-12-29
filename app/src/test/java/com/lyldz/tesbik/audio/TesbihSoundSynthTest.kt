package com.lyldz.tesbik.audio

import com.lyldz.tesbik.data.BeadMaterial
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-JVM acoustic regression tests for the v0.2.1 bead sound synthesis.
 *
 * The thresholds encode the design targets: phone-speaker-friendly 220-550 Hz
 * body, balanced crest factor, full RMS, no clipping/DC/pop, five distinct
 * micro-variants per material and a clearly fuller double-contact durak.
 */
class TesbihSoundSynthTest {

    private val bank get() = BANK

    @Test
    fun bankCoversEveryMaterialWithFiveDistinctVariants() {
        val materials = BeadMaterial.values().toSet()
        assertEquals(materials, bank.normal.keys)
        assertEquals(materials, bank.milestone.keys)
        for (material in BeadMaterial.values()) {
            val variants = bank.normal.getValue(material)
            assertEquals(TesbihSoundSynth.VARIANT_COUNT, variants.size)
            assertEquals(5, variants.size)
            variants.forEach { pcm ->
                assertTrue("Empty variant for $material", pcm.size > SR / 20)
                assertTrue("Variant is not 16-bit PCM", pcm.size < SR)
            }
            for (i in variants.indices) {
                for (j in i + 1 until variants.size) {
                    assertFalse(
                        "Variants $i and $j of $material must not be identical",
                        variants[i].contentEquals(variants[j])
                    )
                }
            }
            val milestone = bank.milestone.getValue(material)
            assertTrue("Empty milestone for $material", milestone.size > SR / 10)
        }
        assertFalse(
            "Different materials must not share the same waveform",
            bank.normal.getValue(BeadMaterial.KUKA)[0].contentEquals(bank.normal.getValue(BeadMaterial.INCI)[0])
        )
    }

    @Test
    fun normalWaveformsAreBoundedUnclippedAndFadeCleanly() {
        for (material in BeadMaterial.values()) {
            val variants = bank.normal.getValue(material)
            var rmsSum = 0.0
            var crestSum = 0.0
            for ((index, pcm) in variants.withIndex()) {
                val m = metrics(pcm)
                val label = "$material v$index"
                assertTrue("$label duration ${m.durationMs} ms out of range", m.durationMs in 105.0..135.0)
                assertEquals("$label starts with a pop", 0, pcm.first().toInt())
                assertEquals("$label ends with a click", 0, pcm.last().toInt())
                assertTrue("$label peak ${m.peak} too high", m.peak <= 0.90)
                assertTrue("$label peak ${m.peak} too low", m.peak >= 0.84)
                assertTrue("$label clips ${m.clipCount} samples", m.clipCount == 0)
                assertTrue("$label DC offset ${m.dc}", abs(m.dc) <= 0.001)
                assertTrue("$label RMS ${m.rms} too thin", m.rms in 0.13..0.24)
                assertTrue("$label crest ${m.crest} unbalanced", m.crest in 3.5..6.2)
                rmsSum += m.rms
                crestSum += m.crest
            }
            val avgRms = rmsSum / variants.size
            val avgCrest = crestSum / variants.size
            assertTrue("$material average RMS $avgRms not full enough", avgRms >= 0.16)
            assertTrue("$material average crest $avgCrest not balanced", avgCrest in 4.5..5.6)
        }
    }

    @Test
    fun everyMaterialHasPhoneSpeakerBodyAndBalancedSpectrum() {
        val requiredBands = listOf("<200", "200-600", "600-1500", "1500-4000", ">4000")
        for (material in BeadMaterial.values()) {
            val average = averageBandRatios(bank.normal.getValue(material))
            requiredBands.forEach { band ->
                assertTrue("Missing band $band for $material", average.containsKey(band))
            }
            // 220-550 Hz body illusion that survives small phone speakers.
            val body220to550 = averageBandPercentage(bank.normal.getValue(material), 220.0, 550.0)
            assertTrue("$material 220-550 Hz body $body220to550% too weak", body220to550 >= 25.0)
            val body = average.getValue("200-600")
            val mid = average.getValue("600-1500")
            val highMid = average.getValue("1500-4000")
            val air = average.getValue(">4000")
            val sub = average.getValue("<200")
            assertTrue("$material 200-600 Hz $body% out of range", body in 32.0..52.0)
            assertTrue("$material 600-1500 Hz $mid% out of range", mid in 20.0..35.0)
            assertTrue("$material 1500-4000 Hz $highMid% out of range", highMid in 18.0..35.0)
            assertTrue("$material >4000 Hz $air% out of range", air in 2.0..12.0)
            assertTrue("$material <200 Hz $sub% too sub-heavy", sub <= 6.0)
            assertTrue(
                "$material energy ratios should sum to ~100%",
                abs(body + mid + highMid + air + sub - 100.0) < 0.5
            )
        }
    }

    @Test
    fun materialProfilesAreDistinctAndTargeted() {
        val bodyFreqs = HashSet<Float>()
        val profileFingerprints = HashSet<String>()
        for (material in BeadMaterial.values()) {
            val profile = TesbihSoundSynth.profileFor(material)
            assertTrue("$material body ${profile.bodyHz} Hz outside 220-550", profile.bodyHz in 220f..550f)
            assertTrue("$material body decay too short", profile.bodyDecaySec >= 0.024f)
            assertTrue("$material needs multiple modal partials", profile.upperModes.size in 6..9)
            assertTrue("$material modal decays too short", profile.upperModes.all { it.decaySec >= 0.006f })
            assertTrue("$material has no low-mid thump", profile.thumpAmp > 0f && profile.thumpHz in 250f..550f)
            assertTrue("$material has no contact crack", profile.crackAmp > 0f && profile.crackCenterHz >= 1200f)
            assertTrue("$material drive not gentle saturation", profile.drive in 1.0f..1.7f)
            assertTrue("$material variants too few/too many", profile.durationSec in 0.10f..0.14f)
            assertTrue("$material needs secondary contact", profile.secondaryGain in 0.15f..0.30f)
            bodyFreqs += profile.bodyHz
            profileFingerprints += buildString {
                append(profile.bodyHz.toInt()).append(':')
                append(profile.bodyDecaySec).append(':')
                append(profile.thumpHz.toInt()).append(':')
                append(profile.crackCenterHz.toInt()).append(':')
                profile.upperModes.forEach { mode ->
                    append(mode.freqHz.toInt()).append('/')
                    append((mode.amplitude * 100).roundToInt()).append('/')
                    append((mode.decaySec * 10_000).roundToInt()).append(',')
                }
            }
        }
        assertEquals("Each material must own a distinct body fundamental", 5, bodyFreqs.size)
        assertEquals("Each material must own a distinct modal/profile fingerprint", 5, profileFingerprints.size)
    }

    @Test
    fun milestoneIsFullerLongerAndDoubleContactThanNormal() {
        for (material in BeadMaterial.values()) {
            val normalMetrics = bank.normal.getValue(material).map { metrics(it) }
            val avgNormalRms = normalMetrics.map { it.rms }.average()
            val avgNormalCrest = normalMetrics.map { it.crest }.average()
            val avgNormalDuration = normalMetrics.map { it.durationMs }.average()
            val avgNormalBody = averageBandRatios(bank.normal.getValue(material)).getValue("200-600")

            val pcm = bank.milestone.getValue(material)
            val m = metrics(pcm)
            val label = "$material milestone"
            assertTrue("$label duration ${m.durationMs} ms", m.durationMs in 175.0..195.0)
            assertTrue("$label must be longer than a normal hit", m.durationMs >= avgNormalDuration + 40.0)
            assertTrue("$label peak ${m.peak} too high", m.peak <= 0.92)
            assertTrue("$label peak ${m.peak} too low", m.peak >= 0.86)
            assertTrue("$label clips ${m.clipCount} samples", m.clipCount == 0)
            assertTrue("$label DC offset ${m.dc}", abs(m.dc) <= 0.001)
            assertEquals("$label starts with a pop", 0, pcm.first().toInt())
            assertEquals("$label ends with a click", 0, pcm.last().toInt())
            assertTrue("$label crest ${m.crest} not full enough", m.crest <= avgNormalCrest - 0.4)
            assertTrue("$label crest ${m.crest} over-compressed", m.crest in 3.5..4.9)
            val normalDb = 20.0 * log10(avgNormalRms)
            val milestoneDb = 20.0 * log10(m.rms)
            assertTrue(
                "$label must be clearly fuller than normal (${milestoneDb - normalDb} dB)",
                milestoneDb >= normalDb + 1.0
            )
            assertTrue("$label RMS ${m.rms} too low", m.rms >= avgNormalRms + 0.02)

            val bands = m.bands
            val body = bands.getValue("200-600")
            val air = bands.getValue(">4000")
            assertTrue("$label body $body% should be fuller than normal $avgNormalBody%", body >= avgNormalBody + 1.0)
            assertTrue("$label body $body% out of range", body in 36.0..52.0)
            assertTrue("$label >4000 Hz $air% out of range", air in 2.0..10.0)

            // Second contact ~44 ms later must be clearly audible above the
            // decaying first hit (not an echo, but a distinct second "tok").
            val preSecond = windowRms(pcm, 30.0, 43.0)
            val second = windowRms(pcm, 44.0, 58.0)
            val ratio = second / preSecond
            assertTrue("$label second-contact energy ratio $ratio too weak", ratio >= 1.35)
        }
    }

    @Test
    fun finishWaveSoftSaturationIsBoundedDcFreeAndPopFree() {
        val buffer = FloatArray(8_192) { i ->
            val t = i / SR.toDouble()
            val value = 1.4 * kotlin.math.exp(-t / 0.02) * sin(2.0 * PI * 320.0 * t + 0.2) +
                0.25 * sin(2.0 * PI * 1_700.0 * t) + 0.08
            value.toFloat()
        }
        val finished = TesbihSoundSynth.finishWave(
            buffer = buffer.copyOf(),
            drive = 1.5f,
            peakTarget = 0.90f,
            attackSec = 0.0012f,
            fadeSec = 0.012f
        )
        assertEquals(buffer.size, finished.size)
        val m = metrics(finished)
        assertEquals(0, finished.first().toInt())
        assertEquals(0, finished.last().toInt())
        assertTrue("finished peak ${m.peak}", m.peak in 0.84..0.90)
        assertTrue("finished DC ${m.dc}", abs(m.dc) <= 0.001)
        assertEquals(0, m.clipCount)

        // Even at the harshest allowed settings, no sample may hit full scale.
        val extreme = TesbihSoundSynth.finishWave(
            buffer = buffer.copyOf(),
            drive = 4f,
            peakTarget = 0.98f,
            attackSec = 0.0012f,
            fadeSec = 0.012f
        )
        val extremeMetrics = metrics(extreme)
        assertEquals(0, extremeMetrics.clipCount)
        assertTrue("extreme peak ${extremeMetrics.peak}", extremeMetrics.peak <= 0.9801)
        assertTrue("extreme DC ${extremeMetrics.dc}", abs(extremeMetrics.dc) <= 0.001)

        // Soft saturation lowers crest factor compared with nearly linear drive.
        val linear = TesbihSoundSynth.finishWave(buffer.copyOf(), 0.1f, 0.90f, 0.0012f, 0.012f)
        val driven = TesbihSoundSynth.finishWave(buffer.copyOf(), 2.0f, 0.90f, 0.0012f, 0.012f)
        assertTrue(metrics(driven).crest < metrics(linear).crest)

        // Empty input remains safe.
        assertEquals(0, TesbihSoundSynth.finishWave(FloatArray(0), 1f, 0.9f, 0.0012f, 0.01f).size)
    }

    @Test
    fun engineCutoffAndSoftLimiterStaySafe() {
        assertEquals(TesbihSoundEngine.MIN_BRIGHTNESS_CUTOFF_HZ, TesbihSoundEngine.cutoffForImpact(0f), 0.01f)
        assertEquals(TesbihSoundEngine.MAX_BRIGHTNESS_CUTOFF_HZ, TesbihSoundEngine.cutoffForImpact(1f), 0.01f)
        assertEquals(TesbihSoundEngine.MIN_BRIGHTNESS_CUTOFF_HZ, TesbihSoundEngine.cutoffForImpact(-5f), 0.01f)
        assertEquals(TesbihSoundEngine.MAX_BRIGHTNESS_CUTOFF_HZ, TesbihSoundEngine.cutoffForImpact(5f), 0.01f)
        var previous = 0f
        for (i in 0..20) {
            val cutoff = TesbihSoundEngine.cutoffForImpact(i / 20f)
            assertTrue("cutoff not monotonic at $i", cutoff >= previous)
            assertTrue(cutoff in TesbihSoundEngine.MIN_BRIGHTNESS_CUTOFF_HZ..TesbihSoundEngine.MAX_BRIGHTNESS_CUTOFF_HZ)
            previous = cutoff
        }
        val nanCutoff = TesbihSoundEngine.cutoffForImpact(Float.NaN)
        assertTrue(nanCutoff.isFinite())
        assertTrue(nanCutoff > TesbihSoundEngine.MIN_BRIGHTNESS_CUTOFF_HZ)

        assertTrue(
            TesbihSoundEngine.LIMITER_THRESHOLD_FRACTION < TesbihSoundEngine.LIMITER_CEILING_FRACTION
        )
        assertTrue(TesbihSoundEngine.LIMITER_CEILING_FRACTION < 1f)

        // Below the threshold the limiter is bit-transparent (single voice).
        val transparentValues = floatArrayOf(0f, 1f, -1f, 1_000f, -1_000f, 0.90f * 32767f, 0.92f * 32767f)
        for (value in transparentValues) {
            assertEquals(value.roundToInt().toShort(), TesbihSoundEngine.softLimitSample(value))
        }

        // Above it, values compress monotonically and never reach full scale.
        val loudValues = floatArrayOf(0.93f, 1f, 1.5f, 3f, 20f, 1_000f).map { it * 32767f }
        var previousLimited = 0
        for (value in loudValues) {
            val limited = TesbihSoundEngine.softLimitSample(value).toInt()
            assertTrue("soft limiter not monotonic at $value", limited >= previousLimited)
            assertTrue("soft limiter hit full scale at $value", limited < Short.MAX_VALUE)
            assertTrue(
                "soft limiter exceeded ceiling at $value",
                limited <= (32767f * TesbihSoundEngine.LIMITER_CEILING_FRACTION).roundToInt() + 1
            )
            assertEquals(-limited.toLong(), TesbihSoundEngine.softLimitSample(-value).toLong())
            previousLimited = limited
        }
        assertEquals(0, TesbihSoundEngine.softLimitSample(Float.NaN).toInt())
    }

    @Test
    fun synthesisIsDeterministic() {
        val a = TesbihSoundSynth.synthesizeHit(BeadMaterial.KUKA, 0)
        val b = TesbihSoundSynth.synthesizeHit(BeadMaterial.KUKA, 0)
        assertTrue(a.contentEquals(b))
        val ma = TesbihSoundSynth.synthesizeMilestone(BeadMaterial.YESIM)
        val mb = TesbihSoundSynth.synthesizeMilestone(BeadMaterial.YESIM)
        assertTrue(ma.contentEquals(mb))
    }

    private companion object {
        const val SR = TesbihSoundSynth.SAMPLE_RATE
        val BANK: TesbihSoundSynth.SoundBank = TesbihSoundSynth.synthesizeBank()

        val BAND_DEFS = listOf(
            Triple("<200", 0.0, 200.0),
            Triple("200-600", 200.0, 600.0),
            Triple("600-1500", 600.0, 1_500.0),
            Triple("1500-4000", 1_500.0, 4_000.0),
            Triple(">4000", 4_000.0, Double.POSITIVE_INFINITY)
        )

        data class Metrics(
            val durationMs: Double,
            val peak: Double,
            val rms: Double,
            val crest: Double,
            val dc: Double,
            val clipCount: Int,
            val bands: Map<String, Double>
        )

        fun metrics(pcm: ShortArray): Metrics {
            val n = pcm.size
            val samples = DoubleArray(n) { pcm[it] / 32768.0 }
            var peak = 0.0
            var energy = 0.0
            var sum = 0.0
            var clipCount = 0
            for (value in samples) {
                val magnitude = abs(value)
                if (magnitude > peak) peak = magnitude
                energy += value * value
                sum += value
                if (magnitude >= 32767.0 / 32768.0) clipCount++
            }
            val rms = sqrt(energy / n)
            val bands = bandRatios(samples)
            return Metrics(
                durationMs = 1000.0 * n / SR,
                peak = peak,
                rms = rms,
                crest = if (rms > 1e-12) peak / rms else Double.POSITIVE_INFINITY,
                dc = sum / n,
                clipCount = clipCount,
                bands = bands
            )
        }

        fun bandRatios(samples: DoubleArray): Map<String, Double> {
            var size = 1
            while (size < samples.size) size = size shl 1
            return bandRatiosFromFft(samples, size)
        }

        fun bandRatiosFromFft(samples: DoubleArray, size: Int): Map<String, Double> {
            val re = DoubleArray(size)
            val im = DoubleArray(size)
            for (i in samples.indices) re[i] = samples[i]
            fft(re, im)
            val half = size / 2
            val step = SR.toDouble() / size
            val total = DoubleArray(half)
            var totalPower = 0.0
            for (i in 1..half) {
                val p = re[i] * re[i] + im[i] * im[i]
                total[i - 1] = p
                totalPower += p
            }
            val sumPower = if (totalPower > 1e-30) totalPower else 1e-30
            val ratios = LinkedHashMap<String, Double>()
            for ((name, lo, hi) in BAND_DEFS) {
                var power = 0.0
                for (i in 1..half) {
                    val freq = i * step
                    if (freq >= lo && freq < hi) power += total[i - 1]
                }
                ratios[name] = 100.0 * power / sumPower
            }
            return ratios
        }

        fun averageBandRatios(waves: List<ShortArray>): Map<String, Double> {
            val all = waves.map { bandRatios(it.map { v -> v / 32768.0 }.toDoubleArray()) }
            return BAND_DEFS.associate { (name, _, _) ->
                name to all.map { it.getValue(name) }.average()
            }
        }

        fun averageBandPercentage(waves: List<ShortArray>, lo: Double, hi: Double): Double {
            val values = waves.map { pcm ->
                val samples = pcm.map { it / 32768.0 }.toDoubleArray()
                var size = 1
                while (size < samples.size) size = size shl 1
                val re = DoubleArray(size)
                val im = DoubleArray(size)
                for (i in samples.indices) re[i] = samples[i]
                fft(re, im)
                val half = size / 2
                val step = SR.toDouble() / size
                var totalPower = 0.0
                var bandPower = 0.0
                for (i in 1..half) {
                    val p = re[i] * re[i] + im[i] * im[i]
                    totalPower += p
                    val freq = i * step
                    if (freq >= lo && freq < hi) bandPower += p
                }
                100.0 * bandPower / (if (totalPower > 1e-30) totalPower else 1e-30)
            }
            return values.average()
        }

        fun windowRms(pcm: ShortArray, fromMs: Double, toMs: Double): Double {
            val from = (fromMs * SR / 1000.0).roundToInt().coerceIn(0, pcm.size)
            val to = (toMs * SR / 1000.0).roundToInt().coerceIn(from, pcm.size)
            if (to <= from) return 0.0
            var energy = 0.0
            for (i in from until to) {
                val v = pcm[i] / 32768.0
                energy += v * v
            }
            return sqrt(energy / (to - from))
        }

        fun fft(re: DoubleArray, im: DoubleArray) {
            val n = re.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while (j and bit != 0) {
                    j = j xor bit
                    bit = bit shr 1
                }
                j = j or bit
                if (i < j) {
                    val tr = re[i]; re[i] = re[j]; re[j] = tr
                    val ti = im[i]; im[i] = im[j]; im[j] = ti
                }
            }
            var length = 2
            while (length <= n) {
                val angle = -2.0 * PI / length
                val wRe = cos(angle)
                val wIm = sin(angle)
                var start = 0
                while (start < n) {
                    var curRe = 1.0
                    var curIm = 0.0
                    val half = length / 2
                    for (k in 0 until half) {
                        val a = start + k
                        val b = a + half
                        val vRe = re[b] * curRe - im[b] * curIm
                        val vIm = re[b] * curIm + im[b] * curRe
                        val uRe = re[a]
                        val uIm = im[a]
                        re[a] = uRe + vRe
                        im[a] = uIm + vIm
                        re[b] = uRe - vRe
                        im[b] = uIm - vIm
                        val nextRe = curRe * wRe - curIm * wIm
                        curIm = curRe * wIm + curIm * wRe
                        curRe = nextRe
                    }
                    start += length
                }
                length = length shl 1
            }
        }
    }
}
