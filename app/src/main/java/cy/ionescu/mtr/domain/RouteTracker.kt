// SPDX-License-Identifier: MIT
package cy.ionescu.mtr.domain

/** One anomalous reply cannot move a confirmed boundary. Timeouts alone never move it. */
class RouteTracker(private val maximum: Int, initial: Int?) {
    var destination = initial
        private set
    private var candidate: Int? = null
    private var votes = 0
    var investigating = false
        private set
    val limit get() = if (investigating) maximum else destination ?: maximum
    enum class Decision { RECORD, EXCLUDE, NEW_SEGMENT }

    fun observe(results: List<ProbeResult>): Decision {
        val first = results.filter { it.status == ProbeStatus.DESTINATION || it.status == ProbeStatus.REFUSED }.minOfOrNull { it.ttl }
        val old = destination
        if (old == null) {
            destination = first
            return Decision.RECORD
        }
        val beyond = results.any { it.ttl == old && it.status == ProbeStatus.HOP }
        if (first == old || (first == null && !beyond && !investigating)) {
            candidate = null
            votes = 0
            investigating = false
            return Decision.RECORD
        }
        investigating = true
        // Discard ambiguous rounds. A repeated intermediate response at the
        // old endpoint reopens discovery even if the new endpoint is silent.
        if (first == null && !beyond) return Decision.RECORD
        votes = if (first == candidate) votes + 1 else 1
        candidate = first
        if (votes < 2) return Decision.EXCLUDE
        destination = first
        investigating = false
        candidate = null
        votes = 0
        return Decision.NEW_SEGMENT
    }
}
