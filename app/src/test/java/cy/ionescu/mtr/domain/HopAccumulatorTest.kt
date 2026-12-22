// SPDX-License-Identifier: MIT
// Copyright (c) 2026 MTR - Multi Trace Route contributors
package cy.ionescu.mtr.domain

import org.junit.Assert.*
import org.junit.Test

class HopAccumulatorTest {
    @Test fun localErrorsAndCancellationDoNotInventLoss() {
        val accumulator = HopAccumulator(1)
        accumulator.record(ProbeResult(1, ProbeStatus.HOP, "192.0.2.1", 20.0))
        accumulator.record(ProbeResult(1, ProbeStatus.TIMEOUT))
        accumulator.record(ProbeResult(1, ProbeStatus.LOCAL_ERROR, detail = "Network unavailable"))
        accumulator.record(ProbeResult(1, ProbeStatus.UNSUPPORTED, detail = "Socket unavailable"))
        accumulator.record(ProbeResult(1, ProbeStatus.CANCELLED))
        val hop = accumulator.snapshot()
        assertEquals(2, hop.sent)
        assertEquals(1, hop.received)
        assertEquals(2, hop.localErrors)
        assertEquals(1, hop.cancelled)
        assertEquals(50.0, hop.lossPercent!!, 0.0)
        assertEquals(20.0, hop.avgMs!!, 0.0)
        assertNull(hop.lastMs)
    }

    @Test fun emptyOrWhollyLocalSamplesHaveUnknownLoss() {
        val accumulator = HopAccumulator(1)
        assertNull(accumulator.snapshot().lossPercent)
        accumulator.record(ProbeResult(1, ProbeStatus.LOCAL_ERROR))
        assertNull(accumulator.snapshot().lossPercent)
        assertEquals(0, accumulator.snapshot().sent)
    }

    @Test fun refusedAndUnreachableAreResponsesWithDifferentEndpointMeaning() {
        val accumulator = HopAccumulator(3)
        accumulator.record(ProbeResult(3, ProbeStatus.REFUSED, "192.0.2.3", 12.0))
        accumulator.record(ProbeResult(3, ProbeStatus.UNREACHABLE, "192.0.2.2", 14.0))
        accumulator.record(ProbeResult(3, ProbeStatus.HOP, "192.0.2.2", 10.0))
        val hop = accumulator.snapshot()
        assertEquals(3, hop.received)
        assertEquals(0.0, hop.lossPercent!!, 0.0)
        assertEquals(1, hop.destinationReplies)
        assertEquals(1, hop.hopReplies)
        assertEquals(1, hop.refused)
        assertEquals(1, hop.unreachable)
        assertTrue(hop.reachedDestination)
    }

    @Test fun welfordUsesValidResponsesOnlyAndPopulationDeviation() {
        val accumulator = HopAccumulator(1)
        for (rtt in listOf(10.0, 20.0, 30.0, Double.NaN, Double.POSITIVE_INFINITY, -1.0)) {
            accumulator.record(ProbeResult(1, ProbeStatus.HOP, rttMs = rtt))
        }
        accumulator.record(ProbeResult(1, ProbeStatus.TIMEOUT))
        val hop = accumulator.snapshot()
        assertEquals(6, hop.received)
        assertEquals(20.0, hop.avgMs!!, 1e-9)
        assertEquals(10.0, hop.bestMs!!, 0.0)
        assertEquals(30.0, hop.worstMs!!, 0.0)
        assertEquals(kotlin.math.sqrt(200.0 / 3), hop.stdevMs!!, 1e-9)
    }

    @Test fun recentWindowDoesNotEraseEarlierTimeouts() {
        val accumulator = HopAccumulator(1)
        repeat(10) { accumulator.record(ProbeResult(1, ProbeStatus.TIMEOUT)) }
        repeat(50) { accumulator.record(ProbeResult(1, ProbeStatus.DESTINATION, rttMs = 5.0)) }
        val hop = accumulator.snapshot()
        assertEquals(10, hop.timeouts)
        assertEquals(60, hop.sent)
        assertEquals(50, hop.recentFinalized)
        assertEquals(0, hop.recentTimeouts)
        assertEquals(0.0, hop.recentLossPercent!!, 0.0)
        assertEquals(5.0, hop.recentAvgMs!!, 0.0)
    }

    @Test fun recentWindowIncludesLocalSlotsWithoutCallingThemLoss() {
        val accumulator = HopAccumulator(1)
        repeat(50) { accumulator.record(ProbeResult(1, ProbeStatus.HOP, rttMs = 5.0)) }
        repeat(10) { accumulator.record(ProbeResult(1, ProbeStatus.LOCAL_ERROR)) }
        val hop = accumulator.snapshot()
        assertEquals(40, hop.recentFinalized)
        assertEquals(10, hop.recentLocalErrors)
        assertEquals(0.0, hop.recentLossPercent!!, 0.0)
    }

    @Test fun distinctRespondersAndRetryObservationsAreBoundedAndExplicit() {
        val accumulator = HopAccumulator(1)
        repeat(100) {
            accumulator.record(ProbeResult(1, ProbeStatus.HOP, "2001:db8::$it", 10.0,
                retransmissions = if (it == 0) 2 else 0, retransmissionsKnown = it < 5))
        }
        val hop = accumulator.snapshot()
        assertEquals(HopAccumulator.MAX_ADDRESSES, hop.addresses.size)
        assertTrue(hop.addressesTruncated)
        assertEquals(2, hop.retransmissions)
        assertEquals(5, hop.retransmissionObservations)
    }

    @Test(expected = IllegalArgumentException::class)
    fun resultCannotBeAssignedToAnotherTtl() {
        HopAccumulator(1).record(ProbeResult(2, ProbeStatus.HOP))
    }
}
