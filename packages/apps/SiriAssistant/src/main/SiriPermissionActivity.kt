package com.ios27.siri

import android.app.Activity
import android.os.Bundle
import android.provider.Settings
import android.content.Intent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.view.Gravity
import android.graphics.Color

/** Collects dangerous/special permissions in Siri's own UID, then launches the overlay service. */
class SiriPermissionActivity : Activity() {
    private var requestingOverlay = false
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(32, 32, 32, 32); setBackgroundColor(Color.rgb(242, 242, 247)) }
        layout.addView(TextView(this).apply { text = "Siri needs microphone access for voice input and display-over-apps access for its floating interface. Camera access is optional and is only used when you request flashlight control."; textSize = 17f; setTextColor(Color.DKGRAY) })
        layout.addView(Button(this).apply { text = "Continue"; setOnClickListener { requestRequiredPermissions() } })
        setContentView(layout)
    }
    private fun requestRequiredPermissions() {
        if (!Settings.canDrawOverlays(this)) {
            requestingOverlay = true
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName")))
            return
        }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO, android.Manifest.permission.CAMERA), 71)
            return
        }
        startAssistant()
    }
    override fun onResume() {
        super.onResume()
        if (requestingOverlay) { requestingOverlay = false; if (Settings.canDrawOverlays(this)) requestRequiredPermissions() }
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 71 && grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) startAssistant()
    }
    private fun startAssistant() {
        if (!SiriConfig.load(this).enabled) { finish(); return }
        startForegroundService(Intent(this, SiriOverlayService::class.java))
        finish()
    }
}
