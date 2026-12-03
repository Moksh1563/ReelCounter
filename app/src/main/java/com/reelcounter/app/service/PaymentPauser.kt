package com.reelcounter.app.service

import android.Manifest
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.util.Log
import androidx.core.content.edit
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Switches Reel Counter's accessibility service off while a payment (UPI) app is open, and back
 * on afterwards, by editing Android's list of enabled accessibility services. Needs
 * WRITE_SECURE_SETTINGS, which only adb can grant (install.ps1 does). Without it nothing here
 * changes any setting.
 */
object PaymentPauser {
    private const val TAG = "PaymentPauser"
    private const val PREFS = "payment_pause"
    private const val KEY_PAUSED_AT = "paused_at"
    private const val KEY_PACKAGE = "package"
    const val WORK_NAME = "payment_resume"

    /** How often [ResumeWorker] checks whether the payment app is still in front. */
    const val RESUME_POLL_MS = 10_000L

    fun canWriteSecureSettings(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** Usage access lets [ResumeWorker] see which app is in front, so it can switch back on at once. */
    fun hasUsageAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun isPaused(ctx: Context): Boolean = pausedAt(ctx) > 0L

    /** When the last automatic pause started; 0 when not paused. */
    fun pausedAt(ctx: Context): Long = prefs(ctx).getLong(KEY_PAUSED_AT, 0L)

    /**
     * Turns the service off for [paymentPackage] and schedules the check that turns it back on.
     * Returns false (and changes nothing) without the permission.
     */
    fun pause(ctx: Context, paymentPackage: String): Boolean {
        val app = ctx.applicationContext
        prefs(app).edit(commit = true) {
            putLong(KEY_PAUSED_AT, System.currentTimeMillis())
            putString(KEY_PACKAGE, paymentPackage)
        }
        val ok = writeEnabledServices(app) { current -> AccessibilityServicesList.without(current, ourComponent(app)) }
        if (!ok) {
            clear(app)
            return false
        }
        scheduleCheck(app, ExistingWorkPolicy.REPLACE)
        return true
    }

    /**
     * Turns the service back on and forgets the pause. [cancelWork] is false when called from the
     * resume check itself. Returns false when the permission is missing.
     */
    fun resume(ctx: Context, cancelWork: Boolean = true): Boolean {
        val app = ctx.applicationContext
        val ok = writeEnabledServices(app) { current -> AccessibilityServicesList.with(current, ourComponent(app)) } &&
            putAccessibilityEnabled(app)
        if (ok) {
            clear(app)
            if (cancelWork) WorkManager.getInstance(app).cancelUniqueWork(WORK_NAME)
        }
        return ok
    }

    /** The service is running again (turned on by us or by the user): the pause is over. */
    fun onServiceRunning(ctx: Context) {
        if (!isPaused(ctx)) return
        clear(ctx.applicationContext)
        WorkManager.getInstance(ctx.applicationContext).cancelUniqueWork(WORK_NAME)
    }

    /**
     * App start: a pause older than [PaymentPausePolicy.MAX_PAUSE_MS] (or from a clock that went
     * back) is ended now; a recent one gets its resume check scheduled again if it was lost.
     */
    fun checkOnStart(ctx: Context) {
        val at = pausedAt(ctx)
        if (at <= 0L) return
        if (System.currentTimeMillis() - at !in 0 until PaymentPausePolicy.MAX_PAUSE_MS) {
            resume(ctx)
        } else {
            scheduleCheck(ctx.applicationContext, ExistingWorkPolicy.KEEP)
        }
    }

    /** Runs [ResumeWorker] after [RESUME_POLL_MS]. */
    fun scheduleCheck(ctx: Context, policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<ResumeWorker>()
            .setInitialDelay(RESUME_POLL_MS, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(ctx.applicationContext).enqueueUniqueWork(WORK_NAME, policy, request)
    }

    private fun ourComponent(ctx: Context): String = ComponentName(ctx, ReelTrackerService::class.java).flattenToString()

    private fun writeEnabledServices(ctx: Context, edit: (String?) -> String): Boolean = try {
        val resolver = ctx.contentResolver
        val current = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, edit(current))
    } catch (e: SecurityException) {
        Log.w(TAG, "Not allowed to change accessibility services (permission revoked?)", e)
        false
    }

    private fun putAccessibilityEnabled(ctx: Context): Boolean = try {
        Settings.Secure.putInt(ctx.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
    } catch (e: SecurityException) {
        Log.w(TAG, "Not allowed to switch accessibility on (permission revoked?)", e)
        false
    }

    private fun clear(ctx: Context) {
        prefs(ctx).edit(commit = true) { clear() }
    }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
