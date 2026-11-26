package com.reelcounter.app.ui.settings

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.room.withTransaction
import com.reelcounter.app.R
import com.reelcounter.app.data.AppDatabase
import com.reelcounter.app.data.Days
import com.reelcounter.app.data.ReelRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** Outcome of [CsvImporter.import]. */
data class ImportResult(
    val viewsAdded: Int,
    val sessionsAdded: Int,
    val duplicatesSkipped: Int,
    val badLines: Int,
)

/**
 * Restores a CSV written by [CsvExporter], so history survives a reinstall.
 *
 * Importing is idempotent: rows already in the database are skipped. The export stores
 * times to the second, so rows are matched on app + epoch second (views) or app + start
 * second (sessions). Several reels can legitimately share one timestamp (one landing may
 * record more than one), so views are deduplicated as a multiset: a key that appears
 * n times in the file and m times in the database adds max(0, n - m) rows.
 *
 * All inserts run in one Room transaction (ReelRepository's own transactions nest inside
 * it), so a failure part way leaves the database unchanged.
 */
object CsvImporter {
    private const val TAG = "CsvImporter"
    private const val MS_PER_SECOND = 1_000L

    /**
     * Reads [uri], parses it with [CsvFormat] and inserts the rows not already stored.
     *
     * @throws IllegalArgumentException if the file is not a Reel Counter export.
     * @throws IOException if the file cannot be opened or read.
     */
    suspend fun import(context: Context, uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        val parsed = readAndParse(context, uri)
        val repo = ReelRepository.get(context)
        val db = AppDatabase.get(context)
        try {
            db.withTransaction {
                val existingViews = repo.dao.getAllViews()
                    .groupingBy { key(it.app, it.timestamp) }.eachCount()
                val existingSessions = repo.dao.getAllSessions()
                    .mapTo(HashSet()) { key(it.app, it.startTime) }

                val seenInFile = HashMap<String, Int>()
                var viewsAdded = 0
                var duplicates = 0
                for (v in parsed.views) {
                    val k = key(v.app.name, v.timestamp)
                    val n = (seenInFile[k] ?: 0) + 1
                    seenInFile[k] = n
                    if (n <= (existingViews[k] ?: 0)) {
                        duplicates++
                    } else {
                        repo.recordReel(v.app, v.timestamp)
                        viewsAdded++
                    }
                }

                var sessionsAdded = 0
                for (s in parsed.sessions) {
                    // add() is false for rows already stored and for repeats within the file.
                    if (existingSessions.add(key(s.app.name, s.start))) {
                        repo.recordSession(s.app, s.start, s.end, reelCount = 0)
                        sessionsAdded++
                    } else {
                        duplicates++
                    }
                }
                ImportResult(viewsAdded, sessionsAdded, duplicates, parsed.badLines)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Import failed while writing rows", e)
            throw e
        }
    }

    /** One user-facing line describing [result], built from strings_import.xml. */
    fun summary(context: Context, result: ImportResult): String {
        val res = context.resources
        val parts = mutableListOf<String>()
        parts += if (result.viewsAdded == 0 && result.sessionsAdded == 0) {
            res.getString(R.string.import_nothing_new)
        } else {
            res.getString(R.string.import_done, result.viewsAdded, result.sessionsAdded)
        }
        if (result.duplicatesSkipped > 0 && (result.viewsAdded > 0 || result.sessionsAdded > 0)) {
            parts += res.getQuantityString(
                R.plurals.import_duplicates, result.duplicatesSkipped, result.duplicatesSkipped,
            )
        }
        if (result.badLines > 0) {
            parts += res.getQuantityString(R.plurals.import_bad_lines, result.badLines, result.badLines)
        }
        return parts.joinToString(". ")
    }

    private fun readAndParse(context: Context, uri: Uri): ParseResult {
        val stream = try {
            context.contentResolver.openInputStream(uri)
        } catch (e: Exception) {
            Log.w(TAG, "Could not open import file", e)
            throw IOException("Could not open the file", e)
        } ?: throw IOException("Could not open the file")
        return stream.bufferedReader(Charsets.UTF_8).useLines { lines ->
            CsvFormat.parse(lines, Days.zone())
        }
    }

    private fun key(app: String, epochMs: Long): String =
        app + "@" + Math.floorDiv(epochMs, MS_PER_SECOND)
}
