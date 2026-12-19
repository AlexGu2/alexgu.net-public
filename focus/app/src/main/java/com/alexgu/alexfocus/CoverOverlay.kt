package com.alexgu.alexfocus

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * The full-screen Focus screen drawn over any other app, the home screen included, while Focus mode is on: the time,
 * a button for each allowed app, the phone, and Alex Focus (where Alex can end the session after a warning).
 */
class CoverOverlay(
    private val context: Context,
    private val onOpenPhone: () -> Unit,
    private val onOpenFocus: () -> Unit,
    private val onOpenAllowed: (String) -> Unit,
) {
    /** The apps to offer buttons for. Read when the screen is next drawn. */
    var allowedApps: List<InstalledApp> = emptyList()

    private val windowManager = context.getSystemService(WindowManager::class.java)
    private var root: View? = null
    private var clock: TextView? = null
    private var caption: TextView? = null

    val isShowing: Boolean get() = root != null

    fun show(clockText: String, captionText: String) {
        if (root == null) {
            val view = build()
            windowManager.addView(view, layoutParams())
            root = view
        }
        clock?.text = clockText
        caption?.text = captionText
    }

    fun hide() {
        root?.let { windowManager.removeView(it) }
        root = null
        clock = null
        caption = null
    }

    private fun layoutParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        // No NOT_FOCUSABLE: the overlay takes the Back key too, so Back cannot reach the app underneath.
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.OPAQUE,
    )

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    private fun text(content: String, size: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        text = content
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun button(label: String, filled: Boolean, onClick: () -> Unit) = Button(context).apply {
        text = label
        isAllCaps = false
        textSize = 17f
        setTextColor(Color.WHITE)
        setBackgroundColor(if (filled) BLUE else Color.argb(60, 255, 255, 255))
        minimumHeight = dp(52)
        setOnClickListener { onClick() }
    }

    private fun build(): View {
        val timeLeft = text("", 64f, Color.WHITE, bold = true).also { clock = it }
        val subtitle = text("", 17f, Color.argb(200, 255, 255, 255)).also { caption = it }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(NAVY)
            setPadding(dp(32), dp(32), dp(32), dp(32))
            addView(text("Focus mode is on", 28f, Color.WHITE, bold = true))
            addView(timeLeft, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(16)
            })
            addView(subtitle, spaced(dp(8)))
            allowedApps.forEachIndexed { index, app ->
                val top = if (index == 0) dp(40) else dp(12)
                addView(button(app.name, filled = true) { onOpenAllowed(app.packageName) }, spaced(top, full = true))
            }
            val phoneTop = if (allowedApps.isEmpty()) dp(40) else dp(12)
            addView(button("Phone", filled = false, onOpenPhone), spaced(phoneTop, full = true))
            addView(button("Open Alex Dashboard", filled = false, onOpenFocus), spaced(dp(12), full = true))
        }
        // Scrolls when many apps are allowed.
        return ScrollView(context).apply {
            setBackgroundColor(NAVY)
            isFillViewport = true
            addView(column)
        }
    }

    private fun spaced(top: Int, full: Boolean = false) = LinearLayout.LayoutParams(
        if (full) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { topMargin = top }

    private companion object {
        val NAVY = Color.rgb(0x0B, 0x1F, 0x3A)
        val BLUE = Color.rgb(0x0A, 0x84, 0xFF)
    }
}
