package com.noop.ble

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.noop.ui.NoopPrefs

/** Restores the user-enabled BLE foreground service after a normal device boot. */
class WhoopConnectionBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (!NoopPrefs.currentTermsAccepted(context)) return
        if (!NoopPrefs.backgroundConnection(context)) return
        if (NoopPrefs.userDisconnected(context)) return
        if (NoopPrefs.lastDevice(context) == null) return

        try {
            WhoopConnectionService.restoreAfterBoot(context)
        } catch (error: Exception) {
            Log.e("NOOP", "Couldn't request strap-service restoration after boot", error)
        }
    }
}
