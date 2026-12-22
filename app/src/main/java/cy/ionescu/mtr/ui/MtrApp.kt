/* SPDX-License-Identifier: MIT
 * Copyright (c) 2026 MTR - Multi Trace Route contributors.
 */
package cy.ionescu.mtr.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cy.ionescu.mtr.BuildConfig
import cy.ionescu.mtr.domain.Analyzer
import cy.ionescu.mtr.domain.Diagnosis
import cy.ionescu.mtr.domain.Finding
import cy.ionescu.mtr.domain.FindingKind
import cy.ionescu.mtr.domain.HopSnapshot
import cy.ionescu.mtr.domain.IpFamily
import cy.ionescu.mtr.domain.ProbeProtocol
import cy.ionescu.mtr.domain.Severity
import cy.ionescu.mtr.domain.TargetValidator
import cy.ionescu.mtr.domain.TextReport
import cy.ionescu.mtr.domain.TraceConfig
import cy.ionescu.mtr.domain.TracePhase
import cy.ionescu.mtr.domain.TraceSnapshot
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val BusyPhases = setOf(TracePhase.RESOLVING, TracePhase.DISCOVERING, TracePhase.RUNNING, TracePhase.PAUSED)

/** Stateless integration boundary: all IO and Android lifecycle work lives outside the UI. */
@Composable
fun MtrApp(
    snapshot: TraceSnapshot,
    history: List<SavedReport>,
    onStart: (TraceConfig) -> Unit,
    onStop: () -> Unit,
    onCopy: (String) -> Unit,
    onShare: (String) -> Unit,
    onSaveText: (String) -> Unit,
    onSaveHistory: () -> Unit,
    onDeleteHistory: (String) -> Unit,
    onShowPrivacy: () -> Unit,
    onShowLicenses: () -> Unit,
) {
    MtrTheme {
        var tab by rememberSaveable { mutableIntStateOf(0) }
        var openedReport by remember { mutableStateOf<SavedReport?>(null) }
        var deletingReport by remember { mutableStateOf<SavedReport?>(null) }
        val screenStates = rememberSaveableStateHolder()
        val diagnosis = remember(snapshot) { Analyzer.analyze(snapshot) }
        val busy = snapshot.phase in BusyPhases

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                    listOf("Trace", "Saved", "About").forEachIndexed { index, label ->
                        NavigationBarItem(
                            selected = tab == index,
                            onClick = { tab = index },
                            icon = {
                                Box {
                                    Glyph(if (index == 0) GlyphType.ROUTE else if (index == 1) GlyphType.HISTORY else GlyphType.INFO)
                                    if (index == 0 && busy && tab != 0) {
                                        Box(Modifier.align(Alignment.TopEnd).size(6.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                                    }
                                }
                            },
                            label = { Text(label) },
                        )
                    }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                screenStates.SaveableStateProvider(tab) {
                    when (tab) {
                        0 -> TraceScreen(snapshot, diagnosis, onStart, onStop, onCopy, onShare, onSaveText, onSaveHistory)
                        1 -> HistoryScreen(history, { openedReport = it }, { deletingReport = it })
                        else -> AboutScreen(onShowPrivacy, onShowLicenses)
                    }
                }
            }
        }

        openedReport?.let { saved ->
            ReportDialog(saved.title, saved.report, { openedReport = null }, onCopy, onShare, onSaveText)
        }
        deletingReport?.let { saved ->
            AlertDialog(
                onDismissRequest = { deletingReport = null },
                title = { Text("Delete saved trace?") },
                text = { Text("${saved.title}\n\nThis saved report will be removed from this device.") },
                confirmButton = { TextButton(onClick = { onDeleteHistory(saved.id); deletingReport = null }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
                dismissButton = { TextButton(onClick = { deletingReport = null }) { Text("Keep") } },
            )
        }
    }
}

@Composable
private fun TraceScreen(
    snapshot: TraceSnapshot,
    diagnosis: Diagnosis,
    onStart: (TraceConfig) -> Unit,
    onStop: () -> Unit,
    onCopy: (String) -> Unit,
    onShare: (String) -> Unit,
    onSaveText: (String) -> Unit,
    onSaveHistory: () -> Unit,
) {
    val busy = snapshot.phase in BusyPhases
    val hasSession = snapshot.phase != TracePhase.IDLE
    var showReport by remember { mutableStateOf(false) }
    var formExpanded by rememberSaveable { mutableStateOf(true) }
    val report = remember(snapshot, diagnosis) { TextReport.render(snapshot, diagnosis, BuildConfig.VERSION_NAME) }
    LaunchedEffect(snapshot.id, busy) {
        if (hasSession && snapshot.id.isNotBlank()) formExpanded = false
    }

    LazyColumn(
        modifier = Modifier.widthIn(max = 780.dp).fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                AppHeader(Modifier.weight(1f))
                if (snapshot.hops.isNotEmpty()) {
                    IconButton(onClick = { showReport = true }, modifier = Modifier.semantics { contentDescription = "Open text report" }) {
                        Glyph(GlyphType.DOCUMENT, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        item {
            if (formExpanded || !hasSession) TargetForm(snapshot.config, busy, onStart, onStop)
            else CompactControls(snapshot, busy, onStop) { formExpanded = true }
        }
        if (hasSession) {
            item { SessionCard(snapshot) }
            snapshot.tcpCheck?.let { c ->
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Direct TCP · port ${snapshot.config.port}", style = MaterialTheme.typography.titleSmall)
                            Text("Open ${(c.destinationReplies ?: 0) - c.refused} · Refused ${c.refused} · Timeouts ${c.timeouts}", style = MaterialTheme.typography.bodyMedium)
                            Text("All rounds · Avg ${number(c.avgMs)} ms · Retried ${c.retried} · Unreachable ${c.unreachable} · Local errors ${c.localErrors}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            if (snapshot.hops.isNotEmpty() || snapshot.phase !in BusyPhases) {
                item { DiagnosisCard(diagnosis) }
            }
            if (snapshot.hops.isNotEmpty()) {
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle("Route", Modifier.weight(1f))
                        Text("Miss %", Modifier.width(62.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.labelSmall)
                        Text("Avg ms", Modifier.width(60.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.labelSmall)
                        if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600)
                            Text("Last ms", Modifier.width(62.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.labelSmall)
                        Spacer(Modifier.width(26.dp))
                    }
                }
                items(snapshot.hops, key = { it.ttl }) { hop ->
                    HopCard(hop, diagnosis.findings.filter { it.hop == hop.ttl }, snapshot.config.protocol, onCopy)
                }
            }
            if (snapshot.config.protocol == ProbeProtocol.TCP) {
                item {
                    Footnote("TCP statistics describe connection attempts. Retransmissions may occur before a reply; these are not raw single-packet loss measurements.")
                }
            }
            if (hasSession && snapshot.hops.isNotEmpty()) {
                item {
                    ReportActions(
                        onCopy = { onCopy(report) },
                        onShare = { onShare(report) },
                        onSave = { onSaveText(report) },
                        onHistory = onSaveHistory,
                        onPreview = { showReport = true },
                        busy = busy,
                    )
                }
            }
        }
        item { Spacer(Modifier.height(4.dp)) }
    }
    if (showReport) {
        ReportDialog("Text report", report, { showReport = false }, onCopy, onShare, onSaveText)
    }
}

@Composable
private fun AppHeader(modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primaryContainer) {
            Glyph(GlyphType.ROUTE, Modifier.padding(13.dp).size(28.dp), MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.width(13.dp))
        Column {
            Text("MTR", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.semantics { heading() })
            Text("MULTI TRACE ROUTE", style = MaterialTheme.typography.labelMedium, letterSpacing = 1.6.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CompactControls(snapshot: TraceSnapshot, busy: Boolean, onStop: () -> Unit, onNew: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(snapshot.config.host, style = MaterialTheme.typography.titleMedium)
                Text(
                    if (snapshot.config.protocol == ProbeProtocol.ICMP) "ICMP trace" else "${snapshot.config.protocol.name} port ${snapshot.config.port}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (busy) {
                Button(
                    onClick = onStop,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer),
                    shape = RoundedCornerShape(12.dp),
                ) { Glyph(GlyphType.STOP, Modifier.size(15.dp)); Spacer(Modifier.width(7.dp)); Text("Stop") }
            } else {
                OutlinedButton(onClick = onNew, shape = RoundedCornerShape(12.dp)) { Text("New trace") }
            }
        }
    }
}

@Composable
private fun TargetForm(initial: TraceConfig, busy: Boolean, onStart: (TraceConfig) -> Unit, onStop: () -> Unit) {
    var host by rememberSaveable { mutableStateOf(initial.host) }
    var familyName by rememberSaveable { mutableStateOf(initial.family.name) }
    var protocolName by rememberSaveable { mutableStateOf(initial.protocol.name) }
    var port by rememberSaveable { mutableStateOf(initial.port.toString()) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var rounds by rememberSaveable { mutableStateOf(if (initial.rounds == 0) "100" else initial.rounds.toString()) }
    var continuous by rememberSaveable { mutableStateOf(initial.rounds == 0) }
    var maxHops by rememberSaveable { mutableStateOf(initial.maxHops.toString()) }
    var interval by rememberSaveable { mutableStateOf(secondsInput(initial.intervalMs)) }
    var timeout by rememberSaveable { mutableStateOf(secondsInput(initial.timeoutMs)) }
    var stableUdp by rememberSaveable { mutableStateOf(initial.stableUdp) }
    var keepScreenOn by rememberSaveable { mutableStateOf(initial.keepScreenOn) }
    var reverseDns by rememberSaveable { mutableStateOf(initial.resolveNames) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    val protocol = ProbeProtocol.valueOf(protocolName)
    // A running trace may deliver its configuration after this screen
    // first appears. Restore it without overwriting edits to an idle form.
    LaunchedEffect(initial, busy) {
        if (busy && initial.host.isNotBlank()) {
            host = initial.host
            familyName = initial.family.name
            protocolName = initial.protocol.name
            port = initial.port.toString()
            rounds = if (initial.rounds == 0) "100" else initial.rounds.toString()
            continuous = initial.rounds == 0
            maxHops = initial.maxHops.toString()
            interval = secondsInput(initial.intervalMs)
            timeout = secondsInput(initial.timeoutMs)
            reverseDns = initial.resolveNames
            stableUdp = initial.stableUdp
            keepScreenOn = initial.keepScreenOn
        }
    }
    val attemptStart: () -> Unit = {
        val intervalValue = inputMilliseconds(interval)
        val timeoutValue = inputMilliseconds(timeout)
        val config = TraceConfig(
            host = host.trim(), family = IpFamily.valueOf(familyName), protocol = protocol,
            port = if (protocol == ProbeProtocol.ICMP) 443 else port.toIntOrNull() ?: -1,
            rounds = if (continuous) 0 else rounds.toIntOrNull() ?: -1,
            maxHops = maxHops.toIntOrNull() ?: -1,
            intervalMs = intervalValue ?: -1,
            timeoutMs = timeoutValue ?: -1,
            resolveNames = reverseDns,
            stableUdp = protocol == ProbeProtocol.UDP && stableUdp,
            keepScreenOn = keepScreenOn,
        )
        error = TargetValidator.validate(config)
        if (error == null && !busy) {
            keyboard?.hide()
            onStart(config)
        }
    }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Where are we tracing?", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = host,
                onValueChange = { host = it; error = null },
                enabled = !busy,
                label = { Text("Hostname or IP address") },
                placeholder = { Text("example.com") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                isError = error != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { attemptStart() }),
            )
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                FieldLabel("IP version")
                ChoiceRow(listOf("Auto", "IPv4", "IPv6"), IpFamily.valueOf(familyName).ordinal, !busy) {
                    familyName = IpFamily.entries[it].name
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                FieldLabel("Protocol")
                ChoiceRow(listOf("ICMP", "UDP", "TCP"), protocol.ordinal, !busy) {
                    val selected = ProbeProtocol.entries[it]
                    if (selected == ProbeProtocol.UDP && (port == "443" || port.isBlank())) port = "33434"
                    if (selected == ProbeProtocol.TCP && (port == "33434" || port.isBlank())) port = "443"
                    protocolName = selected.name
                }
            }
            AnimatedVisibility(protocol != ProbeProtocol.ICMP) {
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter(Char::isDigit).take(5); error = null },
                    enabled = !busy,
                    label = { Text("Destination port") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { attemptStart() }),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { advanced = !advanced }.heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(GlyphType.TUNE, Modifier.size(19.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Advanced options", Modifier.weight(1f).padding(start = 9.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Glyph(if (advanced) GlyphType.UP else GlyphType.DOWN, Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (protocol == ProbeProtocol.UDP) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Fixed UDP source port", style = MaterialTheme.typography.bodyMedium)
                        Text("One probe at a time. Slower, may reduce path changes.", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = stableUdp, onCheckedChange = { stableUdp = it }, enabled = !busy,
                        modifier = Modifier.semantics { contentDescription = "Fixed UDP source port" })
                }
            }
            AnimatedVisibility(advanced) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("Continuous trace", style = MaterialTheme.typography.bodyMedium)
                            Text("Run until you tap Stop", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = continuous, onCheckedChange = { continuous = it }, enabled = !busy, modifier = Modifier.semantics { contentDescription = "Continuous trace" })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        NumericField("Rounds", rounds, { rounds = it }, !busy && !continuous, Modifier.weight(1f))
                        NumericField("Maximum hops", maxHops, { maxHops = it }, !busy, Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        NumericField("Interval (s)", interval, { interval = it }, !busy, Modifier.weight(1f), decimal = true)
                        NumericField("Timeout (s)", timeout, { timeout = it }, !busy, Modifier.weight(1f), decimal = true)
                    }
                    Text("Interval is the minimum time between rounds. Slow or unanswered probes can make a round longer.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("Resolve hostnames", style = MaterialTheme.typography.bodyMedium)
                            Text("Use DNS to look up hop names", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = reverseDns, onCheckedChange = { reverseDns = it }, enabled = !busy, modifier = Modifier.semantics { contentDescription = "Resolve hostnames" })
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("Keep screen on", style = MaterialTheme.typography.bodyMedium)
                            Text("Traces pause when you leave the app", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = keepScreenOn, onCheckedChange = { keepScreenOn = it }, enabled = !busy, modifier = Modifier.semantics { contentDescription = "Keep screen on" })
                    }
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            if (busy) {
                Button(
                    onClick = onStop,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer),
                    shape = RoundedCornerShape(13.dp),
                ) {
                    Glyph(GlyphType.STOP, Modifier.size(18.dp))
                    Spacer(Modifier.width(9.dp))
                    Text("Stop trace")
                }
            } else {
                Button(onClick = attemptStart, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(13.dp)) {
                    Glyph(GlyphType.PLAY, Modifier.size(18.dp))
                    Spacer(Modifier.width(9.dp))
                    Text("Start trace")
                }
            }
        }
    }
}

@Composable
private fun NumericField(label: String, value: String, onChange: (String) -> Unit, enabled: Boolean, modifier: Modifier = Modifier, decimal: Boolean = false) {
    OutlinedTextField(
        value = value,
        onValueChange = { text -> onChange(text.filter { it.isDigit() || (decimal && it == '.') }.take(6)) },
        label = { Text(label) },
        enabled = enabled,
        modifier = modifier,
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
    )
}

@Composable
private fun ChoiceRow(labels: List<String>, selected: Int, enabled: Boolean, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(4.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            Surface(
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).selectable(active, enabled = enabled, role = Role.RadioButton, onClick = { onSelect(index) }),
                shape = RoundedCornerShape(8.dp),
                color = if (active) MaterialTheme.colorScheme.surface else Color.Transparent,
                shadowElevation = if (active) 1.dp else 0.dp,
            ) {
                Text(
                    label,
                    Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SessionCard(snapshot: TraceSnapshot) {
    val destinationRow = snapshot.destinationTtl?.let { ttl -> snapshot.hops.firstOrNull { it.ttl == ttl && it.reachedDestination } }
    // ECMP can produce both an endpoint and an intermediate responder at a TTL.
    // That row's aggregate counters/RTT are not endpoint-only measurements.
    val destination = destinationRow?.takeIf {
        (it.hopReplies ?: 0) == 0 && it.unreachable == 0 &&
            (it.destinationReplies == null || it.destinationReplies == it.received)
    }
    val colors = MaterialTheme.colorScheme
    Card(colors = CardDefaults.cardColors(containerColor = colors.surface)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Trace overview", style = MaterialTheme.typography.titleMedium)
                StatusPill(phaseLabel(snapshot.phase), when (snapshot.phase) {
                    TracePhase.ERROR, TracePhase.NETWORK_CHANGED -> colors.error
                    TracePhase.RUNNING, TracePhase.DISCOVERING, TracePhase.RESOLVING -> colors.primary
                    else -> colors.onSurfaceVariant
                })
            }
            SelectionContainer {
                Column {
                    Text(snapshot.config.host, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    if (snapshot.resolvedAddress.isNotEmpty() && snapshot.resolvedAddress != snapshot.config.host) {
                        Text(snapshot.resolvedAddress, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = colors.onSurfaceVariant)
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                if (snapshot.ipVersion != 0) MetaChip("IPv${snapshot.ipVersion}")
                MetaChip(if (snapshot.config.protocol == ProbeProtocol.ICMP) "ICMP" else "${snapshot.config.protocol.name} / ${snapshot.config.port}")
                if (snapshot.networkLabel.isNotBlank()) MetaChip(snapshot.networkLabel)
            }
            HorizontalDivider(color = colors.outlineVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OverviewStat(if (snapshot.config.protocol == ProbeProtocol.TCP) "Target missed" else "Target loss", percent(destination?.lossPercent), Modifier.weight(1f))
                OverviewStat("Target avg", destination?.avgMs?.let { "${number(it)} ms" } ?: "—", Modifier.weight(1f))
                OverviewStat("Elapsed", duration(snapshot.elapsedMs), Modifier.weight(1f))
            }
            if (snapshot.phase == TracePhase.RESOLVING || snapshot.phase == TracePhase.DISCOVERING) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else if (snapshot.phase == TracePhase.RUNNING && snapshot.config.rounds > 0) {
                LinearProgressIndicator(progress = { (snapshot.completedRounds.toFloat() / snapshot.config.rounds).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            }
            Text(
                if (snapshot.config.rounds == 0) "${snapshot.completedRounds} rounds · Continuous" else "${snapshot.completedRounds} / ${snapshot.config.rounds} rounds",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
            )
            snapshot.message?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = if (snapshot.phase == TracePhase.ERROR || snapshot.phase == TracePhase.NETWORK_CHANGED) colors.error else colors.onSurfaceVariant)
            }
            if (destinationRow != null && destination == null) {
                Text("The destination TTL also contains other replies. Target-only statistics cannot be separated from this row.", style = MaterialTheme.typography.bodySmall, color = colors.tertiary)
            }
            if (destinationRow?.refused?.let { it > 0 } == true) {
                Text("The TCP port refused one or more connections. A refusal is a reply, but it does not indicate an open service.", style = MaterialTheme.typography.bodySmall, color = colors.tertiary)
            }
        }
    }
}

@Composable
private fun OverviewStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Monospace)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosisCard(diagnosis: Diagnosis) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val tint = severityColor(diagnosis.severity)
    Surface(color = tint.copy(alpha = 0.09f), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Glyph(if (diagnosis.severity == Severity.GOOD) GlyphType.CHECK else GlyphType.INFO, Modifier.padding(top = 2.dp).size(20.dp), tint)
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(diagnosis.title, style = MaterialTheme.typography.titleMedium, color = tint)
                    if (diagnosis.preliminary) Text("PRELIMINARY", style = MaterialTheme.typography.labelMedium, color = tint, letterSpacing = 0.8.sp)
                }
            }
            Text(diagnosis.summary, style = MaterialTheme.typography.bodyMedium)
            if (diagnosis.findings.isNotEmpty()) {
                TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 6.dp)) {
                    Text(if (expanded) "Hide details" else "Why this result?")
                    Spacer(Modifier.width(7.dp))
                    Glyph(if (expanded) GlyphType.UP else GlyphType.DOWN, Modifier.size(16.dp))
                }
                AnimatedVisibility(expanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        diagnosis.findings.forEach { finding ->
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(finding.title, style = MaterialTheme.typography.labelLarge, color = severityColor(finding.severity))
                                Text(finding.explanation, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HopCard(hop: HopSnapshot, findings: List<Finding>, protocol: ProbeProtocol, onCopy: (String) -> Unit) {
    var expanded by rememberSaveable(hop.ttl) { mutableStateOf(false) }
    val responseLimited = findings.any { it.kind == FindingKind.RESPONSE_LIMITING }
    val primaryFinding = findings.firstOrNull { it.kind == FindingKind.RESPONSE_LIMITING }
        ?: findings.firstOrNull { it.kind == FindingKind.LOCAL_ERROR }
        ?: findings.firstOrNull()
    val tint = when {
        primaryFinding != null -> severityColor(primaryFinding.severity)
        hop.reachedDestination && (hop.lossPercent ?: 0.0) > 0 -> MaterialTheme.colorScheme.error
        hop.received > 0 -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column {
            val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
            Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.heightIn(min = 48.dp)
                .padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(hop.ttl.toString(), Modifier.width(28.dp), color = tint, style = MaterialTheme.typography.labelLarge)
                Column(Modifier.weight(1f)) {
                    Text(hop.hostname ?: hop.addresses.firstOrNull() ?: if (hop.timeouts > 0) "No response" else "Pending",
                        maxLines = if (expanded) Int.MAX_VALUE else 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    if (hop.reachedDestination) Text("DESTINATION", color = tint, style = MaterialTheme.typography.labelSmall)
                    if (hop.addresses.size > 1) Text("${hop.addresses.size} responders", style = MaterialTheme.typography.labelSmall)
                    if (primaryFinding != null) Text(primaryFinding.title, style = MaterialTheme.typography.labelSmall, color = tint)
                }
                Text(percent(hop.lossPercent), Modifier.width(62.dp), textAlign = TextAlign.End,
                    style = MaterialTheme.typography.labelLarge, color = if (responseLimited) MaterialTheme.colorScheme.secondary else tint)
                Text(number(hop.avgMs), Modifier.width(60.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.bodySmall)
                if (wide) Text(number(hop.lastMs), Modifier.width(62.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.bodySmall)
                Glyph(if (expanded) GlyphType.UP else GlyphType.DOWN, Modifier.size(16.dp), MaterialTheme.colorScheme.onSurfaceVariant)
            }
            AnimatedVisibility(expanded) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 15.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(if (protocol == ProbeProtocol.TCP) "Missed replies per connection attempt" else "Replies missing before timeout", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DetailStat("Sent", hop.sent.toString(), Modifier.weight(1f))
                        DetailStat("Received", hop.received.toString(), Modifier.weight(1f))
                        DetailStat("Timeouts", hop.timeouts.toString(), Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DetailStat("Last · ms", number(hop.lastMs), Modifier.weight(1f))
                        DetailStat("Average · ms", number(hop.avgMs), Modifier.weight(1f))
                        DetailStat("StDev · ms", number(hop.stdevMs), Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DetailStat("Best · ms", number(hop.bestMs), Modifier.weight(1f))
                        DetailStat("Worst · ms", number(hop.worstMs), Modifier.weight(1f))
                        DetailStat("Local errors", hop.localErrors.toString(), Modifier.weight(1f))
                    }
                    Text("Recent RTT · up to 50 probes", style = MaterialTheme.typography.labelMedium)
                    Row {
                        DetailStat("P50 · ms", number(hop.p50), Modifier.weight(1f))
                        DetailStat("P95 · ms", number(hop.p95), Modifier.weight(1f))
                        DetailStat("P99 · ms", number(hop.p99), Modifier.weight(1f))
                    }
                    Text("Jitter ${number(hop.jitter)} ms · Longest timeout streak ${hop.longestBurst}", style = MaterialTheme.typography.bodySmall)
                    if (hop.cancelled > 0) Text("${hop.cancelled} cancelled attempts excluded from loss.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (protocol == ProbeProtocol.TCP) {
                        Text("Refused: ${hop.refused} · Observed retransmissions: ${hop.retransmissions}" + if (hop.retransmissionObservations == 0) " (not available)" else " · Counter available for ${hop.retransmissionObservations} attempts", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (hop.addresses.isNotEmpty()) {
                        SelectionContainer {
                            Text(hop.addresses.joinToString("\n"), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { onCopy(hop.addresses.joinToString("\n")) }, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)) {
                            Glyph(GlyphType.COPY, Modifier.size(16.dp))
                            Spacer(Modifier.width(7.dp))
                            Text(if (hop.addresses.size == 1) "Copy address" else "Copy addresses")
                        }
                    }
                    findings.forEach { Text(it.explanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (hop.lastDetail.isNotBlank()) Text(hop.lastDetail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun DetailStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReportActions(onCopy: () -> Unit, onShare: () -> Unit, onSave: () -> Unit, onHistory: () -> Unit, onPreview: () -> Unit, busy: Boolean) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Take the results with you", style = MaterialTheme.typography.titleMedium)
            Text(if (busy) "Export a snapshot of completed probes while the trace continues." else "A readable text report, including the interpretation.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                OutlinedButton(onClick = onCopy) { Glyph(GlyphType.COPY, Modifier.size(17.dp)); Spacer(Modifier.width(7.dp)); Text("Copy") }
                OutlinedButton(onClick = onShare) { Glyph(GlyphType.SHARE, Modifier.size(17.dp)); Spacer(Modifier.width(7.dp)); Text("Share") }
                OutlinedButton(onClick = onSave) { Glyph(GlyphType.DOWNLOAD, Modifier.size(17.dp)); Spacer(Modifier.width(7.dp)); Text("Save .txt") }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                TextButton(onClick = onHistory, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 6.dp)) { Text("Save to history") }
                TextButton(onClick = onPreview, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 6.dp)) { Text("Preview report") }
            }
        }
    }
}

@Composable
private fun HistoryScreen(history: List<SavedReport>, onOpen: (SavedReport) -> Unit, onDelete: (SavedReport) -> Unit) {
    LazyColumn(Modifier.widthIn(max = 780.dp).fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Saved traces", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
                Text("The latest 100 saved reports stay on this device.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (history.isEmpty()) {
            item {
                Column(Modifier.fillMaxWidth().padding(vertical = 55.dp, horizontal = 15.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                        Glyph(GlyphType.HISTORY, Modifier.padding(22.dp).size(35.dp), MaterialTheme.colorScheme.secondary)
                    }
                    Text("Keep a trace for later", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                    Text("After a test, tap Save to history. You can reopen, copy, or share the full text report here.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                }
            }
        } else {
            items(history, key = { it.id }) { report ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable { onOpen(report) }.padding(17.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(report.title, style = MaterialTheme.typography.titleMedium)
                            Text(report.subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(localDate(report.savedAtEpochMs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { onDelete(report) }, modifier = Modifier.padding(end = 6.dp).semantics { contentDescription = "Delete saved report for ${report.title}" }) {
                            Glyph(GlyphType.DELETE, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AboutScreen(onShowPrivacy: () -> Unit, onShowLicenses: () -> Unit) {
    LazyColumn(Modifier.widthIn(max = 780.dp).fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item { AppHeader() }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Understand the route.", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
                Text("A focused network diagnostic tool for IPv4 and IPv6. ICMP, UDP, and TCP port tracing with clear text reports.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    AboutParagraph("Private by design", "Tests and interpretation run on your phone. Saved reports stay local unless you choose to export or share them. Diagnostic probes and DNS requests use your network.")
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    AboutParagraph("Interpretation with context", "A router can limit its replies while continuing to forward traffic. MTR marks these patterns and keeps every measured value visible. Results suggest a problem area; they do not prove which router is at fault.")
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    AboutParagraph("TCP and UDP", "TCP measures connection attempts and can include retransmissions. An explicit refusal is a reply, not a timeout. UDP services may ignore probes, leaving the destination unconfirmed. Available methods depend on the device and network.")
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column {
                    AboutLink("Privacy policy", GlyphType.SHIELD, onShowPrivacy)
                    HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    AboutLink("Open-source licenses", GlyphType.DOCUMENT, onShowLicenses)
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Built by an independent developer", style = MaterialTheme.typography.bodyMedium)
                Text("Version ${BuildConfig.VERSION_NAME} · Application code licensed under MIT", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun AboutParagraph(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AboutLink(label: String, glyph: GlyphType, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 19.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(glyph, Modifier.size(21.dp), MaterialTheme.colorScheme.primary)
        Text(label, Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
        Glyph(GlyphType.RIGHT, Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ReportDialog(title: String, report: String, onDismiss: () -> Unit, onCopy: (String) -> Unit, onShare: (String) -> Unit, onSaveText: (String) -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(0.94f).widthIn(max = 800.dp).fillMaxHeight(0.9f), shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(18.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss, modifier = Modifier.semantics { contentDescription = "Close report" }) { Glyph(GlyphType.CLOSE) }
                }
                Text("Plain text · scroll sideways for wide lines", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp).verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState())) {
                    SelectionContainer { Text(report, fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 20.sp, softWrap = false) }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    TextButton(onClick = { onCopy(report) }) { Text("Copy") }
                    TextButton(onClick = { onShare(report) }) { Text("Share") }
                    TextButton(onClick = { onSaveText(report) }) { Text("Save .txt") }
                }
            }
        }
    }
}

@Composable
private fun MetaChip(label: String) {
    Surface(shape = RoundedCornerShape(7.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Text(label, Modifier.padding(horizontal = 9.dp, vertical = 5.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StatusPill(label: String, color: Color) {
    Surface(color = color.copy(alpha = 0.09f), shape = CircleShape) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(5.dp).background(color, CircleShape))
            Spacer(Modifier.width(5.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = color)
        }
    }
}

@Composable
private fun FieldLabel(label: String) { Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }

@Composable
private fun SectionTitle(title: String, modifier: Modifier = Modifier) { Text(title, modifier = modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge) }

@Composable
private fun Footnote(text: String) { Text(text, Modifier.padding(horizontal = 3.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }

@Composable
private fun severityColor(severity: Severity): Color = when (severity) {
    Severity.GOOD -> MaterialTheme.colorScheme.primary
    Severity.INFO -> MaterialTheme.colorScheme.secondary
    Severity.WARNING -> MaterialTheme.colorScheme.tertiary
    Severity.ERROR -> MaterialTheme.colorScheme.error
}

private fun percent(value: Double?): String = value?.let { "${number(it)}%" } ?: "—"
private fun number(value: Double?): String = value?.takeIf { it.isFinite() }?.let { String.format(Locale.US, "%.1f", it) } ?: "—"
private fun secondsInput(ms: Int): String = if (ms % 1000 == 0) (ms / 1000).toString() else (ms / 1000.0).toString()
private fun inputMilliseconds(value: String): Int? = value.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 && it <= 3600 }?.let { (it * 1000).roundToInt() }
private fun duration(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return if (seconds < 3600) String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60)
    else String.format(Locale.US, "%d:%02d:%02d", seconds / 3600, (seconds % 3600) / 60, seconds % 60)
}
private fun localDate(epochMs: Long): String = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.getDefault()).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(epochMs))
private fun phaseLabel(phase: TracePhase): String = when (phase) {
    TracePhase.IDLE -> "Ready"
    TracePhase.RESOLVING -> "Resolving"
    TracePhase.DISCOVERING -> "Discovering"
    TracePhase.RUNNING -> "Live"
    TracePhase.PAUSED -> "Paused"
    TracePhase.COMPLETED -> "Completed"
    TracePhase.STOPPED -> "Stopped"
    TracePhase.ERROR -> "Interrupted"
    TracePhase.NETWORK_CHANGED -> "Network changed"
}

private enum class GlyphType { ROUTE, HISTORY, INFO, TUNE, UP, DOWN, RIGHT, PLAY, STOP, COPY, SHARE, DOWNLOAD, DELETE, CHECK, CLOSE, SHIELD, DOCUMENT }

/** Original vector glyphs, drawn in-app. No external icon pack or copied SVG assets. */
@Composable
private fun Glyph(type: GlyphType, modifier: Modifier = Modifier, color: Color = androidx.compose.material3.LocalContentColor.current) {
    Canvas(modifier.size(24.dp)) {
        val unit = size.minDimension / 24f
        fun p(x: Float, y: Float) = Offset(x * unit, y * unit)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(color, p(x1, y1), p(x2, y2), 1.7f * unit, cap = StrokeCap.Round)
        fun ring(x: Float, y: Float, radius: Float = 2.7f) = drawCircle(color, radius * unit, p(x, y), style = Stroke(1.7f * unit))
        fun path(points: List<Pair<Float, Float>>, closed: Boolean = false) {
            val path = Path()
            points.forEachIndexed { index, point -> if (index == 0) path.moveTo(point.first * unit, point.second * unit) else path.lineTo(point.first * unit, point.second * unit) }
            if (closed) path.close()
            drawPath(path, color, style = Stroke(1.7f * unit, cap = StrokeCap.Round))
        }
        when (type) {
            GlyphType.ROUTE -> { line(5f, 17f, 10f, 8f); line(13f, 7f, 19f, 15f); ring(4.5f, 18f); ring(11.5f, 5.5f); ring(20f, 17f) }
            GlyphType.HISTORY -> { drawRoundRect(color, p(5f, 3f), Size(14f * unit, 18f * unit), CornerRadius(2f * unit), style = Stroke(1.7f * unit)); line(8f, 8f, 16f, 8f); line(8f, 12f, 16f, 12f); line(8f, 16f, 13f, 16f) }
            GlyphType.INFO -> { ring(12f, 12f, 9f); line(12f, 10.5f, 12f, 16f); drawCircle(color, 1f * unit, p(12f, 7.5f)) }
            GlyphType.TUNE -> { line(3f, 6f, 8f, 6f); line(12f, 6f, 21f, 6f); ring(10f, 6f, 2f); line(3f, 12f, 14f, 12f); line(18f, 12f, 21f, 12f); ring(16f, 12f, 2f); line(3f, 18f, 5f, 18f); line(9f, 18f, 21f, 18f); ring(7f, 18f, 2f) }
            GlyphType.UP -> path(listOf(6f to 15f, 12f to 9f, 18f to 15f))
            GlyphType.DOWN -> path(listOf(6f to 9f, 12f to 15f, 18f to 9f))
            GlyphType.RIGHT -> path(listOf(9f to 6f, 15f to 12f, 9f to 18f))
            GlyphType.PLAY -> { val triangle = Path().apply { moveTo(7f * unit, 4.5f * unit); lineTo(20f * unit, 12f * unit); lineTo(7f * unit, 19.5f * unit); close() }; drawPath(triangle, color) }
            GlyphType.STOP -> drawRoundRect(color, p(5f, 5f), Size(14f * unit, 14f * unit), CornerRadius(2f * unit))
            GlyphType.COPY -> { drawRoundRect(color, p(8f, 7f), Size(12f * unit, 14f * unit), CornerRadius(2f * unit), style = Stroke(1.7f * unit)); path(listOf(15f to 3f, 4f to 3f, 4f to 17f)) }
            GlyphType.SHARE -> { line(7f, 10.5f, 16f, 6f); line(7f, 13.5f, 16f, 18f); ring(5f, 12f); ring(18f, 5f); ring(18f, 19f) }
            GlyphType.DOWNLOAD -> { line(12f, 3f, 12f, 15f); path(listOf(7f to 10f, 12f to 15f, 17f to 10f)); path(listOf(4f to 16f, 4f to 21f, 20f to 21f, 20f to 16f)) }
            GlyphType.DELETE -> { line(4f, 6f, 20f, 6f); path(listOf(8f to 6f, 8f to 3f, 16f to 3f, 16f to 6f)); path(listOf(6f to 6f, 7f to 21f, 17f to 21f, 18f to 6f)); line(10f, 10f, 10f, 17f); line(14f, 10f, 14f, 17f) }
            GlyphType.CHECK -> path(listOf(4f to 12f, 9f to 17f, 20f to 6f))
            GlyphType.CLOSE -> { line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f) }
            GlyphType.SHIELD -> { path(listOf(12f to 2f, 21f to 6f, 19f to 16f, 12f to 22f, 5f to 16f, 3f to 6f), true); path(listOf(8f to 12f, 11f to 15f, 16f to 9f)) }
            GlyphType.DOCUMENT -> { path(listOf(5f to 2f, 14f to 2f, 20f to 8f, 20f to 22f, 5f to 22f), true); path(listOf(14f to 2f, 14f to 8f, 20f to 8f)); line(9f, 12f, 16f, 12f); line(9f, 16f, 16f, 16f) }
        }
    }
}

@Composable
private fun RouteIllustration(modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val faint = MaterialTheme.colorScheme.outlineVariant
    val background = MaterialTheme.colorScheme.background
    Canvas(modifier) {
        val points = listOf(Offset(size.width * 0.07f, size.height * 0.63f), Offset(size.width * 0.35f, size.height * 0.3f), Offset(size.width * 0.65f, size.height * 0.66f), Offset(size.width * 0.93f, size.height * 0.33f))
        points.zipWithNext().forEach { (a, b) -> drawLine(faint, a, b, 2.dp.toPx(), cap = StrokeCap.Round) }
        points.forEachIndexed { index, point ->
            drawCircle(if (index == 3) primary.copy(alpha = 0.12f) else faint.copy(alpha = 0.35f), 15.dp.toPx(), point)
            drawCircle(background, 7.dp.toPx(), point)
            drawCircle(if (index == 3) primary else MaterialThemeFallback, 6.dp.toPx(), point, style = Stroke(2.dp.toPx()))
        }
    }
}

private val MaterialThemeFallback = Color(0xFF78939A)
