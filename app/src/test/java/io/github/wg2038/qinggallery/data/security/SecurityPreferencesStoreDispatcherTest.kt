package io.github.wg2038.qinggallery.data.security

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.domain.model.PinVerificationResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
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
}
