// SPDX-License-Identifier: MIT
package cy.ionescu.mtr.engine

import cy.ionescu.mtr.domain.ProbeResult
import cy.ionescu.mtr.domain.ProbeStatus
import org.json.JSONObject

/** Narrow JNI boundary. Native code accepts numeric IPs; Android handles DNS. */
object NativeBridge {
    init { System.loadLibrary("mtrengine") }
    external fun nativeCreate(networkHandle: Long): Long
    external fun nativeProbe(handle: Long, address: String, scopeId: Int, family: Int, protocol: Int,
                             port: Int, ttl: Int, timeoutMs: Int, sequence: Int): String
    external fun nativeCancel(handle: Long)
    external fun nativeDestroy(handle: Long)

    fun decode(ttl: Int, json: String): ProbeResult {
        val o = JSONObject(json)
        return ProbeResult(ttl, ProbeStatus.valueOf(o.getString("status")),
            o.optString("address"), o.optDouble("rttMs", -1.0), o.optInt("errno"),
            o.optInt("icmpType", -1), o.optInt("icmpCode", -1),
            o.optInt("retransmissions"), o.optBoolean("retransmissionsKnown"), o.optString("detail"))
    }
}
