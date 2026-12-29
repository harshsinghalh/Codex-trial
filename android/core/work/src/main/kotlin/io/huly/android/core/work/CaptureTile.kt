// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.work

import android.app.PendingIntent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class CaptureTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            label = "Quick capture"
            contentDescription = "Create an issue in Huly"
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun { capture() } else capture()
    }

    private fun capture() {
        val intent = captureIntent(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, flags))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

fun captureIntent(context: android.content.Context): android.content.Intent =
    android.content
        .Intent("io.huly.android.home.Capture")
        .setClassName(context, "io.huly.android.MainActivity")
        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
