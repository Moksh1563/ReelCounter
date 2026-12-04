package com.reelcounter.app.service

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.pm.PackageInfoCompat
import com.reelcounter.app.data.TrackedApp
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Opt-in debug log that lets a user check detection on their own phone and send the result.
 *
 * Privacy: only structure (view ids, class names, bounds, flags) and counting decisions are
 * recorded. Callers must never pass screen text, content descriptions or fingerprint hashes.
 * App names are recorded only for Instagram, YouTube and payment apps; any other app appears as
 * "other".
 *
 * Thread safety: [log], [updateStatus] and [clear] may be called from any thread. The in-memory
 * ring is updated atomically through [MutableStateFlow.update]; file I/O runs on one background
 * thread, so the accessibility service's main thread never touches the disk.
 */
object DiagnosticsLog {
    private const val TAG = "DiagnosticsLog"

    /** Entries kept in memory for the diagnostics screen. */
    const val MAX_ENTRIES = 500

    /** The log file is cut to its newest half once it grows past this size. */
    const val MAX_FILE_BYTES = 1_000_000L

    /** Minimum time between two tree dumps for the same app. */
    const val TREE_DUMP_INTERVAL_MS = 10_000L

    private const val DIR = "diagnostics"
    private const val FILE = "log.txt"
    private const val EXPORT_DIR = "exports"
    private const val EXPORT_FILE = "reel_counter_diagnostics.txt"

    // Categories. Short, upper case, stable: they are grepped in exported logs.
    const val FEED = "FEED"
    const val SCROLL = "SCROLL"
    const val LANDING = "LANDING"
    const val FINGERPRINT = "FPRINT"
    const val COUNT = "COUNT"
    const val SESSION = "SESSION"
    const val TREE = "TREE"
    const val SERVICE = "SERVICE"
    const val WATCHER = "WATCHER"
    const val ERROR = "ERROR"

    /** One recorded event. [time] is epoch ms. */
    data class Entry(val time: Long, val category: String, val message: String)

    /**
     * What the tracking service is doing right now.
     * [lastFingerprint] is one of "read", "unreadable", "no page" or "-" (never the hash).
     */
    data class LiveStatus(
        val serviceRunning: Boolean = false,
        val frontApp: String? = null,
        val feedState: String = "-",
        val lastLanding: String = "-",
        val lastFingerprint: String = "-",
        val countedToday: Int = 0,
    )

    /** Recording switch; the app and the service set it from AppSettings.diagnostics. */
    @Volatile
    var enabled: Boolean = false

    @Volatile
    private var appContext: Context? = null

    private val _entries = MutableStateFlow<List<Entry>>(emptyList())

    /** The last [MAX_ENTRIES] entries, oldest first. */
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()

    private val _status = MutableStateFlow(LiveStatus())

    /** Live service status; updated whether or not recording is [enabled]. */
    val status: StateFlow<LiveStatus> = _status.asStateFlow()

    private val throttle = TreeDumpThrottle(TREE_DUMP_INTERVAL_MS)

    private val io: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "diagnostics-log").apply { isDaemon = true }
    }

    /** Remembers the application context; call once from Application.onCreate. */
    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** Records one event when [enabled]; otherwise does nothing. Never throws. */
    fun log(category: String, message: String) {
        if (!enabled) return
        val entry = Entry(System.currentTimeMillis(), category, message)
        _entries.update { DiagnosticsFormat.appendBounded(it, entry, MAX_ENTRIES) }
        val ctx = appContext ?: return
        val line = DiagnosticsFormat.formatLine(entry, ZoneId.systemDefault())
        submitSafely { appendToFile(logFile(ctx), line) }
    }

    /** Applies [transform] to the live status atomically. */
    fun updateStatus(transform: (LiveStatus) -> LiveStatus) {
        _status.update(transform)
    }

    /**
     * True at most once per [TREE_DUMP_INTERVAL_MS] per app, and only while [enabled].
     * Use it to rate-limit [describeTree] calls.
     */
    fun shouldDumpTree(app: TrackedApp, now: Long): Boolean = enabled && throttle.tryAcquire(app.name, now)

    /**
     * Dumps the structure of [root]'s subtree, depth first, at most [maxNodes] nodes: one line per
     * node with its view id entry, short class name, screen bounds, flags and child count.
     * Never reads text or content descriptions. Children obtained here are recycled here;
     * [root] stays owned (and recycled) by the caller.
     */
    fun describeTree(root: AccessibilityNodeInfo, maxNodes: Int = 250): String {
        val sb = StringBuilder()
        val owned = ArrayList<AccessibilityNodeInfo>()
        val stack = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        stack.addLast(root to 0)
        val bounds = Rect()
        var visited = 0
        try {
            sb.append("window ").append(root.packageName ?: "?").append('\n')
            while (stack.isNotEmpty() && visited < maxNodes) {
                val (node, depth) = stack.removeLast()
                visited++
                node.getBoundsInScreen(bounds)
                val childCount = node.childCount
                sb.append(
                    DiagnosticsFormat.nodeLine(
                        depth = depth,
                        className = node.className?.toString(),
                        viewId = node.viewIdResourceName,
                        left = bounds.left,
                        top = bounds.top,
                        right = bounds.right,
                        bottom = bounds.bottom,
                        scrollable = node.isScrollable,
                        visible = node.isVisibleToUser,
                        selected = node.isSelected,
                        childCount = childCount,
                    ),
                ).append('\n')
                val children = ArrayList<AccessibilityNodeInfo>(childCount)
                for (i in 0 until childCount) {
                    if (owned.size >= maxNodes) break
                    val child = try {
                        node.getChild(i)
                    } catch (e: Exception) {
                        null
                    } ?: continue
                    owned.add(child)
                    children.add(child)
                }
                // Reverse so the first child is visited first (document order).
                for (i in children.indices.reversed()) stack.addLast(children[i] to depth + 1)
            }
            if (stack.isNotEmpty()) sb.append("(truncated at ").append(maxNodes).append(" nodes)\n")
        } catch (e: Exception) {
            // Stale node or binder failure; keep what was read. No message: it could echo node data.
            sb.append("(scan stopped: ").append(e.javaClass.simpleName).append(")\n")
        } finally {
            for (n in owned) n.recycleCompat()
        }
        return sb.toString().trimEnd()
    }

    /** Empties the in-memory ring and deletes the log file. */
    fun clear() {
        _entries.value = emptyList()
        throttle.reset()
        val ctx = appContext ?: return
        submitSafely {
            val file = logFile(ctx)
            if (file.exists() && !file.delete()) Log.w(TAG, "Could not delete diagnostics log")
        }
    }

    /**
     * Writes a shareable copy of the log, preceded by a header (app, Android and device versions,
     * tracked apps' installed versions) to cacheDir/exports/reel_counter_diagnostics.txt, shared
     * through the app's FileProvider. Blocks until pending writes are done: call it off the main
     * thread. [enabledApps] holds [TrackedApp.name] values; empty means unknown.
     *
     * @throws IOException when the export cannot be written.
     */
    fun exportFile(context: Context, enabledApps: Set<String> = emptySet()): File {
        val ctx = context.applicationContext
        val task = io.submit<File> { writeExport(ctx, enabledApps) }
        return try {
            task.get()
        } catch (e: ExecutionException) {
            val cause = e.cause
            if (cause is IOException) throw cause
            throw IOException("Diagnostics export failed", cause ?: e)
        }
    }

    // ------------------------------------------------------------------ file I/O (io thread)

    private fun logFile(ctx: Context): File = File(File(ctx.filesDir, DIR), FILE)

    private fun submitSafely(block: () -> Unit) {
        try {
            io.execute {
                try {
                    block()
                } catch (e: Exception) {
                    Log.w(TAG, "Diagnostics file operation failed", e)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Diagnostics task rejected", e)
        }
    }

    private fun appendToFile(file: File, line: String) {
        file.parentFile?.mkdirs()
        file.appendText(line + "\n", Charsets.UTF_8)
        if (file.length() > MAX_FILE_BYTES) {
            val kept = DiagnosticsFormat.newestHalf(file.readText(Charsets.UTF_8))
            val tmp = File(file.parentFile, "$FILE.tmp")
            tmp.writeText(kept, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                tmp.delete()
                throw IOException("Could not rotate diagnostics log")
            }
        }
    }

    private fun writeExport(ctx: Context, enabledApps: Set<String>): File {
        val dir = File(ctx.cacheDir, EXPORT_DIR).apply { mkdirs() }
        val target = File(dir, EXPORT_FILE)
        val tmp = File(dir, "$EXPORT_FILE.tmp")
        try {
            tmp.bufferedWriter(Charsets.UTF_8).use { w ->
                w.write(header(ctx, enabledApps))
                val log = logFile(ctx)
                if (log.exists()) {
                    log.bufferedReader(Charsets.UTF_8).use { r -> r.copyTo(w) }
                } else {
                    w.write("(no entries recorded)\n")
                }
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) throw IOException("Could not move diagnostics export into place")
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
        return target
    }

    private fun header(ctx: Context, enabledApps: Set<String>): String {
        val pm = ctx.packageManager
        val zone = ZoneId.systemDefault()
        val sb = StringBuilder()
        sb.append("Reel Counter diagnostics\n")
        sb.append("Generated: ").append(DiagnosticsFormat.fullTime(System.currentTimeMillis(), zone)).append('\n')
        sb.append("App: ").append(versionOf(pm, ctx.packageName) ?: "unknown").append('\n')
        sb.append("Android: ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n")
        sb.append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
        sb.append("Recording: ").append(if (enabled) "on" else "off").append('\n')
        val s = _status.value
        sb.append("Status: service=").append(if (s.serviceRunning) "running" else "stopped")
            .append(" front=").append(s.frontApp ?: "-")
            .append(" feed=").append(s.feedState)
            .append(" landing=").append(s.lastLanding)
            .append(" fingerprint=").append(s.lastFingerprint)
            .append(" today=").append(s.countedToday).append('\n')
        sb.append("Tracked apps:\n")
        for (app in TrackedApp.entries) {
            val state = when {
                enabledApps.isEmpty() -> ""
                app.name in enabledApps -> " [enabled]"
                else -> " [disabled]"
            }
            for (pkg in app.packages) {
                sb.append("  ").append(app.displayName).append(state).append(' ').append(pkg).append(": ")
                    .append(versionOf(pm, pkg) ?: "not installed").append('\n')
            }
        }
        sb.append("----\n")
        return sb.toString()
    }

    /** "versionName (versionCode)", or null when the package is not installed or not visible. */
    private fun versionOf(pm: PackageManager, pkg: String): String? {
        val info = packageInfo(pm, pkg) ?: return null
        return "${info.versionName ?: "?"} (${PackageInfoCompat.getLongVersionCode(info)})"
    }

    @Suppress("DEPRECATION")
    private fun packageInfo(pm: PackageManager, pkg: String): PackageInfo? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
        } else {
            pm.getPackageInfo(pkg, 0)
        }
    } catch (e: PackageManager.NameNotFoundException) {
        null
    } catch (e: Exception) {
        Log.w(TAG, "Package lookup failed", e)
        null
    }
}

/** Android-free helpers behind [DiagnosticsLog], kept separate so JVM tests can cover them. */
internal object DiagnosticsFormat {
    private val FULL: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
    private val SHORT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")

    /** Indent for continuation lines of a multi-line message (tree dumps). */
    const val CONTINUATION = "    "

    /** [current] plus [item], dropping the oldest items so at most [max] remain. */
    fun <T> appendBounded(current: List<T>, item: T, max: Int): List<T> {
        require(max > 0) { "max must be positive" }
        val keep = minOf(current.size, max - 1)
        val result = ArrayList<T>(keep + 1)
        result.addAll(current.subList(current.size - keep, current.size))
        result.add(item)
        return result
    }

    /** "2026-11-26 10:15:30.123 [FEED] message"; later message lines are indented. */
    fun formatLine(entry: DiagnosticsLog.Entry, zone: ZoneId): String {
        val body = entry.message
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace("\n", "\n$CONTINUATION")
        return "${fullTime(entry.time, zone)} [${entry.category}] $body"
    }

    fun fullTime(epochMs: Long, zone: ZoneId): String = Instant.ofEpochMilli(epochMs).atZone(zone).format(FULL)

    fun shortTime(epochMs: Long, zone: ZoneId): String = Instant.ofEpochMilli(epochMs).atZone(zone).format(SHORT)

    /** The newest half of [text], starting at a line boundary; "" when there is no later line. */
    fun newestHalf(text: String): String {
        val newline = text.indexOf('\n', text.length / 2)
        return if (newline < 0) "" else text.substring(newline + 1)
    }

    /** One tree-dump line: structure only, never text. */
    fun nodeLine(
        depth: Int,
        className: String?,
        viewId: String?,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        scrollable: Boolean,
        visible: Boolean,
        selected: Boolean,
        childCount: Int,
    ): String {
        val sb = StringBuilder()
        repeat(depth) { sb.append("  ") }
        sb.append(className?.substringAfterLast('.')?.takeIf { it.isNotEmpty() } ?: "?")
        val entry = viewId?.substringAfter(":id/")?.takeIf { it.isNotEmpty() }
        if (entry != null) sb.append(" #").append(entry)
        sb.append(" [").append(left).append(',').append(top).append("][")
            .append(right).append(',').append(bottom).append(']')
        if (scrollable) sb.append(" scroll")
        if (visible) sb.append(" vis")
        if (selected) sb.append(" sel")
        sb.append(" c=").append(childCount)
        return sb.toString()
    }
}

/** Allows one action per key every [intervalMs]. Thread-safe. */
internal class TreeDumpThrottle(private val intervalMs: Long) {
    private val last = HashMap<String, Long>()

    @Synchronized
    fun tryAcquire(key: String, now: Long): Boolean {
        val prev = last[key]
        if (prev != null && now - prev in 0 until intervalMs) return false
        last[key] = now
        return true
    }

    @Synchronized
    fun reset() {
        last.clear()
    }
}
