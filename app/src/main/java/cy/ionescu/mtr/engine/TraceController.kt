// SPDX-License-Identifier: MIT
package cy.ionescu.mtr.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import java.net.Inet6Address
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.Deferred
import cy.ionescu.mtr.domain.ProbeProtocol
import cy.ionescu.mtr.domain.RouteTracker
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import cy.ionescu.mtr.domain.HopAccumulator
import cy.ionescu.mtr.domain.HopSnapshot
import cy.ionescu.mtr.domain.ProbeResult
import cy.ionescu.mtr.domain.ProbeStatus
import cy.ionescu.mtr.domain.TargetValidator
import cy.ionescu.mtr.domain.TraceConfig
import cy.ionescu.mtr.domain.TracePhase
import cy.ionescu.mtr.domain.TraceSnapshot

/** Process-local, main-thread controller. Never works without a resumed activity. */
object TraceController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val io = Dispatchers.IO.limitedParallelism(32)
    private val gate = VisibleWorkGate()
    private val elapsed = ActiveTime(SystemClock::elapsedRealtime)
    private var resumedOwner: Any? = null
    private var job: Job? = null
    private var nativeHandle = 0L
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var interruption: String? = null
    private var interruptedByNetwork = false
    private var sessionGeneration = 0L
    private var pauseCount = 0
    private lateinit var connectivity: ConnectivityManager
    private var wifiLock: WifiLatencyLock? = null

    fun onResumed(owner: Any) {
        resumedOwner = owner
        if (job != null) { elapsed.resume(); wifiLock?.acquire() }
        gate.show()
    }

    fun onPaused(owner: Any) {
        if (resumedOwner !== owner) return
        resumedOwner = null
        elapsed.pause()
        wifiLock?.release()
        if (job != null && TraceStore.snapshot.value.phase.isActive) pauseCount++
        gate.hide(::cancelNative)
        val state = TraceStore.snapshot.value
        if (job != null && state.phase.isActive) {
            TraceStore.publish(state.copy(phase = TracePhase.PAUSED, elapsedMs = elapsed.elapsed(), pauseCount = pauseCount,
                message = "Paused while the app is not visible. Unfinished rounds are excluded."))
        }
    }

    fun onFinished() {
        // An old activity must not stop a replacement activity's session.
        if (resumedOwner == null) stop()
    }

    fun start(context: Context, config: TraceConfig) {
        if (!gate.isVisible || job != null) return
        val invalid = TargetValidator.validate(config)
        if (invalid != null) {
            TraceStore.publish(TraceSnapshot(config = config, phase = TracePhase.ERROR, message = invalid))
            return
        }
        connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)
        interruption = null; interruptedByNetwork = false; sessionGeneration++
        pauseCount = 0
        elapsed.reset(); elapsed.resume()
        wifiLock = WifiLatencyLock(context).also { it.acquire() }
        job = scope.launch(start = CoroutineStart.LAZY) { runSession(config) }
        job?.start()
    }

    fun stop() {
        if (job == null) return
        interruption = "Stopped by you. Unfinished rounds are excluded from loss."
        cancelSession()
    }

    private fun cancelNative() {
        if (nativeHandle != 0L) NativeBridge.nativeCancel(nativeHandle)
    }

    private fun requireSameNetwork(network: Network?) {
        if (connectivity.activeNetwork != network) {
            interruptedByNetwork = true
            interruption = "The active network changed. Start a new trace; results from different networks are kept separate."
            throw IllegalStateException(interruption)
        }
    }

    /** One native session per visible epoch; drain all children before destroying its handle. */
    private suspend fun <T : Any> withNative(network: Network?, block: suspend CoroutineScope.() -> T): T {
        requireSameNetwork(network)
        val handle = NativeBridge.nativeCreate(network?.networkHandle ?: 0L)
        check(handle != 0L) { "The network engine could not create a session." }
        nativeHandle = handle
        return try { coroutineScope(block) } finally {
            NativeBridge.nativeCancel(handle)
            NativeBridge.nativeDestroy(handle)
            nativeHandle = 0L
        }
    }

    private suspend fun runSession(config: TraceConfig) {
        var state = TraceSnapshot(id = UUID.randomUUID().toString(), config = config,
            startedAtEpochMs = System.currentTimeMillis(), phase = TracePhase.RESOLVING)
        fun publish() {
            state = state.copy(elapsedMs = elapsed.elapsed(), pauseCount = pauseCount)
            TraceStore.publish(state)
        }
        publish()
        try {
            val network = connectivity.activeNetwork
            state = state.copy(networkLabel = networkLabel(network)); publish()
            watchNetwork(network)
            var resolved: java.net.InetAddress? = null
            while (resolved == null) {
                resolved = gate.runWhenVisible {
                    requireSameNetwork(network)
                    state = state.copy(phase = TracePhase.RESOLVING); publish()
                    AndroidDns.resolve(network, config.host, config.family)
                }
            }
            val target = checkNotNull(resolved)
            val numeric = target.hostAddress?.substringBefore('%') ?: error("The target address is unavailable.")
            val family = if (target is Inet6Address) 6 else 4
            val scopeId = (target as? Inet6Address)?.scopeId ?: 0
            if (target.isLinkLocalAddress && family == 6 && scopeId == 0) {
                error("An IPv6 link-local address needs an interface scope, for example fe80::1%wlan0.")
            }
            state = state.copy(resolvedAddress = numeric + if (scopeId != 0) "%$scopeId" else "", ipVersion = family,
                phase = TracePhase.DISCOVERING)
            val sequence = AtomicInteger(0)
            val stable = config.protocol == ProbeProtocol.UDP && config.stableUdp
            val tcp = config.protocol == ProbeProtocol.TCP
            suspend fun probe(ttl: Int): ProbeResult {
                val handle = nativeHandle
                return withContext(io) {
                    currentCoroutineContext().ensureActive()
                    NativeBridge.decode(ttl, NativeBridge.nativeProbe(handle, numeric, scopeId,
                        family, if (stable) 4 else config.protocol.nativeCode, config.port, ttl,
                        config.timeoutMs, sequence.incrementAndGet()))
                }
            }
            // Stagger launches. IO workers are occupied only during an actual socket call.
            suspend fun sweep(limit: Int, spacing: Long, discover: Boolean = false, offset: Int = 0): List<ProbeResult> = coroutineScope {
                val cutoff = AtomicInteger(limit)
                if (stable) (1..limit).map { ttl ->
                    if (ttl > 1) delay(spacing)
                    probe(ttl)
                } else (1..limit).map { ttl -> async {
                    // Rotate the first probe to spread any post-idle Wi-Fi delay.
                    delay(((ttl - 1 - offset + limit) % limit) * spacing)
                    if (ttl > cutoff.get()) null else probe(ttl).also { result ->
                        if (discover && (result.status == ProbeStatus.DESTINATION || result.status == ProbeStatus.REFUSED))
                            cutoff.updateAndGet { minOf(it, ttl) }
                    }
                } }.awaitAll().filterNotNull()
            }
            var routeTracker: RouteTracker? = null
            var accumulators = (1..config.maxHops).associateWith { HopAccumulator(it) }
            val checkStats = HopAccumulator(255)
            var segmentRounds = 0
            var excluded = 0
            val earlier = mutableListOf<String>()
            val names = HashMap<String, String>()
            val attemptedNames = HashSet<String>()
            fun snapshots(): List<HopSnapshot> = accumulators.values.map {
                val raw = it.snapshot()
                raw.copy(hostname = if (raw.addresses.size == 1) names[raw.addresses.first()] else null)
            }
            var round = 0
            // Retain committed rounds across pauses. Launch counters and pending
            // work belong to a visibility epoch and are reset on resumption.
            while (config.rounds == 0 || round < config.rounds) {
                val finished = gate.runWhenVisible {
                    withNative(network) {
                        val sessionScope = this
                        // Discovery and measurements share the same socket epoch (including stable UDP).
                        val route = routeTracker ?: run {
                            state = state.copy(phase = TracePhase.DISCOVERING); publish()
                            val discovery = if (stable) {
                                val rows = mutableListOf<ProbeResult>()
                                for (ttl in 1..config.maxHops) {
                                    val reply = probe(ttl)
                                    rows += reply
                                    if (reply.status == ProbeStatus.DESTINATION) break
                                    delay(20)
                                }
                                rows
                            } else sweep(config.maxHops, 20, discover = true)
                            val initial = discovery.firstOrNull {
                                it.status == ProbeStatus.DESTINATION || it.status == ProbeStatus.REFUSED
                            }?.ttl
                            RouteTracker(config.maxHops, initial).also { routeTracker = it }
                        }
                        state = state.copy(phase = TracePhase.RUNNING); publish()
                        val reverseJobs = ArrayList<Job>()
                        var launched = round
                        var nextLaunch = SystemClock.elapsedRealtime()
                        // Up to three overlapping sweeps. Commit in launch order, even if
                        // subsequent replies arrive first. Backpressure bounds outstanding jobs.
                        data class Sweep(val limit: Int, val rows: List<ProbeResult>, val check: ProbeResult?)
                        val pending = java.util.ArrayDeque<Deferred<Sweep>>()
                        val depth = if (stable) 1 else 3
                        while (config.rounds == 0 || launched < config.rounds || pending.isNotEmpty()) {
                            currentCoroutineContext().ensureActive()
                            val remaining = nextLaunch - SystemClock.elapsedRealtime()
                            val canLaunch = (config.rounds == 0 || launched < config.rounds) && pending.size < depth
                            if (canLaunch && remaining <= 0) {
                                val limit = route.limit
                                val spacing = (config.intervalMs.toLong() / limit).coerceIn(15L, 40L)
                                nextLaunch = SystemClock.elapsedRealtime() + maxOf(config.intervalMs.toLong(), limit * spacing)
                                val offset = launched % limit
                                pending.addLast(sessionScope.async {
                                    val check = if (tcp) async { probe(255) } else null
                                    Sweep(limit, sweep(limit, spacing, offset = offset), check?.await())
                                })
                                launched++
                                continue
                            }
                            if (pending.isEmpty()) { delay(remaining.coerceAtLeast(1)); continue }
                            val next = pending.first
                            val sample = if (canLaunch) withTimeoutOrNull(remaining.coerceAtLeast(1)) {
                                next.await()
                            } ?: continue else next.await()
                            currentCoroutineContext().ensureActive()
                            pending.removeFirst()
                            val results = sample.rows
                            sample.check?.let { checkStats.record(it) }
                            round++
                            val decision = if (sample.limit < route.limit)
                                RouteTracker.Decision.EXCLUDE else route.observe(results)
                            if (decision == RouteTracker.Decision.NEW_SEGMENT) {
                                val end = state.destinationTtl?.let { accumulators[it]?.snapshot() }
                                earlier += "Segment ${state.segment}: ${segmentRounds} rounds, TTL ${state.destinationTtl ?: "?"}, " +
                                    "timeouts ${end?.timeouts ?: 0}/${end?.sent ?: 0}"
                                if (earlier.size > 16) earlier.removeAt(0)
                                accumulators = (1..config.maxHops).associateWith { HopAccumulator(it) }
                                state = state.copy(segment = state.segment + 1)
                                segmentRounds = 0
                            }
                            val limit = route.destination ?: config.maxHops
                            if (decision == RouteTracker.Decision.EXCLUDE || sample.limit < limit) excluded++
                            else {
                                results.filter { it.ttl <= limit }.forEach { accumulators.getValue(it.ttl).record(it) }
                                segmentRounds++
                            }
                            val destination = route.destination
                            state = state.copy(completedRounds = round, destinationTtl = destination,
                                tcpCheck = if (tcp) checkStats.snapshot() else null, priorSegments = earlier.toList(),
                                message = listOfNotNull(
                                    if (route.investigating) "Checking a possible route change." else null,
                                    if (destination == null) "Route endpoint TTL not confirmed." else null,
                                    if (excluded > 0) "$excluded ambiguous route rounds excluded." else null,
                                    if (state.segment > 1) "Segment ${state.segment}: $segmentRounds rounds." else null
                                ).joinToString(" ").ifBlank { null },
                                hops = snapshots().take(limit))
                            if (results.all { it.status == ProbeStatus.LOCAL_ERROR || it.status == ProbeStatus.UNSUPPORTED } &&
                                sample.check?.status !in listOf(ProbeStatus.DESTINATION, ProbeStatus.REFUSED)) {
                                state = state.copy(phase = TracePhase.ERROR,
                                    message = results.first().detail.ifBlank { "Local networking failed. These errors are excluded from loss." })
                                cancelNative()
                                pending.forEach { it.cancel() }
                                publish(); break
                            }
                            if (config.resolveNames && attemptedNames.size < 64) {
                                results.asSequence().map { it.address }
                                    .filter { it.isNotEmpty() && it !in attemptedNames }.distinct()
                                    .take(minOf(8, 64 - attemptedNames.size)).toList().forEach { address ->
                                    attemptedNames.add(address)
                                    reverseJobs += sessionScope.launch {
                                        val name = withTimeoutOrNull(2600) { AndroidDns.reverse(network, address) }
                                        if (!name.isNullOrBlank()) names[address] = name
                                    }
                                }
                            }
                            publish()
                        }
                        if (state.phase == TracePhase.RUNNING && config.resolveNames) {
                            withTimeoutOrNull(2600) { reverseJobs.forEach { it.join() } }
                        }
                        reverseJobs.forEach { it.cancel() }
                        true
                    }
                }
                if (finished == true || state.phase == TracePhase.ERROR) break
            }
            if (state.phase == TracePhase.RUNNING) {
                state = state.copy(phase = TracePhase.COMPLETED, hops = snapshots().take(routeTracker?.destination ?: config.maxHops))
                publish()
            }
        } catch (_: CancellationException) {
            state = state.copy(phase = if (interruptedByNetwork) TracePhase.NETWORK_CHANGED else TracePhase.STOPPED,
                message = interruption ?: "Trace interrupted. Unfinished probes are excluded from loss.")
            publish()
        } catch (e: Exception) {
            state = state.copy(phase = if (interruptedByNetwork) TracePhase.NETWORK_CHANGED else TracePhase.ERROR, message = e.message ?: "The trace could not continue.")
            publish()
        } catch (_: UnsatisfiedLinkError) {
            state = state.copy(phase = TracePhase.ERROR, message = "The native engine is not available for this device architecture.")
            publish()
        } finally {
            withContext(NonCancellable) {
                callback?.let { runCatching { connectivity.unregisterNetworkCallback(it) } }; callback = null
                elapsed.pause()
                wifiLock?.release(); wifiLock = null
                job = null
            }
        }
    }

    private fun watchNetwork(selected: Network?) {
        if (selected == null) return
        val generation = sessionGeneration
        callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) { if (network == selected) changed() }
            override fun onAvailable(network: Network) { if (network != selected) changed() }
            private fun changed() {
                scope.launch {
                    if (sessionGeneration != generation || job == null) return@launch
                    interruptedByNetwork = true
                    interruption = "The active network changed. Start a new trace; results from different networks are kept separate."
                    cancelSession()
                }
            }
        }.also { connectivity.registerDefaultNetworkCallback(it) }
    }

    private fun networkLabel(network: Network?): String {
        val caps = network?.let(connectivity::getNetworkCapabilities) ?: return "Local / no active network"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN (visible route follows the tunnel)"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Active network"
        }
    }

    private fun cancelSession() {
        cancelNative()
        job?.cancel()
    }
}
