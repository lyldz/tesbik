package com.lyldz.tesbik.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate

class CorruptWearKeyPreferencesTest {

    private enum class CorruptType {
        STRING,
        INT,
        BOOLEAN,
        FLOAT
    }

    private fun MutablePreferences.writeCorrupt(keyName: String, type: CorruptType) {
        when (type) {
            CorruptType.STRING -> this[stringPreferencesKey(keyName)] = "41"
            CorruptType.INT -> this[intPreferencesKey(keyName)] = 41
            CorruptType.BOOLEAN -> this[booleanPreferencesKey(keyName)] = true
            CorruptType.FLOAT -> this[floatPreferencesKey(keyName)] = 41.5f
        }
    }

    private fun withTestStore(
        block: suspend (DataStore<Preferences>, TesbihPreferences) -> Unit
    ) {
        val dir = Files.createTempDirectory("tesbih-prefs-test").toFile()
        val file = File(dir, "preferences.preferences_pb")
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val store = PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { file }
            )
            val preferences = TesbihPreferences(store)
            runBlocking { block(store, preferences) }
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    private fun Preferences.wearValue(keyName: String): Any? =
        asMap().entries.single { it.key.name == keyName }.value

    private fun assertFieldTypes(
        snapshot: Preferences,
        material: BeadMaterial,
        expectedLifetime: Long,
        expectedSeed: Long?
    ) {
        val lifetimeName = com.lyldz.tesbik.data.TesbihPreferences.Keys
            .wearLifetime(material).name
        val lifetime = snapshot.wearValue(lifetimeName)
        assertTrue(
            "lifetime must be stored as Long for $material, was $lifetime (${lifetime?.javaClass})",
            lifetime is Long
        )
        assertEquals(expectedLifetime, lifetime)

        if (expectedSeed != null) {
            val seedName = com.lyldz.tesbik.data.TesbihPreferences.Keys
                .wearSeed(material).name
            val seed = snapshot.wearValue(seedName)
            assertTrue(
                "seed must be stored as Long for $material, was $seed (${seed?.javaClass})",
                seed is Long
            )
            assertEquals(expectedSeed, seed)
        }
    }

    @Test
    fun recordCountRepairsCorruptLifetimeKeyForEveryCorruptType() {
        for (type in CorruptType.values()) {
            withTestStore { store, preferences ->
                val material = BeadMaterial.KEHRIBAR
                val lifetimeName = TesbihPreferences.Keys.wearLifetime(material).name
                store.edit { it.writeCorrupt(lifetimeName, type) }

                preferences.recordCount(
                    AcceptedCountUpdate(
                        material = material,
                        counter = 5,
                        completedRounds = 1,
                        dailyTotal = 5,
                        lifetimeDelta = 3,
                        seedCandidate = 0L
                    )
                )

                val snapshot = store.data.first()
                assertEquals(5, snapshot[TesbihPreferences.Keys.COUNTER])
                assertEquals(1, snapshot[TesbihPreferences.Keys.COMPLETED_ROUNDS])
                assertEquals(5, snapshot[TesbihPreferences.Keys.DAILY_TOTAL])
                assertEquals(
                    LocalDate.now().toEpochDay(),
                    snapshot[TesbihPreferences.Keys.DAILY_EPOCH_DAY]
                )
                assertFieldTypes(snapshot, material, expectedLifetime = 3L, expectedSeed = null)

                val loaded = preferences.load()
                assertEquals(3L, loaded.wearCounters.lifetimeTotals[material])
                assertEquals(5, loaded.counter)
                assertEquals(1, loaded.completedRounds)
                assertEquals(5, loaded.dailyTotal)
            }
        }
    }

    @Test
    fun recordCountRepairsCorruptSeedKeyForEveryCorruptType() {
        for (type in CorruptType.values()) {
            withTestStore { store, preferences ->
                val material = BeadMaterial.INCI
                val seedName = TesbihPreferences.Keys.wearSeed(material).name
                store.edit { it.writeCorrupt(seedName, type) }

                preferences.recordCount(
                    AcceptedCountUpdate(
                        material = material,
                        counter = 2,
                        completedRounds = 0,
                        dailyTotal = 2,
                        lifetimeDelta = 1,
                        seedCandidate = 123456789L
                    )
                )

                val snapshot = store.data.first()
                assertEquals(2, snapshot[TesbihPreferences.Keys.COUNTER])
                assertFieldTypes(
                    snapshot,
                    material,
                    expectedLifetime = 1L,
                    expectedSeed = 123456789L
                )

                val loaded = preferences.load()
                assertEquals(1L, loaded.wearCounters.lifetimeTotals[material])
                assertEquals(123456789L, loaded.wearCounters.seeds[material])
            }
        }
    }

    @Test
    fun recordCountWithZeroDeltaAndZeroSeedRepairsCorruptKeysToZeroLong() {
        for (type in CorruptType.values()) {
            withTestStore { store, preferences ->
                val material = BeadMaterial.OLTU
                val lifetimeName = TesbihPreferences.Keys.wearLifetime(material).name
                val seedName = TesbihPreferences.Keys.wearSeed(material).name
                store.edit {
                    it.writeCorrupt(lifetimeName, type)
                    it.writeCorrupt(seedName, type)
                }

                preferences.recordCount(
                    AcceptedCountUpdate(
                        material = material,
                        counter = 7,
                        completedRounds = 2,
                        dailyTotal = 7,
                        lifetimeDelta = 0,
                        seedCandidate = 0L
                    )
                )

                val snapshot = store.data.first()
                assertEquals(7, snapshot[TesbihPreferences.Keys.COUNTER])
                assertEquals(2, snapshot[TesbihPreferences.Keys.COMPLETED_ROUNDS])
                assertEquals(7, snapshot[TesbihPreferences.Keys.DAILY_TOTAL])
                assertEquals(
                    LocalDate.now().toEpochDay(),
                    snapshot[TesbihPreferences.Keys.DAILY_EPOCH_DAY]
                )
                assertFieldTypes(snapshot, material, expectedLifetime = 0L, expectedSeed = 0L)

                val loaded = preferences.load()
                assertEquals(0L, loaded.wearCounters.lifetimeTotals[material])
                assertEquals(0L, loaded.wearCounters.seeds[material])
            }
        }
    }

    @Test
    fun recordCountPreservesValidLongLifetimeAndNonZeroSeed() {
        withTestStore { store, preferences ->
            val material = BeadMaterial.KUKA
            val lifetimeKey = TesbihPreferences.Keys.wearLifetime(material)
            val seedKey = TesbihPreferences.Keys.wearSeed(material)
            store.edit {
                it[lifetimeKey] = 500L
                it[seedKey] = 999L
            }

            preferences.recordCount(
                AcceptedCountUpdate(
                    material = material,
                    counter = 10,
                    completedRounds = 1,
                    dailyTotal = 10,
                    lifetimeDelta = 2,
                    seedCandidate = 777L
                )
            )

            val snapshot = store.data.first()
            assertFieldTypes(snapshot, material, expectedLifetime = 502L, expectedSeed = 999L)
            val loaded = preferences.load()
            assertEquals(502L, loaded.wearCounters.lifetimeTotals[material])
            assertEquals(999L, loaded.wearCounters.seeds[material])
        }
    }

    @Test
    fun ensureSeedsRepairsCorruptSeedKeysForEveryCorruptTypeAndKeepsValidSeeds() {
        for (type in CorruptType.values()) {
            withTestStore { store, preferences ->
                val corruptMaterial = BeadMaterial.YESIM
                val validMaterial = BeadMaterial.ATES_KEHRIBAR
                val corruptSeedName = TesbihPreferences.Keys.wearSeed(corruptMaterial).name
                val validSeedKey = TesbihPreferences.Keys.wearSeed(validMaterial)
                store.edit {
                    it.writeCorrupt(corruptSeedName, type)
                    it[validSeedKey] = 777L
                }

                preferences.ensureSeeds(
                    mapOf(
                        corruptMaterial to 314159L,
                        validMaterial to 999L
                    )
                )

                val snapshot = store.data.first()
                val repairedSeed = snapshot.wearValue(corruptSeedName)
                assertTrue(
                    "seed must be repaired as Long for $corruptMaterial, was $repairedSeed",
                    repairedSeed is Long
                )
                assertEquals(314159L, repairedSeed)
                val preservedSeed = snapshot.wearValue(validSeedKey.name)
                assertTrue(preservedSeed is Long)
                assertEquals(777L, preservedSeed)

                val loaded = preferences.load()
                assertEquals(314159L, loaded.wearCounters.seeds[corruptMaterial])
                assertEquals(777L, loaded.wearCounters.seeds[validMaterial])
            }
        }
    }

    @Test
    fun ensureSeedsSkipsZeroSeedCandidate() {
        withTestStore { store, preferences ->
            val material = BeadMaterial.FIRUZE
            val seedName = TesbihPreferences.Keys.wearSeed(material).name
            store.edit { it.writeCorrupt(seedName, CorruptType.STRING) }

            preferences.ensureSeeds(mapOf(material to 0L))

            val snapshot = store.data.first()
            assertEquals("41", snapshot[stringPreferencesKey(seedName)])
            assertEquals(0L, preferences.load().wearCounters.seeds[material])
        }
    }
}
