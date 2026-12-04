package com.reelcounter.app.service

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.util.Log

/**
 * Switches Reel Counter's own accessibility service on or off by editing Android's list of
 * enabled accessibility services. Other services in the list are never touched. Needs
 * WRITE_SECURE_SETTINGS, which only adb can grant (install.ps1 does).
 */
object AccessibilityToggle {
    private const val TAG = "AccessibilityToggle"

    /** Returns false (having changed nothing it was not allowed to) when the permission is missing. */
    fun setEnabled(ctx: Context, on: Boolean): Boolean {
        val app = ctx.applicationContext
        val ours = ourComponent(app)
        return if (on) {
            writeEnabledServices(app) { AccessibilityServicesList.with(it, ours) } && putAccessibilityEnabled(app)
        } else {
            writeEnabledServices(app) { AccessibilityServicesList.without(it, ours) }
        }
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
}
