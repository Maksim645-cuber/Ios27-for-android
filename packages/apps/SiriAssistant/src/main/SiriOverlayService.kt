package com.ios27.siri

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.WindowManager
import android.provider.Settings
import android.widget.Toast
import java.util.Locale

class SiriOverlayService : Service(), TextToSpeech.OnInitListener {
    private var view: SiriEdgeGlowView? = null
    private var speech: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private lateinit var windowManager: WindowManager
    private val configReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            val cfg = SiriConfig.load(this@SiriOverlayService)
            if (!cfg.enabled) stopSelf()
            else if (cfg.wakeWord && view != null) startListening(false)
            else if (!cfg.wakeWord && wakeListening) { wakeListening = false; speech?.cancel(); view?.showResponse("Wake phrase listening is off") }
        }
    }

    override fun onCreate() {
        super.onCreate(); windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        tts = TextToSpeech(this, this); createChannel()
        val filter = android.content.IntentFilter("com.ios27.siri.CONFIG_CHANGED")
        registerConfigReceiver(filter)
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val cfg = SiriConfig.load(this)
        if (!cfg.enabled) { stopSelf(); return START_NOT_STICKY }
        if (intent?.action == ACTION_SIDE_BUTTON && !cfg.sideButton) return START_NOT_STICKY
        startForeground(27, notification())
        if (!Settings.canDrawOverlays(this)) { Toast.makeText(this, "Allow display over other apps for Siri", Toast.LENGTH_LONG).show(); stopSelf(); return START_NOT_STICKY }
        showOverlay(); return START_NOT_STICKY
    }
    private fun showOverlay() {
        if (view != null) return
        val overlay = SiriEdgeGlowView(this, ::submitPrompt, { startListening(true) }, ::stopSelf)
        view = overlay
        val type = overlayWindowType()
        val params = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            type, WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT).apply {
                softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                gravity = android.view.Gravity.TOP or android.view.Gravity.START
                if (Build.VERSION.SDK_INT >= 31 && !reduceTransparencyRequested()) {
                    flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                    setBlurBehindRadius(32)
                }
            }
        try {
            windowManager.addView(overlay, params); overlay.input.requestFocus()
            if (SiriConfig.load(this).wakeWord) startListening(false)
        } catch (_: Exception) { stopSelf() }
    }
    @Suppress("DEPRECATION")
    private fun registerConfigReceiver(filter: android.content.IntentFilter) {
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(configReceiver, filter, "com.ios27.siri.permission.CONTROL", null, RECEIVER_EXPORTED)
        else registerReceiver(configReceiver, filter, "com.ios27.siri.permission.CONTROL", null)
    }

    private fun reduceTransparencyRequested(): Boolean = try {
        org.json.JSONObject(Settings.Secure.getString(contentResolver, "ios27_ui_preferences") ?: "{}")
            .optBoolean("reduce_transparency", false)
    } catch (_: Exception) { false }

    @Suppress("DEPRECATION")
    private fun overlayWindowType(): Int = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE

    private fun submitPrompt(prompt: String) {
        val ui = view ?: return
        ui.showResponse("Thinking…")
        SiriAiClient(this) { SiriConfig.load(this) }.askAsync(prompt) { result, error ->
            ui.post {
                if (error != null) { ui.showResponse(error.message ?: "Siri could not reach the AI service"); speak(error.message ?: "I could not complete that request."); return@post }
                val answer = result ?: return@post
                var finalText = answer.reply
                val action = answer.action
                if (action != null) {
                    val execution = try { SystemActionExecutor(this, { SiriConfig.load(this).capabilities }).execute(action) }
                    catch (e: SecurityException) { "Permission is required to perform that action" }
                    catch (e: Exception) { "Action could not be completed: ${e.message ?: "unavailable"}" }
                    finalText = listOf(finalText, execution).filter { it.isNotBlank() }.joinToString("\n")
                }
                if (finalText.isBlank()) finalText = "I don't have a response for that yet."
                ui.showResponse(finalText); speak(finalText)
            }
        }
    }
    private var wakeListening = false
    private fun startListening(manual: Boolean = true) {
        wakeListening = !manual
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { view?.showResponse("Speech recognition is not available on this device"); return }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            view?.showResponse("Allow microphone access in Settings to use voice input"); return
        }
        try {
            if (speech == null) speech = SpeechRecognizer.createSpeechRecognizer(this).also { recognizer ->
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: android.os.Bundle?) { view?.setListeningText("Listening…") }
                    override fun onResults(results: android.os.Bundle?) {
                        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        if (wakeListening) {
                            val phrase = text.lowercase(Locale.ROOT)
                            val marker = phrase.indexOf("hey siri")
                            if (marker >= 0) {
                                val command = text.substring(marker + "hey siri".length).trim().trimStart(',', ' ', '.')
                                if (command.isNotBlank()) submitPrompt(command) else { view?.setListeningText("Hey Siri — go ahead"); startListening(false) }
                            } else startListening(false)
                        } else if (text.isNotBlank()) { view?.setListeningText(text); submitPrompt(text) }
                        else view?.showResponse("I didn't hear anything")
                    }
                    override fun onError(error: Int) {
                        if (wakeListening && SiriConfig.load(this@SiriOverlayService).wakeWord && error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                            view?.postDelayed({ if (SiriConfig.load(this@SiriOverlayService).wakeWord) startListening(false) }, 700)
                        } else view?.showResponse("Speech recognition failed (code $error)")
                    }
                    override fun onBeginningOfSpeech() {}; override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}; override fun onEndOfSpeech() {}
                    override fun onPartialResults(partialResults: android.os.Bundle?) {
                        partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { view?.setListeningText(it) }
                    }
                    override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
                })
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag()).putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            speech?.startListening(intent)
        } catch (e: Exception) { view?.showResponse("Voice input unavailable: ${e.message ?: "recognizer error"}") }
    }
    private fun speak(text: String) {
        val cfg = SiriConfig.load(this)
        if (!cfg.ttsEnabled) return
        val engine = tts ?: return
        engine.setSpeechRate(cfg.ttsRate.coerceIn(0.5f, 2.0f))
        engine.setPitch(cfg.ttsPitch.coerceIn(0.5f, 2.0f))
        val locale = if (cfg.ttsLanguage.equals("system", true)) Locale.getDefault() else Locale.forLanguageTag(cfg.ttsLanguage)
        if (engine.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) engine.language = locale
        else engine.language = Locale.getDefault()
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ios27-siri-${System.currentTimeMillis()}")
    }
    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val cfg = SiriConfig.load(this)
            val locale = if (cfg.ttsLanguage.equals("system", true)) Locale.getDefault() else Locale.forLanguageTag(cfg.ttsLanguage)
            tts?.language = if ((tts?.isLanguageAvailable(locale) ?: TextToSpeech.LANG_NOT_SUPPORTED) >= TextToSpeech.LANG_AVAILABLE) locale else Locale.getDefault()
        }
    }
    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(
            NotificationChannel("ios27_siri", "Siri Assistant", NotificationManager.IMPORTANCE_LOW))
    }
    private fun notification(): Notification {
        val open = android.app.PendingIntent.getActivity(this, 27, Intent(this, SiriPermissionActivity::class.java),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "ios27_siri") else @Suppress("DEPRECATION") Notification.Builder(this)
        return builder.setContentTitle("Siri is ready")
            .setContentText("Tap to open the assistant")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(open)
            .setAutoCancel(false)
            .build()
    }
    override fun onDestroy() {
        try { unregisterReceiver(configReceiver) } catch (_: Exception) {}
        speech?.destroy(); speech = null; tts?.stop(); tts?.shutdown(); tts = null
        view?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }; view = null
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object { const val ACTION_SIDE_BUTTON = "com.ios27.siri.action.SIDE_BUTTON" }
}
