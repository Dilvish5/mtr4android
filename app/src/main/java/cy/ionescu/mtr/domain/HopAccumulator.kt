// SPDX-License-Identifier: MIT
// Copyright (c) 2026 MTR - Multi Trace Route contributors
package cy.ionescu.mtr.domain

import java.util.ArrayDeque
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Streaming, bounded-memory statistics. Native results are already correlated with a single
 * attempt. Pending attempts never enter this object. Cancelled attempts are excluded entirely:
 * cancellation can race transmission, so the application cannot safely call them lost packets.
 */
class HopAccumulator(val ttl: Int) {
    private var responses = 0
    private var streak = 0
    private var longest = 0
    private var retried = 0
    private var timeouts = 0
    private var localErrors = 0
    private var cancelled = 0
    private var destinationReplies = 0
    private var hopReplies = 0
    private var refused = 0
    private var unreachable = 0
    private var retransmissions = 0
    private var retransmissionObservations = 0
    private val addresses = linkedSetOf<String>()
    private var addressesTruncated = false
    private var lastDetail = ""
    private var last: Double? = null
    private var best: Double? = null
    private var worst: Double? = null
    private var latencyCount = 0L
    private var mean = 0.0
    private var sumSquaredDifferences = 0.0
    private val recent = ArrayDeque<ProbeResult>(RECENT_WINDOW)

    init { require(ttl in 1..255) { "TTL must be in 1..255" } }

    @Synchronized
    fun record(result: ProbeResult) {
        require(result.ttl == ttl) { "A result must be recorded at its own TTL" }
        if (recent.size == RECENT_WINDOW) recent.removeFirst()
        // Bounded strings also limit retained memory for unexpected malformed native results.
        val safeResult = result.copy(address = result.address.take(128), detail = result.detail.take(1024))
        recent.addLast(safeResult)
        if (safeResult.detail.isNotBlank()) lastDetail = safeResult.detail

        streak = if (result.status == ProbeStatus.TIMEOUT) streak + 1 else 0
        longest = max(longest, streak)
        when (result.status) {
            ProbeStatus.LOCAL_ERROR, ProbeStatus.UNSUPPORTED -> { localErrors++; return }
            ProbeStatus.CANCELLED -> { cancelled++; return }
            ProbeStatus.TIMEOUT -> { timeouts++; last = null }
            else -> {
                responses++
                when (result.status) {
                    ProbeStatus.DESTINATION -> destinationReplies++
                    ProbeStatus.REFUSED -> { destinationReplies++; refused++ }
                    ProbeStatus.HOP -> hopReplies++
                    ProbeStatus.UNREACHABLE -> unreachable++
                    else -> Unit
                }
                if (safeResult.address.isNotBlank()) {
                    if (safeResult.address in addresses || addresses.size < MAX_ADDRESSES) {
                        addresses.add(safeResult.address)
                    } else {
                        addressesTruncated = true
                    }
                }
                val rtt = result.rttMs.takeIf { it.isFinite() && it >= 0.0 }
                last = rtt
                if (rtt != null) {
                    latencyCount++
                    val delta = rtt - mean
                    mean += delta / latencyCount
                    sumSquaredDifferences += delta * (rtt - mean)
                    best = min(best ?: rtt, rtt)
                    worst = max(worst ?: rtt, rtt)
                }
            }
        }
        if (result.retransmissionsKnown) {
            retransmissionObservations++
            if (result.retransmissions > 0) retried++
            retransmissions += result.retransmissions.coerceAtLeast(0)
        }
    }

    @Synchronized
    fun snapshot(hostname: String? = null): HopSnapshot {
        var recentResponses = 0
        var recentTimeouts = 0
        var recentErrors = 0
        var recentDestinations = 0
        var recentLatencySum = 0.0
        var recentLatencyCount = 0
        for (probe in recent) {
            when (probe.status) {
                ProbeStatus.TIMEOUT -> recentTimeouts++
                ProbeStatus.LOCAL_ERROR, ProbeStatus.UNSUPPORTED -> recentErrors++
                ProbeStatus.CANCELLED -> Unit
                else -> {
                    recentResponses++
                    if (probe.status == ProbeStatus.DESTINATION || probe.status == ProbeStatus.REFUSED) {
                        recentDestinations++
                    }
                    if (probe.rttMs.isFinite() && probe.rttMs >= 0.0) {
                        recentLatencySum += probe.rttMs
                        recentLatencyCount++
                    }
                }
            }
        }
        val values = recent.mapNotNull { p ->
            p.rttMs.takeIf { it.isFinite() && it >= 0 && p.status in listOf(
                ProbeStatus.HOP, ProbeStatus.DESTINATION, ProbeStatus.REFUSED, ProbeStatus.UNREACHABLE) }
        }
        val ordered = values.sorted()
        fun percentile(p: Int) = ordered.getOrNull((ordered.size * p + 99) / 100 - 1)
        return HopSnapshot(
            p50 = percentile(50), p95 = percentile(95), p99 = percentile(99),
            jitter = if (values.size > 1) values.zipWithNext { a,b -> kotlin.math.abs(a-b) }.average() else null,
            longestBurst = longest, retried = retried,
            outcomes = recent.joinToString("") { when (it.status) {
                ProbeStatus.TIMEOUT -> "x"
                ProbeStatus.HOP, ProbeStatus.REFUSED, ProbeStatus.DESTINATION -> "."
                else -> "?"
            } },
            ttl = ttl, sent = responses + timeouts, received = responses, timeouts = timeouts,
            localErrors = localErrors, cancelled = cancelled,
            lastMs = last, avgMs = mean.takeIf { latencyCount > 0 }, bestMs = best, worstMs = worst,
            // Population standard deviation of valid response times, never timeout substitutes.
            stdevMs = if (latencyCount > 0) sqrt(max(0.0, sumSquaredDifferences / latencyCount)) else null,
            addresses = addresses.toList(), hostname = hostname?.take(253),
            reachedDestination = destinationReplies > 0, refused = refused, unreachable = unreachable,
            retransmissions = retransmissions, retransmissionObservations = retransmissionObservations,
            lastDetail = lastDetail, destinationReplies = destinationReplies, hopReplies = hopReplies,
            addressesTruncated = addressesTruncated,
            recentReceived = recentResponses, recentTimeouts = recentTimeouts,
            recentLocalErrors = recentErrors, recentDestinationReplies = recentDestinations,
            recentAvgMs = if (recentLatencyCount > 0) recentLatencySum / recentLatencyCount else null,
        )
    }

    companion object {
        const val RECENT_WINDOW = 50
        const val MAX_ADDRESSES = 16
    }
}
