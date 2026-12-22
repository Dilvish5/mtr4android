// SPDX-License-Identifier: MIT
// Copyright (c) 2026 MTR - Multi Trace Route contributors
package cy.ionescu.mtr.domain

import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Plain UTF-8 text. No ANSI escapes, tabs, hidden control characters, or shortened IPs. */
object TextReport {
    fun render(
        snapshot: TraceSnapshot,
        diagnosis: Diagnosis = Analyzer.analyze(snapshot),
        appVersion: String = "0.2.2",
    ): String = buildString {
        appendLine("MTR - Multi Trace Route")
        appendLine("Report format: 1 | App version: ${line(appVersion)}")
        appendLine()
        field("Target", snapshot.config.host)
        field("Address", snapshot.resolvedAddress.ifBlank { "Unresolved" })
        field("IP family", when (snapshot.ipVersion) { 4 -> "IPv4"; 6 -> "IPv6"; else -> "Not selected" })
        val tcp = snapshot.config.protocol == ProbeProtocol.TCP
        field("Protocol", when {
            snapshot.config.protocol == ProbeProtocol.ICMP && snapshot.ipVersion == 6 -> "ICMPv6"
            tcp -> "TCP connect attempts"
            else -> snapshot.config.protocol.name
        })
        if (snapshot.config.protocol != ProbeProtocol.ICMP) field("Destination port", snapshot.config.port.toString())
        if (snapshot.config.protocol == ProbeProtocol.UDP)
            field("UDP source", if (snapshot.config.stableUdp) "Fixed port, sequential" else "Per-probe socket")
        field("Route segment", snapshot.segment.toString())
        snapshot.priorSegments.forEach { appendWrapped(it) }
        snapshot.tcpCheck?.let { c ->
            field("TCP direct check", "TTL 255, entire session, independent of route")
            appendLine("  Open ${(c.destinationReplies ?: 0) - c.refused}, refused ${c.refused}, timeouts ${c.timeouts}, local errors ${c.localErrors}")
            appendLine("  Unreachable ${c.unreachable}, attempts with retries ${c.retried}, avg ${metric(c.avgMs)} ms")
        }
        field("Network", snapshot.networkLabel.ifBlank { "Not recorded" })
        field("Started (UTC)", if (snapshot.startedAtEpochMs > 0) {
            DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(snapshot.startedAtEpochMs))
        } else "Not started")
        field("Active elapsed", "${number(snapshot.elapsedMs.coerceAtLeast(0) / 1000.0)} seconds")
        field("Visibility pauses", snapshot.pauseCount.toString())
        if (snapshot.pauseCount > 0 && snapshot.config.stableUdp) field("UDP flow", "Source port can change after a pause")
        field("Completed rounds", snapshot.completedRounds.toString())
        field("Requested rounds", snapshot.config.rounds.takeIf { it > 0 }?.toString() ?: "Continuous")
        field("Round interval", "${snapshot.config.intervalMs} ms (minimum; pacing and timeouts may extend rounds)")
        field("Probe timeout", "${snapshot.config.timeoutMs} ms")
        field("Maximum hops", snapshot.config.maxHops.toString())
        field("Status", phase(snapshot.phase))
        field("Destination TTL", snapshot.destinationTtl?.toString() ?: "Not confirmed")
        snapshot.message?.takeIf { it.isNotBlank() }?.let { field("Session note", it) }
        appendLine()

        if (snapshot.hops.isEmpty()) {
            appendLine("No completed measurement attempts are available.")
        } else {
            appendLine(if (tcp) "HOP  NoResp%  Attempts  Reply    Last     Avg    Best   Worst   StDev"
                else "HOP    Loss%      Sent  Reply    Last     Avg    Best   Worst   StDev")
            for (hop in snapshot.hops.sortedBy { it.ttl }) {
                appendLine(String.format(Locale.ROOT, "%3d %8s %9d %6d %7s %7s %7s %7s %7s",
                    hop.ttl, hop.lossPercent?.let(::number) ?: "--", hop.sent, hop.received,
                    metric(hop.lastMs), metric(hop.avgMs), metric(hop.bestMs), metric(hop.worstMs), metric(hop.stdevMs)))
                val addresses = hop.addresses.distinct()
                if (addresses.isEmpty()) appendLine("     No responding address")
                else addresses.forEach { appendLine("     ${line(it, 512)}") }
                appendLine("     P50/P95/P99 (ms): ${metric(hop.p50)} / ${metric(hop.p95)} / ${metric(hop.p99)}")
                appendLine("     Jitter (ms): ${metric(hop.jitter)}   Longest timeout streak: ${hop.longestBurst}")
                if (hop.addressesTruncated) appendLine("     Additional responders observed; address list is capped.")
                hop.hostname?.takeIf { it.isNotBlank() }?.let { appendLine("     Hostname: ${line(it, 512)}") }
                if (hop.reachedDestination) appendLine("     Endpoint replies: ${hop.destinationReplies ?: hop.received}")
                if ((hop.hopReplies ?: 0) > 0 && hop.reachedDestination) appendLine("     Also received intermediate-hop replies: ${hop.hopReplies}")
                if (hop.refused > 0) appendLine("     TCP refusals: ${hop.refused} (responses, not timeouts)")
                if (hop.unreachable > 0) appendLine("     ICMP unreachable responses: ${hop.unreachable}")
                if (hop.localErrors > 0) appendLine("     Local errors excluded: ${hop.localErrors}")
                if (hop.cancelled > 0) appendLine("     Cancelled attempts excluded: ${hop.cancelled}")
                if (tcp) appendLine("     TCP retries reported: ${hop.retransmissions}; counter available for ${hop.retransmissionObservations} attempts")
                if ((hop.recentFinalized ?: 0) > 0 && hop.finalized > HopAccumulator.RECENT_WINDOW) {
                    appendLine("     Recent window: ${hop.recentTimeouts} timeouts / ${hop.recentFinalized} completed attempts (${hop.recentLossPercent?.let(::number) ?: "--"}%)")
                }
                hop.lastDetail.takeIf { it.isNotBlank() }?.let { appendLine("     Last note: ${line(it, 1024)}") }
                val labels = diagnosis.findings.filter { it.hop == hop.ttl }.map { line(it.title) }.distinct()
                labels.forEach { appendLine("     Note: $it") }
                appendLine()
            }
        }

        appendLine("INTERPRETATION")
        appendLine(line(diagnosis.title))
        appendWrapped(diagnosis.summary)
        if (diagnosis.preliminary) appendLine("Preliminary: small sample. More rounds improve confidence.")
        for (finding in diagnosis.findings.filter { it.kind != FindingKind.HEALTHY }) {
            appendLine()
            appendLine("${finding.hop?.let { "Hop $it: " } ?: ""}${line(finding.title)}")
            appendWrapped(finding.explanation)
        }

        appendLine()
        appendLine("MEASUREMENT NOTES")
        appendLine("Times are in milliseconds. Statistics use valid response times only.")
        appendLine("Percentiles and mean absolute RTT change use the recent 50-attempt window.")
        if (tcp) {
            appendLine("NoResp% = completed connection attempts without a response before timeout.")
            appendLine("Attempts are not TCP packets. Kernel SYN retries may mask single-packet loss.")
            appendLine("Times cover connection attempts, not guaranteed first-SYN round-trip times.")
            appendLine("A refusal is a response from the endpoint or a responding firewall.")
        } else {
            appendLine("Loss% = completed probes without a valid response before the timeout.")
        }
        appendLine("Sent/Attempts counts finalized measured attempts, excluding local errors")
        appendLine("and cancellations. Pending attempts and discovery probes are excluded.")
        appendLine("Only complete measurement rounds are summarized. An interrupted partial")
        appendLine("round is excluded, including probes that completed earlier in that round.")
        appendLine("Intermediate-hop response loss does not prove forwarding loss.")
        appendLine("Return paths, filtering, response limits and ECMP can affect results.")
        if (snapshot.config.protocol == ProbeProtocol.UDP) {
            appendLine("A UDP service may ignore the probe payload; no final reply is inconclusive.")
            appendLine("Sending UDP to a service port does not implement that service's protocol.")
        }
        appendLine("Responder addresses are aggregated by TTL, not a guaranteed single path.")
        appendLine("Analysis is performed locally using explainable heuristic rules.")
        appendLine("This report is shared only when the user chooses to export it.")
    }

    private fun StringBuilder.field(name: String, value: String) {
        appendLine("${name.padEnd(18)} ${line(value, 1024)}")
    }

    private fun StringBuilder.appendWrapped(value: String) {
        var current = ""
        for (word in line(value, 8192).split(' ').filter { it.isNotEmpty() }) {
            if (current.isNotEmpty() && current.length + word.length + 1 > 78) {
                appendLine(current)
                current = word
            } else current = if (current.isEmpty()) word else "$current $word"
        }
        if (current.isNotEmpty()) appendLine(current)
    }

    private fun line(value: String, limit: Int = 512): String {
        val safe = buildString {
            for (char in value.take(limit)) {
                val type = Character.getType(char)
                append(if (char.isISOControl() || type == Character.FORMAT.toInt() ||
                    type == Character.LINE_SEPARATOR.toInt() || type == Character.PARAGRAPH_SEPARATOR.toInt()) ' ' else char)
            }
        }.trim()
        return if (value.length > limit) "$safe [truncated]" else safe
    }

    private fun metric(value: Double?): String = value?.takeIf { it.isFinite() && it >= 0.0 }?.let(::number) ?: "--"
    private fun number(value: Double): String = String.format(Locale.ROOT, "%.1f", value)
    private fun phase(value: TracePhase): String = when (value) {
        TracePhase.IDLE -> "Not started"
        TracePhase.RESOLVING -> "Resolving target (snapshot)"
        TracePhase.DISCOVERING -> "Discovering route (snapshot)"
        TracePhase.PAUSED -> "Paused; unfinished rounds excluded"
        TracePhase.RUNNING -> "Running snapshot; pending attempts excluded"
        TracePhase.COMPLETED -> "Completed"
        TracePhase.STOPPED -> "Stopped; see session note for the reason"
        TracePhase.ERROR -> "Interrupted by error"
        TracePhase.NETWORK_CHANGED -> "Interrupted by network change"
    }
}
