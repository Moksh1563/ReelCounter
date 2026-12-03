package com.reelcounter.app.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import android.widget.Toast
import com.reelcounter.app.R

/**
 * Quick Settings tile to pause Reel Counter in one tap, for UPI / banking apps that refuse to run
 * while any accessibility service is on. On: tapping turns the service off. Off: tapping opens
 * Accessibility settings, where the user turns it back on. When it was switched off automatically
 * for a payment app and Reel Counter holds WRITE_SECURE_SETTINGS, tapping turns it back on directly.
 */
class PauseTileService : TileService() {

    /** Switched on in Accessibility settings AND actually running (not just ticked, e.g. after a kill). */
    private fun isLive(): Boolean = ServiceStatus.isEnabled(this) && ServiceStatus.running.value

    override fun onStartListening() {
        super.onStartListening()
        render(on = isLive())
    }

    override fun onClick() {
        super.onClick()
        if (isLive() && ServiceStatus.pauseTracking()) {
            render(on = false)
            Toast.makeText(this, R.string.pause_done, Toast.LENGTH_LONG).show()
        } else if (PaymentPauser.isPaused(this) && PaymentPauser.canWriteSecureSettings(this) && PaymentPauser.resume(this)) {
            render(on = true)
        } else {
            openAccessibilitySettings()
        }
    }

    private fun render(on: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.pause_tile_label)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = getString(if (on) R.string.pause_tile_on else R.string.pause_tile_off)
        }
        tile.updateTile()
    }

    private fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pending = PendingIntent.getActivity(
                    this,
                    0,
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                startActivityAndCollapse(pending)
            } else {
                // The PendingIntent overload only exists from API 34; below that this is the only way.
                startLegacy(intent)
            }
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "No accessibility settings screen", e)
        } catch (e: SecurityException) {
            Log.w(TAG, "Not allowed to open accessibility settings", e)
        } catch (e: UnsupportedOperationException) {
            Log.w(TAG, "Tile can't start activities here", e)
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun startLegacy(intent: Intent) {
        startActivityAndCollapse(intent)
    }

    private companion object {
        const val TAG = "PauseTileService"
    }
}
