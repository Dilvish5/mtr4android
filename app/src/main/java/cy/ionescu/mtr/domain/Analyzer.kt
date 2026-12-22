// SPDX-License-Identifier: MIT
// Copyright (c) 2026 MTR - Multi Trace Route contributors
package cy.ionescu.mtr.domain

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Explainable heuristics, not a fault-location oracle. Different TTLs use different packets;
 * ICMP control-plane policy, ECMP and return paths can change the observed response pattern.
 * Thresholds deliberately avoid assigning a forwarding fault to an isolated slow/silent hop.
 */
object Analyzer {
    private const val MIN_SAMPLES = 30L

    fun analyze(snapshot: TraceSnapshot): Diagnosis {
        when (snapshot.phase) {
            TracePhase.PAUSED -> return Diagnosis(Severity.INFO, "Trace paused", "Measurements resume when you return to the app. Unfinished rounds are excluded from loss.", preliminary = true)
            TracePhase.IDLE -> return Diagnosis(Severity.INFO, "Ready to trace", "Choose a target and start a test.")
            TracePhase.RESOLVING -> return Diagnosis(Severity.INFO, "Resolving target", "Selecting an address on the active network.", preliminary = true)
            TracePhase.DISCOVERING -> return Diagnosis(Severity.INFO, "Discovering route", "Finding responding hops before the measurement rounds begin.", preliminary = true)
            else -> Unit
        }
        val hops = snapshot.hops.sortedBy { it.ttl }
        val findings = mutableListOf<Finding>()
        val destination = snapshot.destinationTtl?.let { ttl -> hops.firstOrNull { it.ttl == ttl } }
            ?: hops.firstOrNull { it.reachedDestination }
        val endpointReplies = destination?.let { it.destinationReplies ?: if (it.reachedDestination) it.received else 0 } ?: 0
        val confirmedDestination = destination?.takeIf { endpointReplies > 0 }
        val preliminary = (destination?.finalized ?: hops.minOfOrNull { it.finalized } ?: 0L) < MIN_SAMPLES
        val multiplePaths = hops.any { it.addresses.size > 1 || it.addressesTruncated }
        val localErrors = hops.sumOf { it.localErrors.toLong() }
        val retransmissions = hops.sumOf { it.retransmissions.toLong() }
        val responseLimited = mutableSetOf<Int>()

        for (hop in hops) {
            if (hop.localErrors > 0) {
                findings += Finding(FindingKind.LOCAL_ERROR, Severity.WARNING, "Local measurement errors",
                    "${hop.localErrors} local errors at TTL ${hop.ttl} were excluded from response loss. ${hop.lastDetail}".trim(), hop.ttl)
            }
            if (hop.unreachable > 0) {
                findings += Finding(FindingKind.INCONCLUSIVE, Severity.WARNING, "Unreachable response received",
                    "${hop.unreachable} probes at TTL ${hop.ttl} received an ICMP unreachable response. This is a response, not a timeout; the destination may still be unconfirmed. ${hop.lastDetail}".trim(), hop.ttl)
            }
            if (hop.addresses.size > 1 || hop.addressesTruncated) {
                findings += Finding(FindingKind.MULTIPATH, Severity.INFO, "Multiple responders observed",
                    "More than one address answered at TTL ${hop.ttl}. ECMP or route changes can mix paths. Loss is aggregated by TTL; individual responder loss cannot be inferred.", hop.ttl)
            }
            if (hop.received == 0 && hop.timeouts > 0) {
                val laterResponded = hops.any { it.ttl > hop.ttl && it.received > 0 }
                findings += Finding(FindingKind.NO_RESPONSE, Severity.INFO, "Hop does not reply",
                    if (laterResponded) "No replies were received at TTL ${hop.ttl}, while later TTLs replied. A silent hop does not establish a forwarding failure."
                    else "No reply arrived before the timeout at TTL ${hop.ttl}. Filtering, response policy and missing connectivity cannot be distinguished here.", hop.ttl)
            } else if (hop.localErrors == 0 && hop.unreachable == 0 && confirmedDestination != null && confirmedDestination.localErrors == 0 && (confirmedDestination.hopReplies ?: 0) == 0 &&
                confirmedDestination.unreachable == 0 && hop.ttl < confirmedDestination.ttl &&
                comparable(hop, confirmedDestination) && significantlyHigher(hop, confirmedDestination)) {
                responseLimited += hop.ttl
                findings += Finding(FindingKind.RESPONSE_LIMITING, Severity.INFO, "Probable response limiting",
                    "${percent(hop.lossPercent)} of replies were missing at TTL ${hop.ttl}, compared with ${percent(confirmedDestination.lossPercent)} at the destination. The extra intermediate-hop loss does not persist to the endpoint. Limiting, deprioritization or return-path differences are possible.", hop.ttl)
            } else if (hop.received > 0 && hop.unreachable == 0 && hop.localErrors == 0) {
                val later = hops.firstOrNull {
                    it.ttl > hop.ttl && it.received > 0 && it.unreachable == 0 && it.localErrors == 0 &&
                        comparable(hop, it) && significantlyHigher(hop, it)
                }
                if (later != null) {
                    responseLimited += hop.ttl
                    findings += Finding(FindingKind.RESPONSE_LIMITING, Severity.INFO, "Possible response limiting",
                        "${percent(hop.lossPercent)} of replies were missing at TTL ${hop.ttl}, compared with ${percent(later.lossPercent)} at later TTL ${later.ttl}. The extra missing replies do not persist as far as TTL ${later.ttl}. Limiting, deprioritization or return-path differences are possible; this comparison does not establish destination reachability.", hop.ttl)
                }
            }
        }

        if (snapshot.config.protocol == ProbeProtocol.TCP) {
            findings += Finding(FindingKind.TCP_RETRANSMISSION,
                if (retransmissions > 0) Severity.WARNING else Severity.INFO,
                if (retransmissions > 0) "TCP retransmissions observed" else "TCP connection-attempt measurement",
                if (retransmissions > 0) "$retransmissions TCP retransmissions were reported by the kernel. Successful connection attempts can include retries; their success rate does not prove zero packet loss. Times measure complete attempts."
                else "TCP results count connection attempts and their response times. The kernel may retransmit a SYN; this is not a raw single-SYN packet-loss measurement. Retransmission counters may be unavailable on some results.")
        }

        if (confirmedDestination != null && (confirmedDestination.hopReplies ?: 0) == 0 &&
            confirmedDestination.unreachable == 0 && confirmedDestination.finalized >= MIN_SAMPLES) {
            detectLatency(hops, confirmedDestination, findings)
            addRecentObservation(confirmedDestination, findings)
            if (confirmedDestination.timeouts >= 3 && confirmedDestination.localErrors == 0 && !multiplePaths) {
                val responding = hops.filter {
                    it.ttl <= confirmedDestination.ttl && it.received > 0 && it.localErrors == 0 && it.unreachable == 0 && it.ttl !in responseLimited &&
                        comparable(it, confirmedDestination)
                }
                // Only describe a suffix of comparable responding TTLs whose response-loss
                // ranges overlap the destination's. Never subtract hop percentages.
                val candidate = responding.firstOrNull { first ->
                    first.ttl < confirmedDestination.ttl && first.timeouts >= 3 &&
                        responding.filter { it.ttl >= first.ttl }.let { suffix ->
                            suffix.size >= 2 && suffix.all { it.timeouts >= 3 && overlaps(it, confirmedDestination) && aligned(it, confirmedDestination) }
                        } &&
                        hops.filter { it.ttl in first.ttl..confirmedDestination.ttl && it.received > 0 }
                            .all { comparable(it, confirmedDestination) || it.ttl in responseLimited }
                }
                if (candidate != null) {
                    val previous = responding.lastOrNull { it.ttl < candidate.ttl && (it.lossPercent ?: 100.0) <= 1.0 }
                    val zone = if (previous != null) "hops ${previous.ttl}–${candidate.ttl}" else "hop ${candidate.ttl}"
                    findings += Finding(FindingKind.SUSPECTED_SEGMENT, Severity.WARNING, "Persistent pattern near $zone",
                        "Comparable response loss appears from around $zone through the destination. This is a suspected region, not proof that a specific router or forward link is faulty; replies may take different return paths.", candidate.ttl)
                }
            }
        }

        val interruption = when (snapshot.phase) {
            TracePhase.ERROR -> Diagnosis(Severity.ERROR, "Test could not complete",
                snapshot.message ?: "A local error interrupted the measurement. Completed results are preserved.", findings, preliminary)
            TracePhase.NETWORK_CHANGED -> Diagnosis(Severity.WARNING, "Network changed",
                "The original network changed or disconnected. Results from different networks were not combined. ${snapshot.message.orEmpty()}".trim(), findings, preliminary)
            else -> null
        }
        if (interruption != null) return interruption

        val direct = snapshot.tcpCheck
        if (confirmedDestination == null && direct != null && (direct.destinationReplies ?: 0) > 0) {
            return Diagnosis(Severity.INFO, "TCP replied, route incomplete",
                "Direct TCP checks received ${direct.destinationReplies} replies, including ${direct.refused} refusals. The trace did not establish the endpoint TTL.", findings, preliminary)
        }
        if (confirmedDestination != null && direct != null && direct.timeouts > 0 && confirmedDestination.timeouts == 0) {
            return Diagnosis(Severity.WARNING, "Direct TCP checks missed replies",
                "${direct.timeouts} direct attempts timed out across all rounds. The current route segment has no endpoint timeouts. The location is uncertain.", findings, preliminary)
        }
        if (confirmedDestination == null) {
            val currentlyCollecting = snapshot.phase == TracePhase.RUNNING && preliminary
            val title = when {
                localErrors > 0 -> "Measurement limited by local errors"
                snapshot.phase == TracePhase.STOPPED -> "Test stopped; destination unconfirmed"
                currentlyCollecting -> "Collecting responses"
                else -> "Destination not confirmed"
            }
            val summary = if (currentlyCollecting && localErrors == 0L) {
                "Waiting for a response that identifies the destination. An unanswered final hop does not establish that the host is down."
            } else {
                "The destination did not provide a confirming response in the measured attempts. Filtering, UDP service behavior, route changes and connectivity failures cannot be distinguished from this trace alone."
            }
            findings += Finding(FindingKind.INCONCLUSIVE, Severity.WARNING, "Endpoint response unavailable", summary, destination?.ttl)
            return Diagnosis(if (currentlyCollecting && localErrors == 0L) Severity.INFO else Severity.WARNING,
                title, summary, findings, preliminary)
        }

        val destinationHopReplies = confirmedDestination.hopReplies ?: 0
        if (destinationHopReplies > 0 || confirmedDestination.unreachable > 0) {
            val summary = "TTL ${confirmedDestination.ttl} returned both endpoint and intermediate/error responses. The route or response behavior changed; the aggregate TTL response rate cannot be treated as a stable destination loss rate."
            findings += Finding(FindingKind.INCONCLUSIVE, Severity.WARNING, "Endpoint position or behavior changed", summary, confirmedDestination.ttl)
            return Diagnosis(Severity.WARNING, "Route needs another measurement", summary, findings, preliminary)
        }

        val n = confirmedDestination.finalized
        val loss = confirmedDestination.lossPercent ?: 0.0
        val isTcp = snapshot.config.protocol == ProbeProtocol.TCP
        if (confirmedDestination.timeouts > 0) {
            val noun = if (isTcp) "TCP attempts" else "probes"
            val summary = "${confirmedDestination.timeouts} of $n completed $noun received no response before the timeout (${percent(loss)}). " +
                if (multiplePaths) "Multiple responders were observed, so loss location is uncertain."
                else "This observes missing replies, not a proven failure of a specific router."
            findings += Finding(FindingKind.DESTINATION_LOSS, if (!preliminary && loss >= 5.0 && confirmedDestination.timeouts >= 3) Severity.ERROR else Severity.WARNING,
                if (isTcp) "Destination TCP attempt timeouts" else "Missing destination replies", summary, confirmedDestination.ttl)
            return Diagnosis(if (!preliminary && loss >= 5.0 && confirmedDestination.timeouts >= 3) Severity.ERROR else Severity.WARNING,
                (if (preliminary) "Preliminary: " else "") + if (isTcp) "TCP timeouts observed" else "Destination response loss observed",
                summary + if (snapshot.phase == TracePhase.STOPPED) " The test was stopped; cancelled attempts were excluded." else "",
                findings, preliminary)
        }

        if (isTcp && confirmedDestination.refused > 0) {
            return Diagnosis(Severity.WARNING, "Target answered; port refusals observed",
                "All $n completed attempts received a response, but ${confirmedDestination.refused} were refused. A refusal confirms a response from the endpoint or a responding firewall, not an available service.", findings, preliminary)
        }

        if (localErrors > 0 || retransmissions > 0) {
            return Diagnosis(Severity.WARNING, "Replies received; measurement needs context",
                "No destination timeouts were observed in $n completed attempts. " +
                    if (localErrors > 0) "$localErrors local errors were excluded; check the measurement details."
                    else "TCP retries were observed, so successful attempts must not be interpreted as zero single-packet loss.",
                findings, preliminary)
        }

        if (snapshot.phase == TracePhase.STOPPED) {
            return Diagnosis(Severity.INFO, "Test stopped",
                "No destination response loss was observed in $n completed attempts. Cancelled attempts are excluded; this describes the measured sample only.", findings, preliminary)
        }
        if (preliminary) {
            if (snapshot.phase == TracePhase.COMPLETED) return Diagnosis(Severity.INFO,
                "Small sample: $n responses", "No destination timeouts in this completed test. Run at least $MIN_SAMPLES rounds for interpretation.", findings, true)
            return Diagnosis(Severity.INFO, "Collecting more samples",
                "No destination timeouts so far ($n completed attempts). At least $MIN_SAMPLES are needed before applying the normal interpretation rules.", findings, true)
        }
        val summary = if (isTcp) "All $n completed connection attempts received a response. This measures attempt success, not proof of zero single-packet loss."
            else "All $n completed destination probes received a response. No destination response loss was observed in this sample."
        findings += Finding(FindingKind.HEALTHY, Severity.GOOD, "No destination timeouts observed", summary, confirmedDestination.ttl)
        return Diagnosis(Severity.GOOD, if (isTcp) "No TCP attempt timeouts observed" else "No destination loss observed", summary, findings)
    }

    // Only compare slots from the same complete rounds. Synthetic/imported
    // summaries without slot data retain the aggregate-only heuristic.
    private fun aligned(a: HopSnapshot, b: HopSnapshot): Boolean {
        if (a === b || a.outcomes.isEmpty() || b.outcomes.isEmpty()) return true
        if (a.outcomes.length != b.outcomes.length) return false
        val pairs = a.outcomes.zip(b.outcomes).filter { it.first != '?' && it.second != '?' }
        val shared = pairs.count { it.first == 'x' && it.second == 'x' }
        val expected = pairs.count { it.first == 'x' } * pairs.count { it.second == 'x' }.toDouble() / pairs.size.coerceAtLeast(1)
        return shared >= 2 && shared > expected
    }

    private fun comparable(a: HopSnapshot, b: HopSnapshot): Boolean =
        a.finalized >= MIN_SAMPLES && b.finalized >= MIN_SAMPLES &&
            abs(a.finalized - b.finalized).toDouble() <= max(5.0, max(a.finalized, b.finalized) * 0.2)

    private fun significantlyHigher(a: HopSnapshot, b: HopSnapshot): Boolean =
        (a.lossPercent ?: 0.0) - (b.lossPercent ?: 0.0) >= 5.0 && wilson(a).first > wilson(b).second

    /** Wilson 95% bounds help avoid comparing noise as a definite response-policy difference. */
    private fun wilson(hop: HopSnapshot): Pair<Double, Double> {
        val n = hop.finalized.toDouble()
        if (n <= 0.0) return 0.0 to 1.0
        val p = hop.timeouts / n
        val z2 = 1.96 * 1.96
        val denominator = 1.0 + z2 / n
        val center = (p + z2 / (2.0 * n)) / denominator
        val margin = 1.96 * sqrt((p * (1.0 - p) + z2 / (4.0 * n)) / n) / denominator
        return (center - margin).coerceAtLeast(0.0) to (center + margin).coerceAtMost(1.0)
    }

    private fun overlaps(a: HopSnapshot, b: HopSnapshot): Boolean {
        val ai = wilson(a)
        val bi = wilson(b)
        return ai.first <= bi.second && bi.first <= ai.second
    }

    private fun detectLatency(hops: List<HopSnapshot>, destination: HopSnapshot, findings: MutableList<Finding>) {
        val endpointAvg = destination.avgMs ?: return
        for (hop in hops.filter { it.ttl < destination.ttl && comparable(it, destination) }) {
            val average = hop.avgMs ?: continue
            if (average > endpointAvg + 20.0 && average > endpointAvg * 1.5) {
                findings += Finding(FindingKind.LATENCY, Severity.INFO, "Slow hop response, faster endpoint",
                    "Average response at TTL ${hop.ttl} was ${decimal(average)} ms, while the destination averaged ${decimal(endpointAvg)} ms. This intermediate response delay does not persist to the endpoint.", hop.ttl)
            }
        }
        // A lasting RTT increase can simply be physical distance. Describe it without calling
        // it congestion, and do not derive a one-way link delay by subtracting these RTTs.
        val regular = hops.filter { it.received >= MIN_SAMPLES && it.avgMs != null && it.ttl <= destination.ttl }
        for ((before, after) in regular.zipWithNext()) {
            val beforeAvg = before.avgMs ?: continue
            val afterAvg = after.avgMs ?: continue
            if (afterAvg - beforeAvg >= 25.0 && regular.filter { it.ttl >= after.ttl }.all {
                    (it.avgMs ?: 0.0) >= beforeAvg + 20.0
                }) {
                findings += Finding(FindingKind.LATENCY, Severity.INFO, "Persistent RTT increase",
                    "Higher round-trip times appear from around TTL ${after.ttl} through the destination. Distance, routing and queueing can all cause this; the increase alone does not prove congestion.", after.ttl)
                break
            }
        }
    }

    private fun addRecentObservation(destination: HopSnapshot, findings: MutableList<Finding>) {
        val recentN = destination.recentFinalized ?: return
        val recentLoss = destination.recentLossPercent ?: return
        val totalLoss = destination.lossPercent ?: return
        if (recentN < MIN_SAMPLES || destination.finalized <= HopAccumulator.RECENT_WINDOW) return
        if (recentLoss >= totalLoss + 5.0 && (destination.recentTimeouts ?: 0) >= 3) {
            findings += Finding(FindingKind.DESTINATION_LOSS, Severity.WARNING, "More recent responses are missing",
                "The recent window contains ${destination.recentTimeouts} timeouts in $recentN completed attempts (${percent(recentLoss)}), compared with ${percent(totalLoss)} across the session. The recent window can overlap the session total.", destination.ttl)
        } else if (recentLoss == 0.0 && destination.timeouts > 0) {
            findings += Finding(FindingKind.HEALTHY, Severity.INFO, "Recent window has no timeouts",
                "The most recent $recentN completed attempts received responses, although the full session includes earlier timeouts. Earlier measurements remain in the report.", destination.ttl)
        }
    }

    private fun decimal(value: Double): String = String.format(Locale.ROOT, "%.1f", value)
    private fun percent(value: Double?): String = value?.let { decimal(it) + "%" } ?: "unknown"
}
