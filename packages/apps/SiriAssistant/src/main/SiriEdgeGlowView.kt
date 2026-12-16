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
import android.animation.ValueAnimator
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import android.graphics.Color
import android.graphics.Typeface
import android.view.inputmethod.InputMethodManager
import android.content.Context.INPUT_METHOD_SERVICE
import android.view.WindowInsets
import android.provider.Settings
import org.json.JSONObject

/** Full-screen animated edge light with a compact glass prompt bar. */
class SiriEdgeGlowView(context: Context, private val onSubmit: (String) -> Unit,
                       private val onListen: () -> Unit, private val onDismiss: () -> Unit) : FrameLayout(context) {
    private val uiPreferences = try { JSONObject(Settings.Secure.getString(context.contentResolver, "ios27_ui_preferences") ?: "{}") } catch (_: Exception) { JSONObject() }
    private val reduceMotion = uiPreferences.optBoolean("reduce_motion", false)
    private val reduceTransparency = uiPreferences.optBoolean("reduce_transparency", false)
    private val increaseContrast = uiPreferences.optBoolean("increase_contrast", false)
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(if (increaseContrast) 6 else 4).toFloat(); color = Color.WHITE }
    private val pill = FrameLayout(context)
    val input = EditText(context).apply {
        hint = "Ask Siri"; setTextColor(Color.WHITE); setHintTextColor(0xCCFFFFFF.toInt())
        setSingleLine(true); textSize = 16f; background = null; imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND
    }
    private val response = TextView(context).apply { setTextColor(Color.WHITE); textSize = 15f; visibility = View.GONE }
    private var phase = 0f
    private var glowAnimator: ValueAnimator? = null
    private var glowShader: LinearGradient? = null
    private val shaderMatrix = android.graphics.Matrix()
    private val glowRect = RectF()
    private val colors = intArrayOf(0xff39b9ff.toInt(), 0xffac5cff.toInt(), 0xffff4bb8.toInt(), 0xff35e0ca.toInt(), 0xff39b9ff.toInt())

    init {
        setWillNotDraw(false); setBackgroundColor(Color.TRANSPARENT); isFocusableInTouchMode = true
        pill.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(if (reduceTransparency) 0xff17171c.toInt() else 0xdd22222a.toInt())
            cornerRadius = dp(28).toFloat()
            setStroke(dp(if (increaseContrast) 2 else 1), if (increaseContrast) Color.WHITE else 0x66ffffff)
        }
        pill.elevation = dp(18).toFloat(); pill.setPadding(dp(12), dp(7), dp(10), dp(7))
        val send = Button(context).apply { text = "↑"; contentDescription = "Send question" }
        val mic = Button(context).apply { text = "●"; contentDescription = "Speak"; setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK); onListen() } }
        val close = Button(context).apply { text = "×"; contentDescription = "Dismiss Siri"; setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK); onDismiss() } }
        val row = android.widget.LinearLayout(context).apply { orientation = android.widget.LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(input, android.widget.LinearLayout.LayoutParams(0, dp(48), 1f))
        row.addView(mic, android.widget.LinearLayout.LayoutParams(dp(48), dp(48)))
        row.addView(send, android.widget.LinearLayout.LayoutParams(dp(48), dp(48)))
        row.addView(close, android.widget.LinearLayout.LayoutParams(dp(44), dp(48)))
        pill.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val content = android.widget.LinearLayout(context).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(12)); addView(response) }
        pill.addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        send.setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK); submit() }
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
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animateGlow()
    }

    override fun onDetachedFromWindow() {
        glowAnimator?.cancel()
        glowAnimator = null
        super.onDetachedFromWindow()
    }

    private fun animateGlow() {
        if (!isAttachedToWindow || reduceMotion || reduceTransparency || glowAnimator?.isStarted == true) return
        glowAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2600L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { animator -> phase = animator.animatedValue as Float; invalidate() }
            start()
        }
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        glowShader = if (w > 0 && h > 0 && !reduceTransparency) LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), colors, null, Shader.TileMode.MIRROR) else null
        border.shader = glowShader
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        glowShader?.let { shader ->
            shaderMatrix.setTranslate(width * phase, 0f)
            shader.setLocalMatrix(shaderMatrix)
        }
        val inset = dp(7).toFloat()
        glowRect.set(inset, inset, width - inset, height - inset)
        val radius = dp(38).toFloat()
        canvas.drawRoundRect(glowRect, radius, radius, border)
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
}
