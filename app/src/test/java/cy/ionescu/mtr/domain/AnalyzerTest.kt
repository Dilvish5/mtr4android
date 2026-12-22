// SPDX-License-Identifier: MIT
// Copyright (c) 2026 MTR - Multi Trace Route contributors
package cy.ionescu.mtr.domain

import org.junit.Assert.*
import org.junit.Test

class AnalyzerTest {
    private fun trace(vararg losses: Int, protocol: ProbeProtocol = ProbeProtocol.ICMP): TraceSnapshot =
        TraceSnapshot(config = TraceConfig("example.net", protocol = protocol), phase = TracePhase.COMPLETED,
            completedRounds = 100, destinationTtl = losses.size,
            hops = losses.mapIndexed { i, loss -> HopSnapshot(i + 1, sent = 100, received = 100 - loss,
                timeouts = loss, addresses = if (loss < 100) listOf("192.0.2.${i + 1}") else emptyList(),
                reachedDestination = i == losses.lastIndex && loss < 100) })

    @Test fun isolatedLossIsMarkedWithoutChangingTheRawMeasurement() {
        val snapshot = trace(0, 70, 0, 0)
        val diagnosis = Analyzer.analyze(snapshot)
        assertEquals(Severity.GOOD, diagnosis.severity)
        assertTrue(diagnosis.findings.any { it.kind == FindingKind.RESPONSE_LIMITING && it.hop == 2 })
        assertEquals("Probable response limiting", diagnosis.findings.single { it.kind == FindingKind.RESPONSE_LIMITING }.title)
        assertFalse(diagnosis.findings.any { it.kind == FindingKind.SUSPECTED_SEGMENT })
        assertEquals(70.0, snapshot.hops[1].lossPercent!!, 0.0)
    }

    @Test fun laterRepliesCanSuggestResponseLimitingWithoutConfirmingTheDestination() {
        val snapshot = trace(0, 70, 0, 100)
        val diagnosis = Analyzer.analyze(snapshot)
        val finding = diagnosis.findings.single { it.kind == FindingKind.RESPONSE_LIMITING }
        assertEquals(2, finding.hop)
        assertEquals("Possible response limiting", finding.title)
        assertTrue(finding.explanation.contains("later TTL 3"))
        assertTrue(finding.explanation.contains("does not establish destination reachability"))
        assertEquals("Destination not confirmed", diagnosis.title)
        assertEquals(Severity.WARNING, diagnosis.severity)
        assertFalse(diagnosis.findings.any { it.kind == FindingKind.HEALTHY })
        assertEquals(70.0, snapshot.hops[1].lossPercent!!, 0.0)

        for (unusableLater in listOf(snapshot.hops[2].copy(unreachable = 1), snapshot.hops[2].copy(localErrors = 1))) {
            val changed = snapshot.copy(hops = snapshot.hops.map { if (it.ttl == 3) unusableLater else it })
            assertFalse(Analyzer.analyze(changed).findings.any { it.kind == FindingKind.RESPONSE_LIMITING })
        }
    }

    @Test fun unconfirmedRoutesNeedEnoughComparableSamplesForResponseLimitingInference() {
        val base = trace(0, 70, 0, 100)
        val small = base.copy(completedRounds = 20, hops = base.hops.map {
            it.copy(sent = 20, received = it.received / 5, timeouts = it.timeouts / 5)
        })
        val diagnosis = Analyzer.analyze(small)
        assertTrue(diagnosis.preliminary)
        assertEquals("Destination not confirmed", diagnosis.title)
        assertFalse(diagnosis.findings.any { it.kind == FindingKind.RESPONSE_LIMITING })

        val incomparable = base.copy(hops = base.hops.map {
            if (it.ttl == 3) it.copy(sent = 30, received = 30) else it
        })
        assertFalse(Analyzer.analyze(incomparable).findings.any { it.kind == FindingKind.RESPONSE_LIMITING })
    }

    @Test fun silentIntermediateHopDoesNotMakeTheDestinationUnhealthy() {
        val diagnosis = Analyzer.analyze(trace(0, 100, 0, 0))
        assertEquals(Severity.GOOD, diagnosis.severity)
        assertTrue(diagnosis.findings.any { it.kind == FindingKind.NO_RESPONSE && it.hop == 2 })
    }

    @Test fun persistentSuffixSuggestsARegionButNotAFaultyDevice() {
        val diagnosis = Analyzer.analyze(trace(0, 0, 8, 9, 8))
        val finding = diagnosis.findings.single { it.kind == FindingKind.SUSPECTED_SEGMENT }
        assertEquals(3, finding.hop)
        assertTrue(finding.title.contains("2–3"))
        assertTrue(finding.explanation.contains("not proof"))
        assertEquals(Severity.ERROR, diagnosis.severity)
    }

    @Test fun earlierResponseLimiterDoesNotStealAttributionFromALaterPattern() {
        val diagnosis = Analyzer.analyze(trace(0, 80, 0, 5, 6, 5))
        assertTrue(diagnosis.findings.any { it.kind == FindingKind.RESPONSE_LIMITING && it.hop == 2 })
        assertEquals(4, diagnosis.findings.single { it.kind == FindingKind.SUSPECTED_SEGMENT }.hop)
    }

    @Test fun destinationOnlyLossDoesNotInventAnIntermediateFault() {
        val diagnosis = Analyzer.analyze(trace(0, 0, 0, 8))
        assertTrue(diagnosis.findings.any { it.kind == FindingKind.DESTINATION_LOSS })
        assertFalse(diagnosis.findings.any { it.kind == FindingKind.SUSPECTED_SEGMENT })
    }

    @Test fun unconfirmedDestinationNeverBecomesGreenFromTheLastRespondingRouter() {
        val base = trace(0, 0, 0)
        val diagnosis = Analyzer.analyze(base.copy(destinationTtl = null,
            hops = base.hops.map { it.copy(reachedDestination = false) }))
        assertEquals(Severity.WARNING, diagnosis.severity)
        assertEquals("Destination not confirmed", diagnosis.title)
        assertFalse(diagnosis.findings.any { it.kind == FindingKind.HEALTHY })
    }

    @Test fun allFinalTimeoutsRemainInconclusiveAboutWhetherTheHostIsDown() {
        val diagnosis = Analyzer.analyze(trace(0, 0, 100))
        assertEquals("Destination not confirmed", diagnosis.title)
        assertFalse(diagnosis.findings.any { it.kind == FindingKind.SUSPECTED_SEGMENT })
    }

    @Test fun smallSamplesDoNotTriggerRateLimitInference() {
        val base = trace(0, 70, 0)
        val small = base.copy(completedRounds = 20, hops = base.hops.map {
            it.copy(sent = 20, received = it.received / 5, timeouts = it.timeouts / 5)
        })
        val diagnosis = Analyzer.analyze(small)
        assertTrue(diagnosis.preliminary)
        assertEquals(Severity.INFO, diagnosis.severity)
        assertFalse(diagnosis.findings.any { it.kind == FindingKind.RESPONSE_LIMITING })
    }

    @Test fun incomparableSampleCountsDoNotProduceConfidentPolicyInference() {
        val base = trace(0, 70, 0)
        val hops = base.hops.toMutableList()
        hops[1] = hops[1].copy(sent = 40, received = 12, timeouts = 28)
        assertFalse(Analyzer.analyze(base.copy(hops = hops)).findings.any { it.kind == FindingKind.RESPONSE_LIMITING })
    }

    @Test fun routeChangesAtTheEndpointSuppressLossLocalization() {
        val base = trace(0, 10, 10)
        val hops = base.hops.toMutableList()
        hops[2] = hops[2].copy(destinationReplies = 40, hopReplies = 50)
        val diagnosis = Analyzer.analyze(base.copy(hops = hops))
        assertEquals(Severity.WARNING, diagnosis.severity)
        assertTrue(diagnosis.title.contains("Route"))
        assertFalse(diagnosis.findings.any { it.kind == FindingKind.SUSPECTED_SEGMENT })
    }

    @Test fun multipathSuppressesASingleFaultRegion() {
        val base = trace(0, 8, 8)
        val hops = base.hops.toMutableList()
        hops[1] = hops[1].copy(addresses = listOf("192.0.2.2", "192.0.2.12"))
        val diagnosis = Analyzer.analyze(base.copy(hops = hops))
        assertTrue(diagnosis.findings.any { it.kind == FindingKind.MULTIPATH })
        assertFalse(diagnosis.findings.any { it.kind == FindingKind.SUSPECTED_SEGMENT })
    }

    @Test fun slowIntermediateReplyDoesNotImplyEndpointLatency() {
        val base = trace(0, 0, 0)
        val latency = base.copy(hops = base.hops.mapIndexed { i, hop -> hop.copy(avgMs = if (i == 1) 150.0 else 20.0) })
        val diagnosis = Analyzer.analyze(latency)
        assertEquals(Severity.GOOD, diagnosis.severity)
        assertTrue(diagnosis.findings.any { it.kind == FindingKind.LATENCY && it.hop == 2 })
    }

    @Test fun networkChangesAndStopsAreNotAnUnqualifiedHealthyResult() {
        assertEquals(Severity.WARNING, Analyzer.analyze(trace(0, 0).copy(phase = TracePhase.NETWORK_CHANGED)).severity)
        assertEquals("Test stopped", Analyzer.analyze(trace(0, 0).copy(phase = TracePhase.STOPPED)).title)
        assertEquals(Severity.INFO, Analyzer.analyze(trace(0, 0).copy(phase = TracePhase.STOPPED)).severity)
    }

    @Test fun localErrorsAreReportedDespiteNoEndpointTimeouts() {
        val base = trace(0, 0)
        val diagnosis = Analyzer.analyze(base.copy(hops = base.hops.map { it.copy(localErrors = 2) }))
        assertEquals(Severity.WARNING, diagnosis.severity)
        assertTrue(diagnosis.findings.any { it.kind == FindingKind.LOCAL_ERROR })
    }

    @Test fun tcpRefusalIsAResponseButNotAnAvailableService() {
        val base = trace(0, 0, protocol = ProbeProtocol.TCP)
        val hops = base.hops.toMutableList()
        hops[1] = hops[1].copy(refused = 100)
        val diagnosis = Analyzer.analyze(base.copy(hops = hops))
        assertEquals(Severity.WARNING, diagnosis.severity)
        assertTrue(diagnosis.title.contains("refusals"))
        assertFalse(diagnosis.findings.any { it.kind == FindingKind.DESTINATION_LOSS })
    }

    @Test fun tcpRetryDoesNotProduceAZeroPacketLossClaim() {
        val base = trace(0, 0, protocol = ProbeProtocol.TCP)
        val hops = base.hops.toMutableList()
        hops[1] = hops[1].copy(retransmissions = 2, retransmissionObservations = 100)
        val diagnosis = Analyzer.analyze(base.copy(hops = hops))
        assertEquals(Severity.WARNING, diagnosis.severity)
        assertTrue(diagnosis.summary.contains("retries"))
    }

    @Test fun tcpSuccessIsLabeledAsAttemptSuccess() {
        val diagnosis = Analyzer.analyze(trace(0, 0, protocol = ProbeProtocol.TCP))
        assertEquals("No TCP attempt timeouts observed", diagnosis.title)
        assertTrue(diagnosis.summary.contains("not proof"))
    }

    @Test fun recentDeteriorationIsVisibleAlongsideSessionTotal() {
        val base = trace(0, 10)
        val hops = base.hops.toMutableList()
        hops[1] = hops[1].copy(recentReceived = 30, recentTimeouts = 20)
        val diagnosis = Analyzer.analyze(base.copy(hops = hops))
        assertTrue(diagnosis.findings.any { it.title == "More recent responses are missing" })
    }

    @Test fun recentRecoveryDoesNotEraseHistoricalLoss() {
        val base = trace(0, 10)
        val hops = base.hops.toMutableList()
        hops[1] = hops[1].copy(recentReceived = 50, recentTimeouts = 0)
        val diagnosis = Analyzer.analyze(base.copy(hops = hops))
        assertTrue(diagnosis.findings.any { it.title == "Recent window has no timeouts" })
        assertTrue(diagnosis.findings.any { it.kind == FindingKind.DESTINATION_LOSS })
    }
}
