// SPDX-License-Identifier: MIT
package cy.ionescu.mtr.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class VisibleWorkGateTest {
    @Test fun noWorkUntilVisible_pauseDrainsBeforeResume_andExcludesPartialWork() = runBlocking {
        withTimeout(3000) {
            val gate = VisibleWorkGate()
            val began = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()
            val allowDrain = CompletableDeferred<Unit>()
            var attempts = 0
            var committed = 0
            var nativeCancelled = 0
            val session = launch {
                repeat(2) {
                    var value: Int? = null
                    while (value == null) {
                        value = gate.runWhenVisible {
                            attempts++
                            if (attempts == 2) {
                                began.complete(Unit)
                                try { awaitCancellation() } finally {
                                    cancelled.complete(Unit)
                                    withContext(NonCancellable) { allowDrain.await() }
                                }
                            }
                            1
                        }
                    }
                    committed += checkNotNull(value)
                }
            }
            yield()
            assertEquals(0, attempts)
            gate.show()
            began.await()
            assertEquals(1, committed)
            gate.hide { nativeCancelled++ }
            cancelled.await()
            gate.show() // resume even while the old native epoch is draining
            yield()
            assertEquals(2, attempts)
            allowDrain.complete(Unit)
            session.join()
            assertEquals(3, attempts)
            assertEquals(2, committed)
            assertEquals(1, nativeCancelled)
        }
    }

    @Test fun stopWhileHiddenNeverRestarts() = runBlocking {
        val gate = VisibleWorkGate()
        var attempts = 0
        val session = launch { gate.runWhenVisible { ++attempts } }
        yield()
        session.cancelAndJoin()
        gate.show()
        yield()
        assertEquals(0, attempts)
    }

    @Test fun cancellationNotCausedByVisibilityPropagates() = runBlocking {
        val gate = VisibleWorkGate()
        gate.show()
        try {
            gate.runWhenVisible<Int> { throw CancellationException("not a pause") }
            fail("Expected cancellation")
        } catch (_: CancellationException) {}
    }

    @Test fun activeClockExcludesHiddenTimeAndResetsBetweenTests() {
        var time = 100L
        val clock = ActiveTime { time }
        clock.resume()
        time += 50
        clock.resume()
        time += 50
        clock.pause()
        time += 5000
        assertEquals(100L, clock.elapsed())
        clock.pause()
        clock.resume()
        time += 70
        assertEquals(170L, clock.elapsed())
        clock.reset()
        assertEquals(0L, clock.elapsed())
    }
}
