package com.capji.voicechanger

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs

/** Draggable bubble over other apps; tap it to switch voices. */
class FloatingWidget(private val context: Context, private val onClose: () -> Unit) {
    private val windows = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        x = dp(12)
        y = dp(120)
    }

    private val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val panel = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val scroll = ScrollView(context).apply {
        visibility = View.GONE
        background = rounded("#F2141824", 16)
        setPadding(dp(8), dp(8), dp(8), dp(8))
        addView(panel)
    }

    fun show() {
        root.addView(bubble(), LinearLayout.LayoutParams(dp(56), dp(56)))
        root.addView(scroll, LinearLayout.LayoutParams(dp(210), dp(280)))
        windows.addView(root, params)
    }

    fun remove() {
        if (root.isAttachedToWindow) windows.removeView(root)
    }

    private fun rounded(color: String, radius: Int) = GradientDrawable().apply {
        setColor(Color.parseColor(color))
        cornerRadius = dp(radius).toFloat()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun bubble(): View {
        val view = TextView(context).apply {
            text = "🎙️"
            textSize = 24f
            gravity = Gravity.CENTER
            background = rounded("#FF7C4DFF", 28)
        }
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        view.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startX = params.x; startY = params.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (abs(dx) > slop || abs(dy) > slop) dragging = true
                    if (dragging) {
                        params.x = startX + dx.toInt()
                        params.y = startY + dy.toInt()
                        windows.updateViewLayout(root, params)
                    }
                }
                MotionEvent.ACTION_UP -> if (!dragging) toggle()
            }
            true
        }
        return view
    }

    private fun toggle() {
        val opening = scroll.visibility != View.VISIBLE
        if (opening) fill()
        scroll.visibility = if (opening) View.VISIBLE else View.GONE
    }

    private fun fill() {
        panel.removeAllViews()
        val state = VoiceController.state.value
        state.presets.forEach { preset ->
            row("${preset.emoji}  ${preset.name(state.arabic)}", preset.id == state.selectedId) {
                VoiceController.select(preset.id)
                fill()
            }
        }
        val hear = if (state.arabic) "السماع الفوري" else "Live monitor"
        if (!state.game) {
            row("🎧  $hear: ${if (state.monitor) "✓" else "✗"}", false) {
                // Never start a feedback loop from the bubble.
                VoiceController.setMonitor(!state.monitor && state.headset)
                fill()
            }
        }
        row(if (state.arabic) "✖  إخفاء الزر" else "✖  Hide button", false, onClose)
    }

    private fun row(label: String, selected: Boolean, click: () -> Unit) {
        panel.addView(TextView(context).apply {
            text = label
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = rounded(if (selected) "#FF7C4DFF" else "#00000000", 10)
            setOnClickListener { click() }
        })
    }
}
