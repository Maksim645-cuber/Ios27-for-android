package com.ios27.siri

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import android.graphics.Color
import android.graphics.Typeface
import android.view.inputmethod.InputMethodManager
import android.content.Context.INPUT_METHOD_SERVICE
import android.view.WindowInsets

/** Full-screen animated edge light with a compact glass prompt bar. */
class SiriEdgeGlowView(context: Context, private val onSubmit: (String) -> Unit,
                       private val onListen: () -> Unit, private val onDismiss: () -> Unit) : FrameLayout(context) {
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(4).toFloat() }
    private val pill = FrameLayout(context)
    val input = EditText(context).apply {
        hint = "Ask Siri"; setTextColor(Color.WHITE); setHintTextColor(0xCCFFFFFF.toInt())
        setSingleLine(true); textSize = 16f; background = null; imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND
    }
    private val response = TextView(context).apply { setTextColor(Color.WHITE); textSize = 15f; visibility = View.GONE }
    private var phase = 0f
    private val colors = intArrayOf(0xff39b9ff.toInt(), 0xffac5cff.toInt(), 0xffff4bb8.toInt(), 0xff35e0ca.toInt(), 0xff39b9ff.toInt())

    init {
        setWillNotDraw(false); setBackgroundColor(Color.TRANSPARENT); isFocusableInTouchMode = true
        pill.setBackgroundColor(0xdd22222a.toInt())
        if (Build.VERSION.SDK_INT >= 31) pill.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(0xdd22222a.toInt()); cornerRadius = dp(28).toFloat(); setStroke(dp(1), 0x66ffffff)
        }
        pill.elevation = dp(18).toFloat(); pill.setPadding(dp(12), dp(7), dp(10), dp(7))
        val send = Button(context).apply { text = "↑"; contentDescription = "Send question" }
        val mic = Button(context).apply { text = "●"; contentDescription = "Speak"; setOnClickListener { onListen() } }
        val close = Button(context).apply { text = "×"; contentDescription = "Dismiss Siri"; setOnClickListener { onDismiss() } }
        val row = android.widget.LinearLayout(context).apply { orientation = android.widget.LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(input, android.widget.LinearLayout.LayoutParams(0, dp(48), 1f))
        row.addView(mic, android.widget.LinearLayout.LayoutParams(dp(48), dp(48)))
        row.addView(send, android.widget.LinearLayout.LayoutParams(dp(48), dp(48)))
        row.addView(close, android.widget.LinearLayout.LayoutParams(dp(44), dp(48)))
        pill.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val content = android.widget.LinearLayout(context).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(12)); addView(response) }
        pill.addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        send.setOnClickListener { submit() }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEND) { submit(); true } else false
        }
        val lp = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        lp.setMargins(dp(18), 0, dp(18), dp(32)); addView(pill, lp)
        animateGlow()
        setOnApplyWindowInsetsListener { v, insets ->
            val bottom = if (Build.VERSION.SDK_INT >= 30) insets.getInsets(WindowInsets.Type.systemBars()).bottom else 0
            (pill.layoutParams as LayoutParams).bottomMargin = dp(24) + bottom; v.requestLayout(); insets
        }
    }

    fun showResponse(text: String) { response.text = text; response.visibility = View.VISIBLE; input.setText("") }
    fun setListeningText(text: String) { input.setText(text); input.setSelection(input.text.length) }
    private fun submit() {
        val value = input.text.toString().trim(); if (value.isNotEmpty()) {
            (context.getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(input.windowToken, 0)
            onSubmit(value)
        }
    }
    private fun animateGlow() {
        animate().setDuration(1800).setInterpolator(DecelerateInterpolator()).withEndAction {
            phase = (phase + 0.25f) % 1f; invalidate(); animateGlow()
        }.start()
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val shader = LinearGradient(width * phase, 0f, width * (phase + 1f), height.toFloat(), colors, null, Shader.TileMode.MIRROR)
        border.shader = shader
        val inset = dp(7).toFloat(); val rect = RectF(inset, inset, width - inset, height - inset)
        canvas.drawRoundRect(rect, dp(38).toFloat(), dp(38).toFloat(), border)
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
}
