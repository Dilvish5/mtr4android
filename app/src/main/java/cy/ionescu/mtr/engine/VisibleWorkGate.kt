// SPDX-License-Identifier: MIT
package cy.ionescu.mtr.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.supervisorScope

/** Confined to the main thread. A pause cancels the entire in-flight epoch, not just its timer. */
internal class VisibleWorkGate {
    private val visible = MutableStateFlow(false)
    private var work: Job? = null
    private var generation = 0L
    val isVisible: Boolean get() = visible.value

    fun show() { visible.value = true }

    fun hide(cancelNative: () -> Unit) {
        generation++
        visible.value = false
        // Cancel sockets before cancelling coroutines so blocking JNI calls wake up.
        try { cancelNative() } finally { work?.cancel() }
    }

    /** Null means the visibility epoch was interrupted. Parent cancellation still propagates. */
    suspend fun <T : Any> runWhenVisible(block: suspend CoroutineScope.() -> T): T? {
        visible.first { it }
        return supervisorScope {
            if (!visible.value) return@supervisorScope null
            val epoch = generation
            val attempt = async(start = CoroutineStart.LAZY, block = block)
            work = attempt
            try {
                attempt.start()
                attempt.await()
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                if (epoch == generation) throw e
                null
            } finally {
                work = null
            }
        }
    }
}

/** Counts foreground measurement time only; monotonic clock is injected for tests. */
internal class ActiveTime(private val now: () -> Long) {
    private var total = 0L
    private var started: Long? = null
    fun reset() { total = 0L; started = null }
    fun resume() { if (started == null) started = now() }
    fun pause() { started?.let { total += (now() - it).coerceAtLeast(0) }; started = null }
    fun elapsed(): Long = total + (started?.let { (now() - it).coerceAtLeast(0) } ?: 0L)
}
