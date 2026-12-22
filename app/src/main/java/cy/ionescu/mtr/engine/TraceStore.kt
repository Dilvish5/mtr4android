// SPDX-License-Identifier: MIT
package cy.ionescu.mtr.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import cy.ionescu.mtr.domain.TraceSnapshot

/** Process-local observation only. No scheduled task, account or network backend. */
object TraceStore {
    private val mutable = MutableStateFlow(TraceSnapshot())
    val snapshot = mutable.asStateFlow()
    internal fun publish(value: TraceSnapshot) { mutable.value = value }
}
