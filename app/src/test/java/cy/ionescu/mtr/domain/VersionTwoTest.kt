// SPDX-License-Identifier: MIT
package cy.ionescu.mtr.domain
import org.junit.Assert.*
import org.junit.Test

class VersionTwoTest {
    @Test fun shorterRouteNeedsConfirmation() {
        val t = RouteTracker(30, 8)
        val rows = listOf(ProbeResult(5, ProbeStatus.REFUSED))
        assertEquals(RouteTracker.Decision.EXCLUDE, t.observe(rows))
        assertEquals(8, t.destination)
        assertEquals(RouteTracker.Decision.NEW_SEGMENT, t.observe(rows))
        assertEquals(5, t.limit)
    }
    @Test fun longerRouteAndTimeouts() {
        val t = RouteTracker(30, 5)
        repeat(5) { t.observe(listOf(ProbeResult(5, ProbeStatus.TIMEOUT))) }
        assertEquals(5, t.limit)
        val intermediate = ProbeResult(5, ProbeStatus.HOP)
        t.observe(listOf(intermediate))
        assertEquals(30, t.limit)
        repeat(2) { t.observe(listOf(intermediate, ProbeResult(7, ProbeStatus.DESTINATION))) }
        assertEquals(7, t.limit)
    }
    @Test fun latencyAndTimeoutStreak() {
        val a = HopAccumulator(1)
        listOf(1.0, 3.0, 7.0).forEach { a.record(ProbeResult(1, ProbeStatus.HOP, rttMs = it)) }
        repeat(3) { a.record(ProbeResult(1, ProbeStatus.TIMEOUT)) }
        val h = a.snapshot()
        assertEquals(3.0, h.p50!!, 0.001)
        assertEquals(7.0, h.p95!!, 0.001)
        assertEquals(7.0, h.p99!!, 0.001)
        assertEquals(3.0, h.jitter!!, 0.001)
        assertEquals(3, h.longestBurst)
    }
    @Test fun timingMatters() {
        fun sample(offset: Int): Boolean {
            val hops = (1..3).map { ttl ->
                val a = HopAccumulator(ttl)
                repeat(50) { round ->
                    val missing = ttl > 1 && round % 5 == if (ttl == 2) offset else 0
                    a.record(ProbeResult(ttl, when {
                        missing -> ProbeStatus.TIMEOUT
                        ttl == 3 -> ProbeStatus.DESTINATION
                        else -> ProbeStatus.HOP
                    }, if (missing) "" else "192.0.2.$ttl", if (missing) -1.0 else 5.0))
                }
                a.snapshot()
            }
            return Analyzer.analyze(TraceSnapshot(phase = TracePhase.COMPLETED, destinationTtl = 3,
                completedRounds = 50, hops = hops)).findings.any { it.kind == FindingKind.SUSPECTED_SEGMENT }
        }
        assertTrue(sample(0))
        assertFalse(sample(1))
    }
    @Test fun checkIsIndependent() {
        val a = HopAccumulator(255)
        a.record(ProbeResult(255, ProbeStatus.REFUSED, "127.0.0.1", 1.0))
        val s = TraceSnapshot(config = TraceConfig("localhost", protocol = ProbeProtocol.TCP),
            phase = TracePhase.COMPLETED, tcpCheck = a.snapshot(), hops = listOf(HopSnapshot(1, timeouts = 1)))
        assertTrue(Analyzer.analyze(s).title.contains("TCP replied"))
        val report = TextReport.render(s)
        assertTrue(report.contains("Open 0, refused 1"))
        assertTrue(report.contains("0.2.3"))
    }
}
