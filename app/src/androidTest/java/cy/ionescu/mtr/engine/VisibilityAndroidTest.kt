// SPDX-License-Identifier: MIT
package cy.ionescu.mtr.engine

import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import cy.ionescu.mtr.MainActivity
import cy.ionescu.mtr.domain.IpFamily
import cy.ionescu.mtr.domain.ProbeProtocol
import cy.ionescu.mtr.domain.TraceConfig
import cy.ionescu.mtr.domain.TracePhase
import cy.ionescu.mtr.domain.TraceSnapshot
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.net.ServerSocket

@RunWith(AndroidJUnit4::class)
class VisibilityAndroidTest {
    @Test fun hidingActivityFreezesRoundsAndResumeCompletesWithoutFalseLoss() {
        ServerSocket(0, 128, InetAddress.getByName("127.0.0.1")).use { server ->
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    TraceController.start(activity, TraceConfig(host = "127.0.0.1",
                        family = IpFamily.IPV4, protocol = ProbeProtocol.TCP, port = server.localPort,
                        rounds = 20, maxHops = 4, intervalMs = 300, timeoutMs = 1000))
                }
                val initial = waitFor { it.phase == TracePhase.RUNNING && it.completedRounds >= 2 }
                scenario.moveToState(Lifecycle.State.CREATED)
                val paused = waitFor { it.phase == TracePhase.PAUSED }
                SystemClock.sleep(1200)
                val stillPaused = TraceStore.snapshot.value
                assertEquals(paused.completedRounds, stillPaused.completedRounds)
                assertEquals(paused.elapsedMs, stillPaused.elapsedMs)
                assertEquals(initial.id, paused.id)
                scenario.moveToState(Lifecycle.State.RESUMED)
                val done = waitFor { it.phase == TracePhase.COMPLETED }
                assertEquals(initial.id, done.id)
                assertEquals(1, done.pauseCount)
                assertEquals(20, done.completedRounds)
                assertEquals(20, done.hops.single().received)
                assertEquals(0, done.hops.single().timeouts)
                assertEquals(20, done.tcpCheck?.destinationReplies)
            }
        }
    }

    private fun waitFor(predicate: (TraceSnapshot) -> Boolean): TraceSnapshot {
        val deadline = SystemClock.elapsedRealtime() + 30_000
        while (SystemClock.elapsedRealtime() < deadline) {
            val current = TraceStore.snapshot.value
            if (predicate(current)) return current
            assertFalse(current.message, current.phase == TracePhase.ERROR || current.phase == TracePhase.NETWORK_CHANGED)
            SystemClock.sleep(30)
        }
        throw AssertionError("Unexpected session state: ${TraceStore.snapshot.value}")
    }
}
