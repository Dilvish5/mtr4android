// SPDX-License-Identifier: MIT
package cy.ionescu.mtr.storage

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import cy.ionescu.mtr.BuildConfig
import cy.ionescu.mtr.domain.TextReport
import cy.ionescu.mtr.domain.TraceSnapshot
import cy.ionescu.mtr.ui.SavedReport
import org.json.JSONObject

/** Explicitly saved reports only, in Android's non-backup private directory. */
object ReportHistory {
    private val lock = Mutex()
    private val mutable = MutableStateFlow<List<SavedReport>>(emptyList())
    val reports = mutable.asStateFlow()
    private fun directory(context: Context) = File(context.noBackupFilesDir, "reports").apply { mkdirs() }

    suspend fun refresh(context: Context) = withContext(Dispatchers.IO) { lock.withLock { read(context) } }

    suspend fun save(context: Context, snapshot: TraceSnapshot) = withContext(Dispatchers.IO) {
        lock.withLock {
            require(snapshot.startedAtEpochMs > 0) { "Start a trace before saving a report." }
            val id = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val time = DateTimeFormatter.ofPattern("dd MMM yyyy · HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(now))
            val report = TextReport.render(snapshot, appVersion = BuildConfig.VERSION_NAME)
            val json = JSONObject().apply {
                put("id", id); put("title", snapshot.config.host)
                put("subtitle", "${snapshot.config.protocol.name} · IPv${snapshot.ipVersion} · $time")
                put("report", report); put("savedAtEpochMs", now)
            }.toString().toByteArray(Charsets.UTF_8)
            require(json.size <= 512_000) { "The report is too large to save locally." }
            val atomic = AtomicFile(File(directory(context), "$id.json"))
            var out: java.io.FileOutputStream? = null
            try { out = atomic.startWrite(); out.write(json); atomic.finishWrite(out) }
            catch (e: Exception) { atomic.failWrite(out); throw e }
            read(context)
            mutable.value.drop(100).forEach { File(directory(context), "${it.id}.json").delete() }
            read(context)
        }
    }

    suspend fun delete(context: Context, id: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            require(runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false))
            AtomicFile(File(directory(context), "$id.json")).delete()
            read(context)
        }
    }

    private fun read(context: Context) {
        mutable.value = directory(context).listFiles().orEmpty().filter { it.extension == "json" && it.length() <= 512_000 }
            .sortedByDescending(File::lastModified).take(150).mapNotNull { file ->
                runCatching {
                    val o = JSONObject(AtomicFile(file).readFully().toString(Charsets.UTF_8))
                    val id = UUID.fromString(o.getString("id")).toString()
                    require(file.nameWithoutExtension == id)
                    SavedReport(id, o.getString("title").take(255), o.getString("subtitle").take(255),
                        o.getString("report"), o.getLong("savedAtEpochMs"))
                }.getOrNull()
            }.sortedByDescending { it.savedAtEpochMs }
    }
}
