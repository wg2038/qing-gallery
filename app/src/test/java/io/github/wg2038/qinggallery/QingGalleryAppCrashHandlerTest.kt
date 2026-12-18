package io.github.wg2038.qinggallery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QingGalleryAppCrashHandlerTest {

    @Test
    fun `formatCrashReportSafe degrades to minimal summary when trace formatting throws OOM`() {
        val rootCause = OutOfMemoryError("Java heap space")

        val report = formatCrashReportSafe(
            threadName = "main",
            throwable = rootCause,
            traceFormatter = { throw OutOfMemoryError("Secondary OOM during printStackTrace") },
        )

        assertEquals("OutOfMemoryError: Java heap space", report)
    }

    @Test
    fun `formatCrashReportSafe includes header and trace on normal throwable`() {
        val err = IllegalStateException("broken state")

        val report = formatCrashReportSafe(
            threadName = "worker-1",
            throwable = err,
            traceFormatter = { "java.lang.IllegalStateException: broken state" },
        )

        assertTrue(report.contains("Qing Gallery Crash Report"))
        assertTrue(report.contains("Thread: worker-1"))
        assertTrue(report.contains("java.lang.IllegalStateException: broken state"))
    }

    @Test
    fun `safeCrashSummary handles null message`() {
        val err = RuntimeException()
        assertEquals("RuntimeException: Unexpected error", safeCrashSummary(err))
    }
}
