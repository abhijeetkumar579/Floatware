package com.example.floatingbrowser

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast

/**
 * Invisible trampoline used by the Quick Settings tile when it cannot start the
 * service directly (e.g. the overlay permission is missing). It either guides the
 * user to the overlay permission screen or starts the floating browser, then closes.
 */
class LaunchActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(
                this,
                "Turn on \"Display over other apps\" for Floating Browser, then tap the tile again.",
                Toast.LENGTH_LONG
            ).show()
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } else {
            startForegroundService(FloatingBrowserService.showIntent(this, null))
        }
        finish()
    }
}
