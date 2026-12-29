package dev.flash.capsule

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService

const val QUICK = "dev.flash.capsule.QUICK"

class QuickTile : TileService() {
    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun { open() } else open()
    }

    @Suppress("DEPRECATION")
    private fun open() {
        val intent = Intent(this, PanelActivity::class.java)
            .setAction(QUICK).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            // API 29–33 has no PendingIntent overload.
            @Suppress("StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }
}
