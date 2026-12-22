// SPDX-License-Identifier: MIT
package cy.ionescu.mtr.engine

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.HardwareRenderer
import android.os.Build
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import kotlinx.coroutines.runBlocking
import cy.ionescu.mtr.MainActivity
import cy.ionescu.mtr.domain.IpFamily
import cy.ionescu.mtr.domain.ProbeProtocol
import cy.ionescu.mtr.domain.TraceConfig
import cy.ionescu.mtr.domain.TracePhase
import cy.ionescu.mtr.storage.ReportHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A real rendered activity, visible session and local report round-trip. */
@RunWith(AndroidJUnit4::class)
class UiFlowTest {
    @Test fun renderedActivityShowsCompletedTraceAndSavedReportRoundTrips() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        // ATD images deliberately disable drawing. This public API enables it only in
        // the instrumented test process; the production app has no renderer override.
        val wasDrawing = if (Build.VERSION.SDK_INT >= 33) HardwareRenderer.isDrawingEnabled() else true
        if (Build.VERSION.SDK_INT >= 33) HardwareRenderer.setDrawingEnabled(true)
        var activity: MainActivity? = null
        try {
            activity = instrumentation.startActivitySync(
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as MainActivity
            instrumentation.waitForIdleSync()
            SystemClock.sleep(1500)
            capture("home.png")

            ServerSocket(0, 128, InetAddress.getByName("127.0.0.1")).use { server ->
                val config = TraceConfig(host = "127.0.0.1", family = IpFamily.IPV4,
                    protocol = ProbeProtocol.TCP, port = server.localPort, rounds = 30,
                    maxHops = 4, intervalMs = 300, timeoutMs = 1000)
                instrumentation.runOnMainSync { TraceController.start(context, config) }
                val deadline = SystemClock.elapsedRealtime() + 45_000
                while (SystemClock.elapsedRealtime() < deadline) {
                    val current = TraceStore.snapshot.value
                    if (current.phase in setOf(TracePhase.COMPLETED, TracePhase.ERROR, TracePhase.NETWORK_CHANGED)) break
                    SystemClock.sleep(100)
                }
                val result = TraceStore.snapshot.value
                assertEquals(result.message, TracePhase.COMPLETED, result.phase)
                assertEquals(30, result.completedRounds)
                assertEquals(1, result.destinationTtl)
                assertEquals(30, result.hops.single().received)
                assertEquals(0, result.hops.single().timeouts)
                assertEquals(30, result.tcpCheck?.destinationReplies)
                assertEquals(0, result.tcpCheck?.timeouts)
                instrumentation.waitForIdleSync()
                SystemClock.sleep(1000)
                capture("trace.png")

                runBlocking {
                    ReportHistory.save(context, result)
                    ReportHistory.refresh(context)
                    val saved = ReportHistory.reports.value.first()
                    assertTrue(saved.report.contains("127.0.0.1"))
                    assertTrue(saved.report.contains("TCP"))
                    ReportHistory.delete(context, saved.id)
                    ReportHistory.refresh(context)
                    assertTrue(ReportHistory.reports.value.none { it.id == saved.id })
                }
            }
        } finally {
            instrumentation.runOnMainSync { TraceController.stop(); activity?.finish() }
            if (Build.VERSION.SDK_INT >= 33) HardwareRenderer.setDrawingEnabled(wasDrawing)
        }
    }

    private fun capture(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        val colors = mutableSetOf<Int>()
        for (y in 0 until bitmap.height step 19) for (x in 0 until bitmap.width step 19) colors += bitmap.getPixel(x, y)
        assertTrue("The activity must be rendered, not a blank ATD frame", colors.size > 12)
        val directory = File(instrumentation.targetContext.filesDir, "verification").apply { mkdirs() }
        File(directory, name).outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
    }
}
