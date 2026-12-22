// SPDX-License-Identifier: MIT
package cy.ionescu.mtr.engine

import android.content.Context
import android.net.wifi.WifiManager

/**
 * Asks Android to keep Wi-Fi out of power save while probes are being timed. Otherwise an
 * idle phone lets the access point buffer replies, which adds delay to every hop. It has no
 * effect on other transports, and the device or access point may still ignore the request.
 */
class WifiLatencyLock(context: Context) {
    private val lock = runCatching {
        context.applicationContext.getSystemService(WifiManager::class.java)
            ?.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "mtr:trace")
            ?.apply { setReferenceCounted(false) }
    }.getOrNull()

    fun acquire() { runCatching { lock?.acquire() } }
    fun release() { runCatching { lock?.let { if (it.isHeld) it.release() } } }
}
