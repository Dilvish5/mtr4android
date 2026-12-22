// SPDX-License-Identifier: MIT
// Copyright (c) 2026 MTR - Multi Trace Route contributors
package cy.ionescu.mtr.domain

import java.net.IDN

/** Pure parsing only: validation must not cause a DNS query or unexpectedly block the UI. */
object TargetValidator {
    fun validate(config: TraceConfig): String? {
        val host = config.host
        if (host.isEmpty()) return "Enter a hostname or IP address."
        if (host.length > 320) return "The hostname or IP address is too long."
        if (host.any { it.isWhitespace() || it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }) {
            return "Enter a hostname or IP address without spaces or control characters."
        }
        if (host.contains("://") || host.any { it in "/\\?#@" }) {
            return "Enter only a hostname or IP address, without a URL, path, or CIDR suffix."
        }
        val address = when {
            host.startsWith('[') && host.endsWith(']') -> host.substring(1, host.length - 1)
            '[' in host || ']' in host -> return "Use a plain IPv6 address or a matching pair of brackets. Set the port separately."
            else -> host
        }
        if (':' in address) {
            if (!validIpv6(address)) return "Enter a valid IPv6 address. Set the port in the separate Port field."
            if (config.family == IpFamily.IPV4) return "This is an IPv6 address. Select IPv6 or Auto."
        } else {
            if ('%' in address || address.isEmpty()) return "Enter a valid hostname or IP address."
            if (address.all { it.isDigit() || it == '.' }) {
                if (!validIpv4(address)) return "Enter a complete IPv4 address, such as 192.0.2.1."
                if (config.family == IpFamily.IPV6) return "This is an IPv4 address. Select IPv4 or Auto."
            } else if (!validHostname(address)) {
                return "Enter a valid hostname or IP address."
            }
            if (host.startsWith('[')) return "Brackets are only supported around IPv6 addresses."
        }
        if (config.protocol != ProbeProtocol.ICMP && config.port !in 1..65535) return "Port must be between 1 and 65535."
        if (config.rounds !in 0..10000) return "Rounds must be 1–10000, or 0 for a continuous test."
        if (config.maxHops !in 1..64) return "Maximum hops must be between 1 and 64."
        if (config.intervalMs !in 250..10000) return "Round interval must be between 250 and 10000 ms."
        if (config.timeoutMs !in 500..5000) return "Probe timeout must be between 500 and 5000 ms."
        return null
    }

    private fun validHostname(host: String): Boolean {
        val name = host.removeSuffix(".")
        if (name.isEmpty()) return false
        val ascii = try { IDN.toASCII(name, IDN.USE_STD3_ASCII_RULES) } catch (_: IllegalArgumentException) { return false }
        if (ascii.length > 253) return false
        return ascii.split('.').all { label ->
            label.length in 1..63 && label.first() != '-' && label.last() != '-' &&
                label.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' }
        }
    }

    private fun validIpv4(address: String): Boolean {
        val parts = address.split('.')
        return parts.size == 4 && parts.all { part ->
            part.isNotEmpty() && part.length <= 3 && part.all { it in '0'..'9' } &&
                (part.length == 1 || part.first() != '0') && (part.toIntOrNull() ?: 256) <= 255
        }
    }

    private fun validIpv6(scoped: String): Boolean {
        val split = scoped.split('%')
        if (split.size > 2) return false
        if (split.size == 2) {
            val zone = split[1]
            if (zone.isEmpty() || zone.length > 64 || !zone.all { it.isLetterOrDigit() && it.code < 128 || it in "_.-" }) return false
            if (zone.all { it.isDigit() } && (zone.toLongOrNull() ?: 0) !in 1..Int.MAX_VALUE.toLong()) return false
        }
        val address = split[0]
        if (address.isEmpty() || address.length > 45 || address.count { it == ':' } < 2) return false
        val compression = address.indexOf("::")
        if (compression >= 0 && address.indexOf("::", compression + 2) >= 0) return false
        if (":::" in address) return false
        if (compression < 0 && (address.startsWith(':') || address.endsWith(':'))) return false
        val groups = address.split(':').filter { it.isNotEmpty() }
        var units = 0
        for ((index, group) in groups.withIndex()) {
            if ('.' in group) {
                // Embedded IPv4 is permitted only in the final 32 bits, never before ::.
                if (index != groups.lastIndex || !address.endsWith(group) || !validIpv4(group)) return false
                units += 2
            } else {
                if (group.length !in 1..4 || !group.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return false
                units++
            }
        }
        return if (compression >= 0) units < 8 else units == 8
    }
}
