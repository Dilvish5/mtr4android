// SPDX-License-Identifier: MIT
package cy.ionescu.mtr

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.view.WindowManager
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import cy.ionescu.mtr.domain.TracePhase
import cy.ionescu.mtr.domain.TraceSnapshot
import cy.ionescu.mtr.engine.TraceController
import cy.ionescu.mtr.engine.TraceStore
import cy.ionescu.mtr.storage.ReportHistory
import cy.ionescu.mtr.ui.MtrApp

class MainActivity : ComponentActivity() {
    private var pendingExport: String? = null
    private var activityResumed = false
    private val saveDocument = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val report = pendingExport
        pendingExport = null
        if (uri != null && report != null) lifecycleScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    checkNotNull(contentResolver.openOutputStream(uri, "wt")) { "Could not open the selected document." }
                        .use { it.write(report.toByteArray(Charsets.UTF_8)) }
                }
            }.onSuccess { toast("Report saved") }.onFailure { toast("Could not save the report: ${it.message}") }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingExport = savedInstanceState?.getString("pendingExport")
        enableEdgeToEdge()
        lifecycleScope.launch { ReportHistory.refresh(applicationContext) }
        lifecycleScope.launch {
            TraceStore.snapshot.collect { updateScreenFlag(it) }
        }
        setContent {
            val trace = TraceStore.snapshot.collectAsStateWithLifecycle().value
            val history = ReportHistory.reports.collectAsStateWithLifecycle().value
            MtrApp(snapshot = trace, history = history,
                onStart = { config ->
                    runCatching { TraceController.start(this, config) }.onFailure {
                        TraceStore.publish(TraceSnapshot(config = config, phase = TracePhase.ERROR,
                            message = "Could not start the trace: ${it.message}"))
                    }
                },
                onStop = { TraceController.stop() },
                onCopy = ::copy,
                onShare = ::share,
                onSaveText = { report ->
                    pendingExport = report
                    saveDocument.launch("mtr-${DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(LocalDateTime.now())}.txt")
                },
                onSaveHistory = {
                    lifecycleScope.launch {
                        runCatching { ReportHistory.save(applicationContext, TraceStore.snapshot.value) }
                            .onSuccess { toast("Saved on this device") }.onFailure { toast(it.message ?: "Could not save report") }
                    }
                },
                onDeleteHistory = { id ->
                    lifecycleScope.launch {
                        runCatching { ReportHistory.delete(applicationContext, id) }.onFailure { toast("Could not delete report") }
                    }
                },
                onShowPrivacy = { showDocument("Privacy policy", "privacy-policy.txt") },
                onShowLicenses = { showDocument("Open-source licenses", "licenses.txt") })
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        pendingExport?.let { outState.putString("pendingExport", it) }
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        TraceController.onResumed(this)
        updateScreenFlag(TraceStore.snapshot.value)
    }

    override fun onPause() {
        activityResumed = false
        TraceController.onPaused(this)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onPause()
    }

    override fun onDestroy() {
        if (isFinishing && !isChangingConfigurations) TraceController.onFinished()
        super.onDestroy()
    }

    private fun updateScreenFlag(snapshot: TraceSnapshot) {
        if (activityResumed && snapshot.phase.isActive && snapshot.config.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun copy(report: String) {
        val clip = ClipData.newPlainText("MTR report", report)
        if (Build.VERSION.SDK_INT >= 33) clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        if (Build.VERSION.SDK_INT < 33) toast("Report copied")
    }

    private fun share(report: String) {
        lifecycleScope.launch {
            runCatching {
                val uri = withContext(Dispatchers.IO) {
                    val dir = File(cacheDir, "shared-reports").apply { mkdirs() }
                    dir.listFiles().orEmpty().filter { System.currentTimeMillis() - it.lastModified() > 86_400_000 }.forEach(File::delete)
                    val file = File(dir, "mtr-${UUID.randomUUID()}.txt").apply { writeText(report, Charsets.UTF_8) }
                    FileProvider.getUriForFile(this@MainActivity, "$packageName.reports", file)
                }
                val intent = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "MTR - Multi Trace Route report")
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                intent.clipData = ClipData.newRawUri("MTR report", uri)
                startActivity(Intent.createChooser(intent, "Share MTR report"))
            }.onFailure { toast("Could not share the report: ${it.message}") }
        }
    }

    private fun showDocument(title: String, asset: String) {
        val text = runCatching { assets.open(asset).bufferedReader().use { it.readText() } }
            .getOrElse { toast("Document unavailable"); return }
        val padding = (24 * resources.displayMetrics.density).toInt()
        val view = TextView(this).apply {
            this.text = text; textSize = 15f; setTextIsSelectable(true)
            setPadding(padding, padding / 2, padding, padding)
        }
        AlertDialog.Builder(this).setTitle(title).setView(ScrollView(this).apply { addView(view) })
            .setPositiveButton("Close", null).show()
    }
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
