// SPDX-License-Identifier: MIT
// Copyright (c) 2026 MTR - Multi Trace Route contributors
package cy.ionescu.mtr.domain

enum class ProbeProtocol(val nativeCode: Int) { ICMP(1), UDP(2), TCP(3) }
enum class IpFamily { AUTO, IPV4, IPV6 }
enum class ProbeStatus {
    HOP, DESTINATION, REFUSED, TIMEOUT, UNREACHABLE, LOCAL_ERROR, UNSUPPORTED, CANCELLED,
}
enum class TracePhase {
    IDLE, RESOLVING, DISCOVERING, RUNNING, PAUSED, COMPLETED, STOPPED, ERROR, NETWORK_CHANGED;
    val isActive: Boolean get() = this == RESOLVING || this == DISCOVERING || this == RUNNING || this == PAUSED
}

data class TraceConfig(
    val host: String = "",
    val family: IpFamily = IpFamily.AUTO,
    val protocol: ProbeProtocol = ProbeProtocol.ICMP,
    val port: Int = 443,
    /** Zero requests a continuous, user-controlled session. */
    val rounds: Int = 100,
    val maxHops: Int = 30,
    val intervalMs: Int = 1000,
    val timeoutMs: Int = 1500,
    val resolveNames: Boolean = false,
    val stableUdp: Boolean = false,
    val keepScreenOn: Boolean = true,
)

/** One terminal result. The caller must deliver each completed native attempt exactly once. */
data class ProbeResult(
    val ttl: Int,
    val status: ProbeStatus,
    val address: String = "",
    val rttMs: Double = -1.0,
    val errno: Int = 0,
    val icmpType: Int = -1,
    val icmpCode: Int = -1,
    val retransmissions: Int = 0,
    val retransmissionsKnown: Boolean = false,
    val detail: String = "",
)

data class HopSnapshot(
    val ttl: Int,
    /** Finalized on-wire attempts: responses plus timeouts, not a raw TCP packet counter. */
    val sent: Int = 0,
    val received: Int = 0,
    val timeouts: Int = 0,
    val localErrors: Int = 0,
    val cancelled: Int = 0,
    val lastMs: Double? = null,
    val avgMs: Double? = null,
    val bestMs: Double? = null,
    val worstMs: Double? = null,
    val stdevMs: Double? = null,
    val addresses: List<String> = emptyList(),
    val hostname: String? = null,
    val reachedDestination: Boolean = false,
    val refused: Int = 0,
    val unreachable: Int = 0,
    val retransmissions: Int = 0,
    val retransmissionObservations: Int = 0,
    val lastDetail: String = "",
    /** Null preserves compatibility with manually constructed/imported snapshots. */
    val destinationReplies: Int? = null,
    val hopReplies: Int? = null,
    val addressesTruncated: Boolean = false,
    /** Last 50 completed attempts, including excluded local/cancelled slots in the window. */
    val recentReceived: Int? = null,
    val recentTimeouts: Int? = null,
    val recentLocalErrors: Int? = null,
    val recentDestinationReplies: Int? = null,
    val recentAvgMs: Double? = null,
    val p50: Double? = null, val p95: Double? = null, val p99: Double? = null,
    val jitter: Double? = null, val longestBurst: Int = 0, val retried: Int = 0,
    val outcomes: String = "",
) {
    val finalized: Long get() = received.toLong() + timeouts.toLong()
    val lossPercent: Double?
        get() = if (finalized > 0) 100.0 * timeouts / finalized else null
    val recentFinalized: Int?
        get() = if (recentReceived != null && recentTimeouts != null) {
            recentReceived + recentTimeouts
        } else null
    val recentLossPercent: Double?
        get() = recentFinalized?.takeIf { it > 0 }?.let { 100.0 * (recentTimeouts ?: 0) / it }
}

data class TraceSnapshot(
    val id: String = "",
    val config: TraceConfig = TraceConfig(),
    val resolvedAddress: String = "",
    val ipVersion: Int = 0,
    val networkLabel: String = "",
    val startedAtEpochMs: Long = 0,
    val elapsedMs: Long = 0,
    val phase: TracePhase = TracePhase.IDLE,
    val completedRounds: Int = 0,
    val hops: List<HopSnapshot> = emptyList(),
    val destinationTtl: Int? = null,
    val message: String? = null,
    val tcpCheck: HopSnapshot? = null,
    val segment: Int = 1,
    val priorSegments: List<String> = emptyList(),
    val pauseCount: Int = 0,
)

enum class FindingKind {
    HEALTHY, RESPONSE_LIMITING, NO_RESPONSE, DESTINATION_LOSS, SUSPECTED_SEGMENT,
    LATENCY, MULTIPATH, INCONCLUSIVE, LOCAL_ERROR, TCP_RETRANSMISSION,
}
enum class Severity { GOOD, INFO, WARNING, ERROR }

data class Finding(
    val kind: FindingKind,
    val severity: Severity,
    val title: String,
    val explanation: String,
    val hop: Int? = null,
)

data class Diagnosis(
    val severity: Severity,
    val title: String,
    val summary: String,
    val findings: List<Finding> = emptyList(),
    val preliminary: Boolean = false,
)
