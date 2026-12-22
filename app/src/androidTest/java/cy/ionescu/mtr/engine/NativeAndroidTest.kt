// SPDX-License-Identifier: MIT
package cy.ionescu.mtr.engine

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import cy.ionescu.mtr.domain.ProbeStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Real sockets in the app UID on Android, never shell/root probes. All traffic is loopback. */
@RunWith(AndroidJUnit4::class)
class NativeAndroidTest {
    private fun probe(address: String, family: Int, protocol: Int, port: Int, timeout: Int = 1000) =
        NativeBridge.nativeCreate(0).let { handle ->
            assertTrue(handle != 0L)
            try { NativeBridge.decode(1, NativeBridge.nativeProbe(handle, address, 0, family, protocol, port, 1, timeout, 91)) }
            finally { NativeBridge.nativeDestroy(handle) }
        }

    @Test fun icmp4RunsWithoutRoot() { icmpEcho("127.0.0.1", 4) }
    @Test fun icmp6RunsWithoutRoot() { icmpEcho("::1", 6) }
    private fun icmpEcho(address: String, family: Int) {
        val result = probe(address, family, 1, 0)
        assertEquals(result.detail, ProbeStatus.DESTINATION, result.status)
        assertEquals(address, result.address)
    }

    @Test fun tcp4Open() { tcpOpen("127.0.0.1", 4) }
    @Test fun tcp6Open() { tcpOpen("::1", 6) }
    private fun tcpOpen(address: String, family: Int) {
        ServerSocket(0, 5, InetAddress.getByName(address)).use { server ->
            val result = probe(address, family, 3, server.localPort)
            assertEquals(ProbeStatus.DESTINATION, result.status)
            assertEquals(address, result.address)
            assertTrue(result.rttMs >= 0)
            assertTrue(result.retransmissionsKnown)
        }
    }

    @Test fun tcp4RefusedIsAResponse() { tcpRefused("127.0.0.1", 4) }
    @Test fun tcp6RefusedIsAResponse() { tcpRefused("::1", 6) }
    private fun tcpRefused(address: String, family: Int) {
        val port = ServerSocket(0, 1, InetAddress.getByName(address)).use { it.localPort }
        val result = probe(address, family, 3, port)
        assertEquals(ProbeStatus.REFUSED, result.status)
        assertEquals(address, result.address)
    }

    @Test fun udp4ClosedConfirmsDestination() { udpClosed("127.0.0.1", 4) }
    @Test fun udp6ClosedConfirmsDestination() { udpClosed("::1", 6) }
    private fun udpClosed(address: String, family: Int) {
        val port = DatagramSocket(0, InetAddress.getByName(address)).use { it.localPort }
        val result = probe(address, family, 2, port)
        assertEquals(result.detail, ProbeStatus.DESTINATION, result.status)
        assertEquals(address, result.address)
        assertEquals(if (family == 4) 3 else 1, result.icmpType)
        assertEquals(if (family == 4) 3 else 4, result.icmpCode)
    }

    @Test fun fixedUdpUsesSamePortAcrossHops() {
        for (family in listOf(4, 6)) {
            val address = if (family == 4) "127.0.0.1" else "::1"
            DatagramSocket(0, InetAddress.getByName(address)).use { socket ->
                socket.soTimeout = 2000
                val handle = NativeBridge.nativeCreate(0)
                try {
                    val ports = (1..2).map { ttl ->
                        val result = NativeBridge.decode(ttl, NativeBridge.nativeProbe(handle, address, 0,
                            family, 4, socket.localPort, ttl, 500, ttl))
                        assertEquals(ProbeStatus.TIMEOUT, result.status)
                        java.net.DatagramPacket(ByteArray(256), 256).also { socket.receive(it) }.port
                    }
                    assertEquals(ports.first(), ports.last())
                } finally { NativeBridge.nativeDestroy(handle) }
            }
        }
    }

    @Test fun udp4SilentPortIsTimeout() { udpSilent("127.0.0.1", 4) }
    @Test fun udp6SilentPortIsTimeout() { udpSilent("::1", 6) }
    private fun udpSilent(address: String, family: Int) {
        DatagramSocket(0, InetAddress.getByName(address)).use { socket ->
            assertEquals(ProbeStatus.TIMEOUT, probe(address, family, 2, socket.localPort, 500).status)
        }
    }
}
