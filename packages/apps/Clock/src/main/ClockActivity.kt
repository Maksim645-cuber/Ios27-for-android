package com.ios27.clock

import android.app.Activity
import android.app.AlarmClock
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.CountDownTimer
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

class ClockActivity : Activity() {
    private lateinit var content: LinearLayout
    private lateinit var title: TextView
    private var tab = "World Clock"
    private val prefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }
    private var timer: CountDownTimer? = null
    private var timerRunning = false
    private var timerDeadline = 0L
    private var timerRemaining = 0L
    private var timerDuration = 0L
    private var stopwatchStart = 0L
    private var stopwatchRunning = false
    private var accentColor = Color.rgb(10, 132, 255)
    private var textColor = Color.WHITE
    private var fontStyle = "system"
    private var fontWeight = 300
    private val uiPreferences by lazy { try { JSONObject(Settings.Secure.getString(contentResolver, "ios27_ui_preferences") ?: "{}") } catch (_: Exception) { JSONObject() } }
    private val reduceMotion get() = uiPreferences.optBoolean("reduce_motion", false)
    private val reduceTransparency get() = uiPreferences.optBoolean("reduce_transparency", false)
    private val increaseContrast get() = uiPreferences.optBoolean("increase_contrast", false)
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val worldClockTimeViews = mutableListOf<Pair<TextView, DateTimeFormatter>>()
    private var stopwatchDisplay: TextView? = null
    private var timerDisplay: TextView? = null
    private val ticker = object : Runnable {
        override fun run() {
            when (tab) {
                "World Clock" -> worldClockTimeViews.forEach { (view, formatter) -> view.text = formatter.format(Instant.now()) }
                "Stopwatch" -> if (stopwatchRunning) stopwatchDisplay?.text = formatTime(SystemClock.elapsedRealtime() - stopwatchStart)
                "Appearance" -> updateAppearanceClock()
            }
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_clock)
        content = findViewById(R.id.clockContent)
        title = findViewById(R.id.clockTitle)
        loadAppearance()
        stopwatchRunning = prefs.getBoolean("stopwatch_running", false)
        stopwatchStart = prefs.getLong("stopwatch_started_at", 0L)
        if (stopwatchRunning && stopwatchStart > SystemClock.elapsedRealtime()) {
            stopwatchRunning = false
            prefs.edit().putBoolean("stopwatch_running", false).putLong("stopwatch_elapsed", 0L).apply()
        }
        loadTimerState()
        buildTabs()
        render()
        if (timerRunning && timerRemaining > 0) beginLocalTimer(timerRemaining, false)
        handler.post(ticker)
    }

    private fun buildTabs() {
        val host: LinearLayout = findViewById(R.id.clockTabs)
        listOf("World Clock", "Alarms", "Stopwatch", "Timer", "Appearance").forEach { name ->
            host.addView(Button(this).apply {
                text = name; isAllCaps = false; textSize = 13f; setTextColor(Color.WHITE)
                backgroundTintList = android.content.res.ColorStateList.valueOf(if (name == tab) accentColor else 0xff292a30.toInt())
                setOnClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
                    tab = name; title.text = name; render()
                }
            })
        }
    }

    private fun render() {
        content.animate().cancel()
        content.alpha = if (reduceMotion) 1f else 0.72f
        content.removeAllViews()
        worldClockTimeViews.clear(); stopwatchDisplay = null; timerDisplay = null
        title.text = tab
        when (tab) {
            "World Clock" -> renderWorldClocks()
            "Alarms" -> renderAlarms()
            "Stopwatch" -> renderStopwatch()
            "Timer" -> renderTimer()
            else -> renderAppearance()
        }
        if (!reduceMotion) content.animate().alpha(1f).setDuration(160L).start() else content.alpha = 1f
    }

    private fun renderWorldClocks() {
        val zones = selectedZones()
        val now = Instant.now()
        zones.forEach { zoneId ->
            val zone = try { ZoneId.of(zoneId) } catch (_: Exception) { ZoneId.of("UTC") }
            val card = card()
            card.addView(text(zone.id.replace('_', ' '), 17, false))
            val timeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.getDefault()).withZone(zone)
            val timeView = text(timeFormatter.format(now), 34, true).apply { setTextColor(textColor); typeface = clockTypeface() }
            worldClockTimeViews.add(timeView to timeFormatter)
            card.addView(timeView)
            card.addView(text(DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.getDefault()).withZone(zone).format(now), 14, false))
            card.setOnLongClickListener {
                AlertDialog.Builder(this).setTitle("Remove ${zone.id}?")
                    .setMessage("Remove this city from World Clock?")
                    .setPositiveButton("Remove") { _, _ ->
                        val next = selectedZones().toMutableSet().apply { remove(zoneId) }
                        prefs.edit().putStringSet("zones", next).apply(); render()
                    }.setNegativeButton("Cancel", null).show()
                true
            }
            content.addView(card)
        }
        content.addView(button("＋ Add City") { showZonePicker() })
    }

    private fun showZonePicker() {
        val existing = selectedZones().toSet()
        val available = ZoneId.getAvailableZoneIds().filterNot { it in existing }.sorted()
        if (available.isEmpty()) { toast("All available zones have already been added"); return }
        AlertDialog.Builder(this).setTitle("Add World Clock").setItems(available.toTypedArray()) { _, index ->
            prefs.edit().putStringSet("zones", (existing + available[index]).toSet()).apply(); render()
        }.setNegativeButton("Cancel", null).show()
    }

    private fun selectedZones(): List<String> = prefs.getStringSet("zones", DEFAULT_ZONES)?.toList()?.sorted().orEmpty()

    private fun renderAlarms() {
        content.addView(text("Create alarms with your device's alarm provider.", 14, false))
        content.addView(button("＋ Set Alarm") {
            val now = Calendar.getInstance()
            TimePickerDialog(this, { _, hour, minute ->
                val intent = android.content.Intent(AlarmClock.ACTION_SET_ALARM)
                    .putExtra(AlarmClock.EXTRA_HOUR, hour)
                    .putExtra(AlarmClock.EXTRA_MINUTES, minute)
                    .putExtra(AlarmClock.EXTRA_MESSAGE, "iOS 27 Alarm")
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                launchAlarmIntent(intent, "No installed app handles ACTION_SET_ALARM")
            }, now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), false).show()
        })
        content.addView(button("Show Alarms") {
            launchAlarmIntent(android.content.Intent(AlarmClock.ACTION_SHOW_ALARMS), "No installed app handles ACTION_SHOW_ALARMS")
        })
        content.addView(text("Alarm lists and edits belong to the selected system Clock provider.", 13, false))
    }

    private fun launchAlarmIntent(intent: android.content.Intent, failure: String) {
        try {
            if (intent.resolveActivity(packageManager) == null) toast(failure) else startActivity(intent)
        } catch (_: Exception) { toast(failure) }
    }

    private fun renderStopwatch() {
        val elapsed = if (stopwatchRunning) SystemClock.elapsedRealtime() - stopwatchStart else prefs.getLong("stopwatch_elapsed", 0L)
        val display = text(formatTime(elapsed), 46, true).apply { gravity = Gravity.CENTER; setTextColor(textColor); typeface = clockTypeface() }
        stopwatchDisplay = display
        content.addView(display)
        val controls = horizontal()
        controls.addView(button(if (stopwatchRunning) "Pause" else "Start") { toggleStopwatch() }, LinearLayout.LayoutParams(0, dp(54), 1f))
        controls.addView(button("Lap") { recordLap() }.apply { isEnabled = stopwatchRunning }, LinearLayout.LayoutParams(0, dp(54), 1f))
        controls.addView(button("Reset") { resetStopwatch() }, LinearLayout.LayoutParams(0, dp(54), 1f))
        content.addView(controls)
        readLaps().forEachIndexed { index, lap ->
            val previous = if (index == 0) 0L else readLaps()[index - 1]
            content.addView(text("Lap ${index + 1}     +${formatTime(lap - previous)}     ${formatTime(lap)}", 15, false))
        }
    }

    private fun toggleStopwatch() {
        if (stopwatchRunning) {
            val elapsed = SystemClock.elapsedRealtime() - stopwatchStart
            prefs.edit().putLong("stopwatch_elapsed", elapsed).putBoolean("stopwatch_running", false).apply()
            stopwatchRunning = false
        } else {
            stopwatchStart = SystemClock.elapsedRealtime() - prefs.getLong("stopwatch_elapsed", 0L)
            stopwatchRunning = true
            prefs.edit().putLong("stopwatch_started_at", stopwatchStart).putBoolean("stopwatch_running", true).apply()
        }
        render()
    }

    private fun recordLap() {
        if (!stopwatchRunning) return
        val laps = readLaps().toMutableList()
        laps.add(SystemClock.elapsedRealtime() - stopwatchStart)
        val json = JSONArray().apply { laps.forEach { put(it) } }
        prefs.edit().putString("stopwatch_laps", json.toString()).apply()
        render()
    }

    private fun resetStopwatch() {
        stopwatchRunning = false
        stopwatchStart = 0L
        prefs.edit().putLong("stopwatch_elapsed", 0L).putLong("stopwatch_started_at", 0L)
            .putBoolean("stopwatch_running", false).putString("stopwatch_laps", "[]").apply()
        render()
    }

    private fun readLaps(): List<Long> = try {
        val array = JSONArray(prefs.getString("stopwatch_laps", "[]"))
        (0 until array.length()).map { array.getLong(it) }
    } catch (_: Exception) { emptyList() }

    private fun renderTimer() {
        if (timerRunning || timerRemaining > 0) {
            val display = text(formatTime(timerRemaining), 46, true).apply { gravity = Gravity.CENTER; setTextColor(textColor); typeface = clockTypeface() }
            timerDisplay = display
            content.addView(display)
            val controls = horizontal()
            controls.addView(button(if (timerRunning) "Pause" else "Resume") { if (timerRunning) pauseTimer() else resumeTimer() }, LinearLayout.LayoutParams(0, dp(54), 1f))
            controls.addView(button("Reset") { resetTimer() }, LinearLayout.LayoutParams(0, dp(54), 1f))
            content.addView(controls)
            return
        }
        val input = EditText(this).apply {
            hint = "Duration in seconds"; inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setTextColor(textColor); setHintTextColor(0xffa0a0a8.toInt())
        }
        content.addView(input)
        content.addView(button("Start Countdown") {
            val seconds = input.text.toString().toLongOrNull() ?: 0L
            if (seconds !in 1..86400) { toast("Enter a duration from 1 to 86400 seconds"); return@button }
            timerDuration = TimeUnit.SECONDS.toMillis(seconds)
            timerRemaining = timerDuration
            prefs.edit().putLong("timer_duration", timerDuration).apply()
            val systemTimer = android.content.Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, seconds.toInt())
                .putExtra(AlarmClock.EXTRA_MESSAGE, "iOS 27 Timer")
                .putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            launchAlarmIntent(systemTimer, "No system Clock handles ACTION_SET_TIMER; the in-app timer will still run")
            startLocalTimer(timerRemaining)
        })
    }

    private fun loadTimerState() {
        timerDuration = prefs.getLong("timer_duration", 0L)
        timerRemaining = prefs.getLong("timer_remaining", 0L)
        timerDeadline = prefs.getLong("timer_deadline_elapsed", 0L)
        timerRunning = prefs.getBoolean("timer_running", false)
        val oldBoot = prefs.getInt("timer_boot_count", currentBootCount())
        if (oldBoot != currentBootCount()) { resetTimerState() }
        else if (timerRunning) {
            timerRemaining = (timerDeadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            if (timerRemaining == 0L) resetTimerState()
        }
    }

    private fun startLocalTimer(remaining: Long) {
        timer?.cancel()
        if (remaining <= 0L) { resetTimerState(); render(); return }
        timerRemaining = remaining
        timerRunning = true
        timerDeadline = SystemClock.elapsedRealtime() + remaining
        prefs.edit().putLong("timer_duration", timerDuration).putLong("timer_remaining", remaining)
            .putLong("timer_deadline_elapsed", timerDeadline).putInt("timer_boot_count", currentBootCount())
            .putBoolean("timer_running", true).apply()
        timer = object : CountDownTimer(remaining, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                timerRemaining = millisUntilFinished
                prefs.edit().putLong("timer_remaining", millisUntilFinished).apply()
                if (tab == "Timer") timerDisplay?.text = formatTime(timerRemaining)
            }
            override fun onFinish() {
                timer = null; timerRunning = false; timerRemaining = 0L
                resetTimerState()
                if (tab == "Timer") { content.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM); render() }
                try { android.media.ToneGenerator(android.media.AudioManager.STREAM_ALARM, 80).startTone(android.media.ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 1200) } catch (_: Exception) { }
            }
        }.start()
        if (tab == "Timer") render()
    }

    private fun pauseTimer() {
        timer?.cancel(); timer = null
        timerRemaining = (timerDeadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        timerRunning = false
        prefs.edit().putLong("timer_remaining", timerRemaining).putBoolean("timer_running", false).apply()
        render()
    }

    private fun resumeTimer() {
        if (timerRemaining > 0L) startLocalTimer(timerRemaining) else resetTimer()
    }

    private fun resetTimer() {
        timer?.cancel(); timer = null; resetTimerState(); render()
    }

    private fun resetTimerState() {
        timerRunning = false; timerDeadline = 0L; timerRemaining = 0L; timerDuration = 0L
        prefs.edit().remove("timer_duration").remove("timer_remaining").remove("timer_deadline_elapsed")
            .remove("timer_boot_count").putBoolean("timer_running", false).apply()
    }

    private fun currentBootCount(): Int = try { Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, 0) } catch (_: Exception) { 0 }

    private fun renderAppearance() {
        val preview = card()
        preview.addView(text("LIVE CLOCK PREVIEW", 12, false).apply { setTextColor(accentColor) })
        val clockText = text(java.text.SimpleDateFormat("h:mm", Locale.getDefault()).format(java.util.Date()), 48, true).apply {
            gravity = Gravity.CENTER; setTextColor(textColor); typeface = clockTypeface(); tag = "appearance_clock"
        }
        preview.addView(clockText)
        preview.addView(text("Tuesday · Lock Screen style", 13, false).apply { setTextColor(textColor) })
        content.addView(preview)

        content.addView(text("Font family", 15, true))
        val styles = listOf("system", "serif", "monospace", "condensed")
        val stylePicker = Spinner(this).apply {
            adapter = ArrayAdapter(this@ClockActivity, android.R.layout.simple_spinner_dropdown_item, styles)
            setSelection(styles.indexOf(fontStyle).coerceAtLeast(0))
        }
        content.addView(stylePicker)
        val weightLabel = text("Weight / emphasis · $fontWeight", 14, false)
        content.addView(weightLabel)
        val weight = SeekBar(this).apply { max = 800; progress = (fontWeight - 100).coerceIn(0, 800) }
        content.addView(weight)
        weight.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                fontWeight = progress + 100; weightLabel.text = "Weight / emphasis · $fontWeight"
                clockText.typeface = clockTypeface()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        val weightLabel = content.getChildAt(content.childCount - 1) as TextView
        weightLabel.tag = "preview_weight"
        var colorTarget = "text"
        val colorTargetLabel = button("Color target: Clock text (tap to switch to accent)") { }
        colorTargetLabel.setOnClickListener {
            colorTarget = if (colorTarget == "text") "accent" else "text"
            colorTargetLabel.text = "Color target: ${if (colorTarget == "text") "Clock text" else "Accent"} (tap to switch)"
        }
        content.addView(colorTargetLabel)
        val palette = horizontal()
        listOf(Color.rgb(10,132,255), Color.rgb(255,55,95), Color.rgb(48,209,88), Color.rgb(191,90,242), Color.WHITE, Color.BLACK)
            .forEach { color -> palette.addView(Button(this).apply {
                text = "●"; setTextColor(color); contentDescription = "Choose ${Integer.toHexString(color)}"
                setOnClickListener {
                    if (colorTarget == "text") { textColor = color; clockText.setTextColor(color) } else { accentColor = color }
                    (preview.getChildAt(0) as TextView).setTextColor(accentColor)
                    saveAppearance(stylePicker.selectedItem.toString(), fontWeight, accentColor, textColor)
                    colorTargetLabel.text = "Color target: ${if (colorTarget == "text") "Clock text" else "Accent"} (tap to switch)"
                }
            }) }
        content.addView(palette)
        content.addView(button("Save Clock Appearance") {
            saveAppearance(stylePicker.selectedItem.toString(), fontWeight, accentColor, textColor)
            toast("Clock appearance saved")
        })
        stylePicker.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                fontStyle = styles[position]; clockText.typeface = clockTypeface()
            }
        }
    }

    private fun updateAppearanceClock() {
        val preview = content.findViewWithTag<TextView>("appearance_clock") ?: return
        preview.text = java.text.SimpleDateFormat("h:mm", Locale.getDefault()).format(java.util.Date())
    }

    private fun loadAppearance() {
        fontStyle = prefs.getString("font_style", "system") ?: "system"
        fontWeight = prefs.getInt("font_weight", 300)
        accentColor = prefs.getInt("accent_color", Color.rgb(10,132,255))
        textColor = prefs.getInt("text_color", Color.WHITE)
        try {
            val secure = Settings.Secure.getString(contentResolver, "ios27_clock_style")
            if (!secure.isNullOrBlank()) {
                val json = JSONObject(secure)
                fontStyle = json.optString("font", fontStyle).lowercase(Locale.ROOT)
                fontWeight = json.optInt("weight", fontWeight)
                accentColor = json.optInt("accent", accentColor)
                textColor = json.optInt("textColor", textColor)
            }
        } catch (_: Exception) { }
    }

    private fun saveAppearance(style: String, weight: Int, accent: Int, text: Int) {
        fontStyle = style; fontWeight = weight; accentColor = accent; textColor = text
        prefs.edit().putString("font_style", style).putInt("font_weight", weight)
            .putInt("accent_color", accent).putInt("text_color", text).apply()
        val value = JSONObject().put("font", style).put("weight", weight).put("accent", accent).put("textColor", text).toString()
        try { Settings.Secure.putString(contentResolver, "ios27_clock_style", value) } catch (_: SecurityException) { }
    }

    private fun clockTypeface(): Typeface {
        val family = when (fontStyle.lowercase(Locale.ROOT)) {
            "serif" -> "serif"
            "monospace" -> "monospace"
            "condensed" -> "sans-serif-condensed"
            else -> "sans-serif"
        }
        val weight = fontWeight.coerceIn(100, 900)
        return if (android.os.Build.VERSION.SDK_INT >= 28) Typeface.create(family, weight, false)
        else Typeface.create(family, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(12))
        background = android.graphics.drawable.GradientDrawable().apply { setColor(if (reduceTransparency) 0xff15161a.toInt() else 0xf5202127.toInt()); cornerRadius = dp(22).toFloat(); setStroke(dp(if (increaseContrast) 2 else 1), if (increaseContrast) 0x99ffffff.toInt() else 0x55ffffff) }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
    }
    private fun horizontal() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
    private fun text(value: String, size: Int, bold: Boolean): TextView = TextView(this).apply {
        text = value; textSize = size.toFloat(); setTextColor(textColor)
        if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(dp(5), dp(8), dp(5), dp(8))
    }
    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label; setTextColor(accentColor); isAllCaps = false
        setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK); action() }
    }
    private fun formatTime(ms: Long): String {
        val total = ms.coerceAtLeast(0L); val hours = total / 3_600_000; val minutes = (total / 60_000) % 60
        val seconds = (total / 1000) % 60; val centis = (total % 1000) / 10
        return if (hours > 0) String.format(Locale.getDefault(), "%02d:%02d:%02d.%02d", hours, minutes, seconds, centis)
        else String.format(Locale.getDefault(), "%02d:%02d.%02d", minutes, seconds, centis)
    }
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
    override fun onDestroy() { timer?.cancel(); handler.removeCallbacks(ticker); super.onDestroy() }

    companion object {
        private const val PREFS = "clock_state"
        private val DEFAULT_ZONES = setOf("Europe/Berlin", "America/New_York", "Asia/Tokyo")
    }
}
