// SPDX-License-Identifier: MIT
// Copyright (c) 2026 MTR - Multi Trace Route contributors
package cy.ionescu.mtr.domain

import org.junit.Assert.*
import org.junit.Test

class TargetValidatorTest {
    @Test fun acceptsHostnamesAndFullLiteralAddressFormsWithoutResolvingThem() {
        for (target in listOf("example.net", "example.net.", "router", "localhost", "bücher.example",
            "192.0.2.1", "255.255.255.255", "2001:db8::1", "::1", "::", "[2001:db8::1]",
            "fe80::1%wlan0", "[fe80::1%3]", "::ffff:192.0.2.1", "1:2:3:4:5:6:7:8")) {
            assertNull(target, TargetValidator.validate(TraceConfig(target)))
        }
    }

    @Test fun rejectsUrlsAndAmbiguousOrMalformedAddresses() {
        for (target in listOf("", "https://example.net", "example.net/path", "example.net:443", "example.net/24",
            "a@b.example", " example.net", "example.net\n", "example.net\u202E", "192.0.2", "127.1", "12345",
            "192.0.2.256", "192.00.2.1", "[192.0.2.1]", "foo..example", "-foo.example", "foo-.example",
            "2001:::1", "1:2:3:4:5:6:7", "1:2:3:4:5:6:7:8:9", "1:2:3:4:5:6:7::8", "2001::db8::1",
            "::ffff:192.0.2.999", "::192.0.2.1:1", "fe80::1%", "fe80::1%0", "[::1]:443")) {
            assertNotNull(target, TargetValidator.validate(TraceConfig(target)))
        }
    }

    @Test fun literalFamilyMismatchIsActionable() {
        assertNotNull(TargetValidator.validate(TraceConfig("192.0.2.1", family = IpFamily.IPV6)))
        assertNotNull(TargetValidator.validate(TraceConfig("2001:db8::1", family = IpFamily.IPV4)))
    }

    @Test fun boundsMatchTheNativeEngineAndDoNotRestrictUnusedIcmpPort() {
        val base = TraceConfig("example.net")
        assertNull(TargetValidator.validate(base.copy(port = 0)))
        assertNotNull(TargetValidator.validate(base.copy(protocol = ProbeProtocol.TCP, port = 0)))
        assertNotNull(TargetValidator.validate(base.copy(protocol = ProbeProtocol.UDP, port = 65536)))
        assertNull(TargetValidator.validate(base.copy(rounds = 0)))
        assertNotNull(TargetValidator.validate(base.copy(rounds = -1)))
        assertNotNull(TargetValidator.validate(base.copy(maxHops = 65)))
        assertNotNull(TargetValidator.validate(base.copy(intervalMs = 249)))
        assertNotNull(TargetValidator.validate(base.copy(timeoutMs = 499)))
        assertNotNull(TargetValidator.validate(base.copy(timeoutMs = 5001)))
    }

    @Test fun longLabelsAndUnbalancedBracketsAreRejected() {
        assertNotNull(TargetValidator.validate(TraceConfig("${"x".repeat(64)}.example")))
        assertNotNull(TargetValidator.validate(TraceConfig("[::1")))
        assertNotNull(TargetValidator.validate(TraceConfig("::1]")))
    }
}
