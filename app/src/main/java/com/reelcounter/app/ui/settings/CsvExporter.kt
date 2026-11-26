package com.reelcounter.app.ui.settings

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.reelcounter.app.R
import com.reelcounter.app.data.Days
import com.reelcounter.app.data.ReelRepository
import com.reelcounter.app.data.ReelView
import com.reelcounter.app.data.TrackedApp
import com.reelcounter.app.data.WatchSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.format.DateTimeFormatter

/**
 * Writes every reel view and watch session into one CSV under cacheDir/exports/
 * (shared through the FileProvider declared in the manifest, see res/xml/file_paths.xml).
 *
 * Columns: type,app,feed,day,hour,start,end,duration_seconds,reel_count
 *   type = "reel" for a single reel view (start = when it came on screen)
 *   type = "session" for a continuous stretch of watching
 */
object CsvExporter {
    private const val DIR = "exports"
    private const val FILE = "reel_counter_export.csv"
    private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX")

    suspend fun export(context: Context): File = withContext(Dispatchers.IO) {
        val repo = ReelRepository.get(context)
        val views = repo.dao.getAllViews()
        val sessions = repo.dao.getAllSessions()

        val dir = File(context.cacheDir, DIR).apply { mkdirs() }
        // Drop older exports (and any leftover temp files) so the cache doesn't accumulate.
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, FILE)
        // Write to a temp file first so a failed write never leaves a truncated export.
        val tmp = File(dir, "$FILE.tmp")
        try {
            writeCsv(tmp, views, sessions)
            if (!tmp.renameTo(file)) throw IOException("Could not move export into place")
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
        file
    }

    private fun writeCsv(target: File, views: List<ReelView>, sessions: List<WatchSession>) {
        target.bufferedWriter().use { w ->
            w.write("type,app,feed,day,hour,start,end,duration_seconds,reel_count")
            w.newLine()
            views.forEach { v ->
                val app = TrackedApp.fromName(v.app)
                w.write(
                    row(
                        "reel",
                        app?.displayName ?: v.app,
                        app?.feedName ?: "",
                        v.day,
                        v.hour.toString(),
                        time(v.timestamp),
                        "",
                        "",
                        "1",
                    )
                )
                w.newLine()
            }
            // A session's reel count is the reels actually recorded during it (revisits never are).
            val viewTimesByApp = views.groupBy({ it.app }, { it.timestamp })
            sessions.forEach { s ->
                val app = TrackedApp.fromName(s.app)
                val recorded = viewTimesByApp[s.app].orEmpty().count { it in s.startTime..s.endTime }
                w.write(
                    row(
                        "session",
                        app?.displayName ?: s.app,
                        app?.feedName ?: "",
                        s.day,
                        Days.hourOf(s.startTime).toString(),
                        time(s.startTime),
                        time(s.endTime),
                        ((s.endTime - s.startTime) / 1000L).toString(),
                        recorded.toString(),
                    )
                )
                w.newLine()
            }
        }
    }

    /** A chooser intent that shares [file] as text/csv with read permission granted. */
    fun shareIntent(context: Context, file: File, chooserTitle: String): Intent {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.ui_export_subject))
            clipData = ClipData.newRawUri(FILE, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, chooserTitle).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    private fun time(epochMs: Long): String =
        Instant.ofEpochMilli(epochMs).atZone(Days.zone()).format(TIME)

    private fun row(vararg cells: String): String = cells.joinToString(",") { escape(it) }

    private fun escape(cell: String): String =
        if (cell.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + cell.replace("\"", "\"\"") + "\""
        } else {
            cell
        }
}
