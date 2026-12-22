// SPDX-License-Identifier: MIT
// Copyright (c) 2026 MTR - Multi Trace Route contributors
package cy.ionescu.mtr.domain

import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class TextReportTest {
    private fun snapshot(): TraceSnapshot = TraceSnapshot(
        config = TraceConfig("example.net", family = IpFamily.IPV6),
        resolvedAddress = "2001:db8:1234:5678:9012:3456:7890:abcd", ipVersion = 6,
        networkLabel = "Wi-Fi", startedAtEpochMs = 1_700_000_000_000,
        elapsedMs = 100500, phase = TracePhase.COMPLETED, destinationTtl = 1, completedRounds = 100,
        hops = listOf(HopSnapshot(1, 100, 100, avgMs = 12.5, lastMs = 12.0, bestMs = 10.0,
            worstMs = 20.0, stdevMs = 1.0, addresses = listOf("2001:db8:1234:5678:9012:3456:7890:abcd"),
            reachedDestination = true)),
    )

    @Test fun fullIpv6AndNumbersArePortableAcrossDeviceLocales() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val report = TextReport.render(snapshot())
            assertTrue(report.contains(snapshot().resolvedAddress))
            assertTrue(report.contains("12.5"))
            assertFalse(report.contains("12,5"))
            assertTrue(report.contains("2023-11-14T22:13:20Z"))
            assertTrue(report.contains("INTERPRETATION"))
        } finally { Locale.setDefault(before) }
    }

    @Test fun injectedTerminalAndLineControlsCannotCreateFakeHeadings() {
        val base = snapshot()
        val malicious = base.copy(config = base.config.copy(host = "good.example\nFAKE HEADING\u001b[31m"),
            hops = base.hops.map { it.copy(lastDetail = "failure\rINJECTED\u202E", hostname = "ptr\tname\u0000") })
        val report = TextReport.render(malicious)
        assertFalse(report.contains('\u001b'))
        assertFalse(report.contains('\r'))
        assertFalse(report.contains('\t'))
        assertFalse(report.contains('\u0000'))
        assertFalse(report.contains('\u202E'))
        assertFalse(report.contains("\nFAKE HEADING"))
    }

    @Test fun runningExportIsClearlyASnapshotWithPendingAttemptsExcluded() {
        val report = TextReport.render(snapshot().copy(phase = TracePhase.RUNNING))
        assertTrue(report.contains("Running snapshot; pending attempts excluded"))
    }

    @Test fun stoppedReportNamesTheRecordedReasonWithoutAssumingAUserStop() {
        val report = TextReport.render(snapshot().copy(phase = TracePhase.STOPPED,
            message = "Route length changed. The changed round was excluded."))
        assertTrue(report.contains("Stopped; see session note for the reason"))
        assertTrue(report.contains("Route length changed."))
        assertFalse(report.contains("Stopped by user"))
    }

    @Test fun reportDisclosesThatCompletedProbesInAnInterruptedRoundAreExcluded() {
        val report = TextReport.render(snapshot().copy(phase = TracePhase.STOPPED))
        assertTrue(report.contains("Only complete measurement rounds are summarized."))
        assertTrue(report.contains("round is excluded, including probes that completed earlier in that round."))
    }

    @Test fun tcpReportDoesNotClaimRawPacketLossOrHideRetryAvailability() {
        val base = snapshot()
        val report = TextReport.render(base.copy(config = base.config.copy(protocol = ProbeProtocol.TCP)))
        assertTrue(report.contains("NoResp%"))
        assertTrue(report.contains("Attempts are not TCP packets"))
        assertTrue(report.contains("counter available for 0 attempts"))
        assertTrue(report.contains("TCP connect attempts"))
    }

    @Test fun allRespondersAndExcludedErrorsRemainVisible() {
        val base = snapshot()
        val report = TextReport.render(base.copy(hops = base.hops.map {
            it.copy(addresses = it.addresses + "2001:db8::2", localErrors = 2, cancelled = 3)
        }))
        assertTrue(report.contains("2001:db8::2"))
        assertTrue(report.contains("Local errors excluded: 2"))
        assertTrue(report.contains("Cancelled attempts excluded: 3"))
    }
}
