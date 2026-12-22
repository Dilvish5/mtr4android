// SPDX-License-Identifier: MIT
package cy.ionescu.mtr.engine

import android.net.DnsResolver
import android.net.InetAddresses
import android.net.Network
import android.os.CancellationSignal
import java.net.IDN
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import cy.ionescu.mtr.domain.IpFamily

internal object AndroidDns {
    private val direct = Executor { it.run() }

    suspend fun resolve(network: Network?, input: String, family: IpFamily): InetAddress {
        val host = input.trim().removeSurrounding("[", "]")
        if (InetAddresses.isNumericAddress(host)) {
            val address = InetAddresses.parseNumericAddress(host)
            require(family != IpFamily.IPV4 || address is Inet4Address) { "The address is IPv6; choose IPv6 or Auto." }
            require(family != IpFamily.IPV6 || address is Inet6Address) { "The address is IPv4; choose IPv4 or Auto." }
            require(!address.isMulticastAddress && !address.isAnyLocalAddress) { "Choose a unicast destination address." }
            return address
        }
        if (network == null) throw UnknownHostException("No active network is available for DNS.")
        val ascii = IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES)
        val addresses = withTimeoutOrNull(12_000) {
            suspendCancellableCoroutine<List<InetAddress>> { cont ->
                val cancel = CancellationSignal()
                cont.invokeOnCancellation { cancel.cancel() }
                val callback = object : DnsResolver.Callback<List<InetAddress>> {
                    override fun onAnswer(answer: List<InetAddress>, rcode: Int) {
                        if (cont.isActive) {
                            if (rcode == 0 && answer.isNotEmpty()) cont.resume(answer)
                            else cont.resumeWithException(UnknownHostException("DNS returned no usable address (rcode $rcode)."))
                        }
                    }
                    override fun onError(error: DnsResolver.DnsException) {
                        if (cont.isActive) cont.resumeWithException(UnknownHostException("DNS lookup failed (code ${error.code})."))
                    }
                }
                try {
                    if (family == IpFamily.AUTO) DnsResolver.getInstance().query(network, ascii, DnsResolver.FLAG_EMPTY, direct, cancel, callback)
                    else DnsResolver.getInstance().query(network, ascii,
                        if (family == IpFamily.IPV4) DnsResolver.TYPE_A else DnsResolver.TYPE_AAAA,
                        DnsResolver.FLAG_EMPTY, direct, cancel, callback)
                } catch (e: Exception) { if (cont.isActive) cont.resumeWithException(e) }
            }
        } ?: throw UnknownHostException("DNS lookup timed out.")
        return addresses.firstOrNull {
            !it.isAnyLocalAddress && !it.isMulticastAddress &&
                (family == IpFamily.AUTO || family == IpFamily.IPV4 && it is Inet4Address || family == IpFamily.IPV6 && it is Inet6Address)
        } ?: throw UnknownHostException("No ${family.name.lowercase()} address is available for this target.")
    }

    suspend fun reverse(network: Network?, numeric: String): String? {
        val address = runCatching { InetAddresses.parseNumericAddress(numeric.substringBefore('%')) }.getOrNull() ?: return null
        val query = if (address is Inet4Address) address.address.reversed().joinToString(".") { (it.toInt() and 255).toString() } + ".in-addr.arpa"
        else address.address.joinToString("") { "%02x".format(it.toInt() and 255) }.reversed().toList().joinToString(".") + ".ip6.arpa"
        return withTimeout(2_500) {
            suspendCancellableCoroutine { cont ->
                val cancel = CancellationSignal()
                cont.invokeOnCancellation { cancel.cancel() }
                val callback = object : DnsResolver.Callback<ByteArray> {
                    override fun onAnswer(answer: ByteArray, rcode: Int) {
                        if (cont.isActive) cont.resume(if (rcode == 0) DnsPacket.ptrName(answer, query) else null)
                    }
                    override fun onError(error: DnsResolver.DnsException) { if (cont.isActive) cont.resume(null) }
                }
                try { DnsResolver.getInstance().rawQuery(network, DnsPacket.ptrQuery(query), DnsResolver.FLAG_EMPTY, direct, cancel, callback) }
                catch (_: Exception) { if (cont.isActive) cont.resume(null) }
            }
        }
    }
}
