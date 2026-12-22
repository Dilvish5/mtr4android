// SPDX-License-Identifier: MIT
package cy.ionescu.mtr.engine

import cy.ionescu.mtr.domain.IpFamily
import cy.ionescu.mtr.domain.ProbeProtocol
import cy.ionescu.mtr.domain.TraceConfig
import org.json.JSONObject

object ConfigCodec {
    fun encode(config: TraceConfig): String = JSONObject().apply {
        put("host", config.host); put("family", config.family.name); put("protocol", config.protocol.name)
        put("port", config.port); put("rounds", config.rounds); put("maxHops", config.maxHops)
        put("intervalMs", config.intervalMs); put("timeoutMs", config.timeoutMs); put("resolveNames", config.resolveNames); put("stableUdp", config.stableUdp); put("keepScreenOn", config.keepScreenOn)
    }.toString()
    fun decode(value: String): TraceConfig = JSONObject(value).let {
        TraceConfig(it.getString("host"), IpFamily.valueOf(it.getString("family")),
            ProbeProtocol.valueOf(it.getString("protocol")), it.getInt("port"), it.getInt("rounds"),
            it.getInt("maxHops"), it.getInt("intervalMs"), it.getInt("timeoutMs"), it.optBoolean("resolveNames"), it.optBoolean("stableUdp"), it.optBoolean("keepScreenOn", true))
    }
}
