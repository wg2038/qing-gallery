package io.github.wg2038.qinggallery.data.security

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.domain.model.PinVerificationResult
import io.github.wg2038.qinggallery.domain.model.PrivacySettings
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import io.github.wg2038.qinggallery.domain.model.PinAttemptState
import io.github.wg2038.qinggallery.domain.usecase.PinAttemptPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SecurityPreferencesStoreDispatcherTest {

    /**
     * Records every dispatch into the hash executor. If hashing ran inline on
     * the caller instead of switching dispatchers, the count would not move
     * while the caller thread is busy.
     */
    private class CountingDispatcher : CoroutineDispatcher() {
        val dispatchCount = AtomicInteger(0)
        private val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "pin-hash").apply { isDaemon = true }
        }

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            dispatchCount.incrementAndGet()
            executor.execute(block)
        }

        fun shutdown() {
            executor.shutdownNow()
        }
    }

    private fun awaitUntil(timeoutMs: Long = 15_000L, condition: () -> Boolean) {
        val deadlineNanos = System.nanoTime() + timeoutMs * 1_000_000L
        while (System.nanoTime() < deadlineNanos) {
            if (condition()) return
            Thread.sleep(5L)
        }
        fail("Condition not met within ${timeoutMs}ms")
    }

    @Test
    fun `save and verify run PBKDF2 on the hash dispatcher`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val hashDispatcher = CountingDispatcher()
        try {
            val store = SecurityPreferencesStore(context, hashDispatcher)

            val saveOutcome = AtomicReference<Boolean?>()
            val saveThread = Thread {
                runBlocking { saveOutcome.set(store.saveNewPin("1234")) }
            }
            val dispatchesBeforeSave = hashDispatcher.dispatchCount.get()
            saveThread.start()
            awaitUntil { hashDispatcher.dispatchCount.get() > dispatchesBeforeSave }
            saveThread.join(15_000L)
            assertTrue(saveOutcome.get() == true)

            val verifyOutcome = AtomicReference<PinVerificationResult?>()
            val verifyThread = Thread {
                runBlocking { verifyOutcome.set(store.verifyPin("1234")) }
            }
            val dispatchesBeforeVerify = hashDispatcher.dispatchCount.get()
            verifyThread.start()
            awaitUntil { hashDispatcher.dispatchCount.get() > dispatchesBeforeVerify }
            verifyThread.join(15_000L)
            assertTrue(verifyOutcome.get() is PinVerificationResult.Success)

            val wrongOutcome = AtomicReference<PinVerificationResult?>()
            val wrongThread = Thread {
                runBlocking { wrongOutcome.set(store.verifyPin("9999")) }
            }
            val dispatchesBeforeWrong = hashDispatcher.dispatchCount.get()
            wrongThread.start()
            awaitUntil { hashDispatcher.dispatchCount.get() > dispatchesBeforeWrong }
            wrongThread.join(15_000L)
            assertTrue(wrongOutcome.get() is PinVerificationResult.WrongPin)
        } finally {
            hashDispatcher.shutdown()
        }
    }

    @Test
    fun `concurrent wrong pins are serialized into the failure throttle`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val hashDispatcher = CountingDispatcher()
        try {
            val store = SecurityPreferencesStore(context, hashDispatcher)
            runBlocking { assertTrue(store.saveNewPin("1234")) }

            val results = runBlocking {
                coroutineScope {
                    (1..10).map {
                        async(Dispatchers.Default) { store.verifyPin("9999") }
                    }.awaitAll()
                }
            }

            // The mutex serializes the read-modify-write cycle: exactly the five
            // free attempts are counted, after which the lockout rejects the rest
            // without incrementing the failure counter further.
            assertEquals(4, results.count { it is PinVerificationResult.WrongPin })
            assertEquals(6, results.count { it is PinVerificationResult.LockedOut })
            val state = runBlocking { store.pinAttemptState.first() }
            assertEquals(5, state.failedAttempts)
        } finally {
            hashDispatcher.shutdown()
        }
    }

    @Test
    fun `reanchoring after reboot avoids a second full lockout when the cooldown expires`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val hashDispatcher = CountingDispatcher()
        try {
            val store = SecurityPreferencesStore(context, hashDispatcher)
            runBlocking {
                assertTrue(store.saveNewPin("1234"))

                // Exhaust the 5 free attempts at high uptime (10 hours) to start a 10s lockout.
                val preRebootWall = 1_000_000L
                val preRebootElapsed = 36_000_000L
                repeat(4) {
                    val res = store.verifyPin("9999", preRebootWall, preRebootElapsed)
                    assertTrue(res is PinVerificationResult.WrongPin)
                }
                val lockoutResult = store.verifyPin("9999", preRebootWall, preRebootElapsed)
                assertTrue(lockoutResult is PinVerificationResult.LockedOut)

                // Device reboots: elapsedRealtime resets to 5_000L.
                // AppLockManager / AppLockOverlay re-anchors once on startup.
                val postRebootWall = preRebootWall + 60_000L
                val postRebootElapsed = 5_000L
                val reanchored = store.reanchorLockoutIfFromPreviousBoot(
                    nowMillis = postRebootWall,
                    nowElapsedMillis = postRebootElapsed,
                )
                assertEquals(postRebootElapsed, reanchored.lockoutStartedElapsedMillis)
                assertEquals(postRebootElapsed + 10_000L, reanchored.lockoutUntilElapsedMillis)

                // Submitting the correct PIN while still inside the re-anchored 10s window is blocked.
                val stillLocked = store.verifyPin(
                    pin = "1234",
                    nowMillis = postRebootWall + 5_000L,
                    nowElapsedMillis = postRebootElapsed + 5_000L,
                )
                assertTrue(stillLocked is PinVerificationResult.LockedOut)

                // Once the single 10s cooldown finishes, submitting the correct PIN unlocks
                // immediately instead of triggering a second 10s lockout.
                val unlocked = store.verifyPin(
                    pin = "1234",
                    nowMillis = postRebootWall + 10_001L,
                    nowElapsedMillis = postRebootElapsed + 10_001L,
                )
                assertTrue(unlocked is PinVerificationResult.Success)
            }
        } finally {
            hashDispatcher.shutdown()
        }
    }

    @Test
    fun `clearing expired lockout and resetting on biometric unlock prevent reboot resurrection`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val hashDispatcher = CountingDispatcher()
        try {
            val store = SecurityPreferencesStore(context, hashDispatcher)
            runBlocking {
                assertTrue(store.saveNewPin("1234"))

                val wall = 1_000_000L
                val elapsed = 36_000_000L
                repeat(5) {
                    store.verifyPin("9999", wall, elapsed)
                }

                // Cooldown expires within the same boot; clearing expired lockout wipes metadata.
                val cleaned = store.clearExpiredLockout(
                    nowMillis = wall + 15_000L,
                    nowElapsedMillis = elapsed + 15_000L,
                )
                assertFalse(PinAttemptPolicy.hasLockoutMetadata(cleaned))
                assertEquals(5, cleaned.failedAttempts)

                // Subsequent reboot (elapsed resets to 2_000L) must not resurrect the lockout.
                val afterReboot = store.reanchorLockoutIfFromPreviousBoot(
                    nowMillis = wall + 60_000L,
                    nowElapsedMillis = 2_000L,
                )
                assertFalse(PinAttemptPolicy.hasLockoutMetadata(afterReboot))
                assertEquals(
                    0L,
                    PinAttemptPolicy.remainingLockoutMillis(afterReboot, wall + 60_000L, 2_000L),
                )

                // Biometric unlock resets the entire PinAttemptState.
                store.resetPinAttempts()
                assertEquals(PinAttemptState(), store.pinAttemptState.first())
            }
        } finally {
            hashDispatcher.shutdown()
        }
    }

    @Test
    fun `corrupted file and IOException fall back to default security settings and attempt state`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val ioFailingDataStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow { throw IOException("security disk read error") }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                throw IOException("security disk write error")
        }
        val ioStore = SecurityPreferencesStore(ioFailingDataStore)
        runBlocking {
            assertEquals(PrivacySettings(), ioStore.privacySettings.first())
            assertEquals(PinAttemptState(), ioStore.pinAttemptState.first())
            assertEquals(PinAttemptState(), ioStore.reanchorLockoutIfFromPreviousBoot())
        }

        val corruptFile = File(context.cacheDir, "corrupt_security_${System.nanoTime()}.preferences_pb")
        try {
            corruptFile.writeBytes(byteArrayOf(0xFF.toByte(), 0x00, 0x55, 0x66))
            val dataStore = PreferenceDataStoreFactory.create(
                corruptionHandler = securityPreferencesCorruptionHandler(),
                produceFile = { corruptFile },
            )
            val recoveredStore = SecurityPreferencesStore(dataStore)
            runBlocking {
                assertEquals(PrivacySettings(), recoveredStore.privacySettings.first())
                assertEquals(PinAttemptState(), recoveredStore.pinAttemptState.first())
            }
        } finally {
            corruptFile.delete()
        }
    }
}
