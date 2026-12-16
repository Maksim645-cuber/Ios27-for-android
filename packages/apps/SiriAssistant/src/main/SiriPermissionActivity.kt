package com.ios27.siri

import android.app.Activity
import android.os.Bundle
import android.provider.Settings
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Collects microphone and overlay permissions in Siri's own UID; camera remains optional and on-demand. */
class SiriPermissionActivity : Activity() {
    private var requestingOverlay = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(242, 242, 247)
        window.navigationBarColor = Color.rgb(242, 242, 247)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        val background = Color.rgb(242, 242, 247)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(20), dp(22), dp(26))
            setBackgroundColor(background)
        }
        val scroll = ScrollView(this).apply { fillViewport = true }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(body)
        body.addView(TextView(this).apply {
            text = "Siri & Intelligence"
            textSize = 30f
            setTextColor(Color.rgb(25, 26, 32))
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(16), 0, dp(8))
        })
        body.addView(TextView(this).apply {
            text = "A little setup, then you’re ready."
            textSize = 16f
            setTextColor(Color.rgb(95, 97, 106))
            setPadding(0, 0, 0, dp(22))
        })
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(20).toFloat() }
            elevation = dp(1).toFloat()
        }
        card.addView(section("Microphone", "Used only when you tap the microphone or enable wake listening while the assistant is open."))
        card.addView(divider())
        card.addView(section("Display over other apps", "Lets the assistant appear above your current screen. Android will ask you to grant this special access."))
        card.addView(divider())
        card.addView(section("Camera access", "Not requested during setup. It is only needed if you explicitly enable flashlight control."))
        body.addView(card)
        val continueButton = Button(this).apply {
            text = "Continue"
            isAllCaps = false
            textSize = 16f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply { setColor(Color.rgb(10, 132, 255)); cornerRadius = dp(16).toFloat() }
            setOnClickListener {
                performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
                requestRequiredPermissions()
            }
        }
        body.addView(continueButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54)).apply { topMargin = dp(22) })
        body.addView(TextView(this).apply {
            text = "You can change these permissions any time in Android Settings."
            textSize = 13f
            setTextColor(Color.rgb(105, 107, 116))
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(14), dp(8), dp(8))
        })
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun section(title: String, detail: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(TextView(this@SiriPermissionActivity).apply {
            text = title; textSize = 16f; setTextColor(Color.rgb(28, 29, 35)); setTypeface(typeface, Typeface.BOLD)
        })
        addView(TextView(this@SiriPermissionActivity).apply {
            text = detail; textSize = 14f; setTextColor(Color.rgb(95, 97, 106)); setPadding(0, dp(5), 0, dp(10))
        })
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(0xff8e8e93.toInt()); alpha = .18f
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
            topMargin = dp(4); bottomMargin = dp(12)
        }
    }

    private fun requestRequiredPermissions() {
        if (!Settings.canDrawOverlays(this)) {
            requestingOverlay = true
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName")))
            return
        }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), REQUEST_MICROPHONE)
            return
        }
        startAssistant()
    }

    override fun onResume() {
        super.onResume()
        if (requestingOverlay) {
            requestingOverlay = false
            if (Settings.canDrawOverlays(this)) requestRequiredPermissions()
            else Toast.makeText(this, "Display-over-apps access is needed to show the Siri overlay", Toast.LENGTH_LONG).show()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_MICROPHONE) return
        if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) startAssistant()
        else Toast.makeText(this, "Microphone access is required for voice input; you can still grant it later in Settings", Toast.LENGTH_LONG).show()
    }

    private fun startAssistant() {
        if (!SiriConfig.load(this).enabled) { finish(); return }
        startForegroundService(Intent(this, SiriOverlayService::class.java))
        finish()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()

    companion object { private const val REQUEST_MICROPHONE = 71 }
}
