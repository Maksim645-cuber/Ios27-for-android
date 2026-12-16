package com.ios27.launcher

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.widget.ScrollView
import kotlin.math.abs

/** Vertical content scroller that promotes predominantly horizontal gestures to page changes. */
class HomeSwipeScrollView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null, defStyle: Int = 0) : ScrollView(context, attrs, defStyle) {
    var onHorizontalSwipe: ((Int) -> Unit)? = null
    private var downX = 0f
    private var downY = 0f
    private var consumed = false
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y; consumed = false }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX; val dy = event.y - downY
                if (abs(dx) > 48 * resources.displayMetrics.density && abs(dx) > abs(dy) * 1.25f) return true
            }
        }
        return super.onInterceptTouchEvent(event)
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y; consumed = false }
            MotionEvent.ACTION_UP -> if (!consumed) {
                val dx = event.x - downX; val dy = event.y - downY
                if (abs(dx) > 48 * resources.displayMetrics.density && abs(dx) > abs(dy) * 1.25f) {
                    consumed = true; onHorizontalSwipe?.invoke(if (dx < 0) 1 else -1); return true
                }
            }
            MotionEvent.ACTION_CANCEL -> consumed = true
        }
        return super.onTouchEvent(event)
    }
}
