package com.pangya.overlay

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings

class MainActivity : Activity() {

    private val REQ_OVERLAY = 1001
    private val REQ_PROJECTION = 1002
    private var askedOverlay = false
    private var askedProjection = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        checkOverlayPermission()
    }

    override fun onResume() {
        super.onResume()
        if (Settings.canDrawOverlays(this) && !askedProjection) {
            askedProjection = true
            requestProjection()
        }
    }

    private fun checkOverlayPermission() {
        if (!Settings.canDrawOverlays(this) && !askedOverlay) {
            askedOverlay = true
            startActivityForResult(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                ),
                REQ_OVERLAY
            )
        }
    }

    private fun requestProjection() {
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(mgr.createScreenCaptureIntent(), REQ_PROJECTION)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_OVERLAY) {
            checkOverlayPermission()
            return
        }
        if (requestCode == REQ_PROJECTION && resultCode == RESULT_OK && data != null) {
            val capture = Intent(this, ScreenCaptureService::class.java).apply {
                putExtra("resultCode", resultCode)
                putExtra("data", data)
            }
            startForegroundService(capture)
            startService(Intent(this, OverlayService::class.java))
            finish()
        }
    }
}
