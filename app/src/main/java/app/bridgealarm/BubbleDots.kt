package app.bridgealarm

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Persistent bubbles: one small touchable window per reminder the person chose to keep on screen.
 * Each window covers only its own circle or open card. A hidden circle has no window at all, so
 * it never blocks the app underneath.
 */
@RequiresApi(30)
internal class BubbleDots(context: Context, private val store: BubbleStore) {
    private val display =
        checkNotNull(
            context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY),
        )
    private val ui =
        context
            .createDisplayContext(display)
            .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    private val wm = ui.getSystemService(WindowManager::class.java)
    private val density = ui.resources.displayMetrics.density
    private val slop = ViewConfiguration.get(ui).scaledTouchSlop

    private fun dp(value: Int) = (value * density).roundToInt()

    private val size
        get() = dp(52)

    private val dots = linkedMapOf<String, Dot>()

    private var lastArea: DotArea? = null

    /** The free area inside system bars and cutouts, stable while an app hides its bars. */
    private fun area(): DotArea {
        val metrics = wm.currentWindowMetrics
        val bounds = metrics.bounds
        val inset =
            metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
        val margin = dp(10)
        return DotArea(
            bounds.left + inset.left + margin,
            bounds.top + inset.top + margin,
            bounds.right - inset.right - margin,
            bounds.bottom - inset.bottom - margin,
        )
    }

    /** Called often by the service. Cheap when nothing changed. */
    fun sync(
        entries: List<BubbleEntry>,
        pins: Map<String, DotSpot?>,
        counts: Map<String, Int>,
        allowed: Boolean,
    ) {
        val wanted = entries.filter { it.active && it.rule.persistent && it.id in pins }
        val ids = wanted.mapTo(hashSetOf()) { it.id }
        dots.keys.filterNot { it in ids }.forEach { dots.remove(it)?.close() }
        // Overlay windows don't receive other apps' keyboard in their own insets, but the
        // window metrics report it. Polled with the rest of the state.
        val insets = wm.currentWindowMetrics.windowInsets
        val bars =
            insets.isVisible(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
        val blocked =
            insets.isVisible(WindowInsets.Type.ime()) || (!bars && store.pauseFullScreen.value)
        val visible = allowed && !blocked
        val area = area()
        if (area != lastArea) {
            lastArea = area
            dots.values.forEach { it.relayout() }
        }
        wanted.forEach { entry ->
            // Circles dragged elsewhere no longer hold a place in their position's line.
            val index =
                wanted.filter { pins[it.id] == null && it.rule.dock == entry.rule.dock }.indexOf(entry)
            val dot = dots.getOrPut(entry.id) { Dot(entry.id) }
            dot.update(entry.rule, counts[entry.id] ?: 0, pins[entry.id], index, visible)
        }
    }

    private fun collapseOthers(open: Dot) = dots.values.filter { it !== open }.forEach { it.collapse() }

    fun close() {
        dots.values.forEach { it.close() }
        dots.clear()
    }

    private inner class Dot(private val reminder: String) {
        private var rule = BubbleRule()
        private var count = -1
        private var spot: DotSpot? = null
        private var index = 0
        private var shown = false
        private var expanded = false
        private var dragging = false
        private var point = DotPoint(0, 0)

        // A light rim keeps dark colors visible over dark wallpapers.
        private val circle =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2).coerceAtLeast(1), 0x73ffffff)
            }
        private val letter =
            TextView(ui).apply {
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                typeface = Typeface.DEFAULT_BOLD
                // Fixed size so the letter always fits the circle, even with very large text.
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 19f)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                background = circle
            }
        private val badgeShape =
            GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(Ink.toArgb())
                setStroke(dp(1).coerceAtLeast(1), Color.WHITE)
            }
        private val badge =
            TextView(ui).apply {
                setTextColor(Color.WHITE)
                typeface = Typeface.DEFAULT_BOLD
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f)
                setPadding(dp(4), 0, dp(4), 0)
                background = badgeShape
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        private val dot =
            FrameLayout(ui).apply {
                addView(letter, FrameLayout.LayoutParams(dp(42), dp(42), Gravity.TOP or Gravity.START))
                addView(
                    badge,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM or Gravity.END,
                    ),
                )
                isClickable = true
                isFocusable = false
                setOnClickListener { expand(true) }
            }

        private val cardShape = GradientDrawable().apply { cornerRadius = dp(22).toFloat() }
        private val message =
            TextView(ui).apply {
                setTextColor(Color.WHITE)
                typeface = Typeface.DEFAULT_BOLD
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setShadowLayer(4f, 0f, 1f, Color.BLACK)
            }
        private val times =
            TextView(ui).apply {
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setShadowLayer(4f, 0f, 1f, Color.BLACK)
            }
        private val dismiss =
            TextView(ui).apply {
                text = "✕"
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20f)
                minWidth = dp(48)
                minHeight = dp(48)
                contentDescription = tr("Close reminder bubble", "Cerrar burbuja del recordatorio")
                isClickable = true
                setOnClickListener { dismissNow() }
            }
        private val card =
            LinearLayout(ui).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = cardShape
                setPadding(dp(16), dp(6), dp(4), dp(6))
                visibility = View.GONE
                addView(
                    LinearLayout(ui).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(message)
                        addView(times)
                    },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )
                addView(dismiss)
                isClickable = true
                setOnClickListener { expand(false) }
            }

        private val root =
            FrameLayout(ui).apply {
                addView(dot, FrameLayout.LayoutParams(size, size))
                addView(
                    card,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                    ),
                )
                addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
                    // Dragging a circle near an edge must not start Android's back gesture.
                    dot.systemGestureExclusionRects = listOf(Rect(0, 0, dot.width, dot.height))
                    if (r - l != oldR - oldL || b - t != oldB - oldT) place()
                }
            }

        private val params =
            WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT,
                )
                .apply {
                    gravity = Gravity.TOP or Gravity.LEFT
                    // Position in display pixels; the area already keeps clear of the bars.
                    fitInsetsTypes = 0
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    title = "Alarmoment persistent reminder"
                }

        init {
            bindTouches()
        }

        @SuppressLint("ClickableViewAccessibility")
        private fun bindTouches() {
            var downX = 0f
            var downY = 0f
            // Only the finger that started the touch moves the circle.
            var finger = MotionEvent.INVALID_POINTER_ID
            var start = point
            dot.setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        finger = e.getPointerId(0)
                        downX = e.rawX
                        downY = e.rawY
                        start = point
                        dragging = false
                        v.isPressed = true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val i = e.findPointerIndex(finger)
                        if (i < 0) return@setOnTouchListener true
                        val dx = e.getRawX(i) - downX
                        val dy = e.getRawY(i) - downY
                        if (!dragging && hypot(dx, dy) > slop) {
                            dragging = true
                            v.isPressed = false
                        }
                        if (dragging) {
                            point =
                                DotLayout.clampDot(
                                    DotPoint(start.x + dx.toInt(), start.y + dy.toInt()),
                                    area(),
                                    size,
                                )
                            move(point)
                        }
                    }
                    MotionEvent.ACTION_POINTER_UP -> {
                        // The starting finger lifted: end the drag where it left the circle.
                        if (e.getPointerId(e.actionIndex) == finger) {
                            finger = MotionEvent.INVALID_POINTER_ID
                            v.isPressed = false
                            if (dragging) finishDrag()
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        if (finger == MotionEvent.INVALID_POINTER_ID) return@setOnTouchListener true
                        v.isPressed = false
                        if (dragging) finishDrag() else v.performClick()
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        v.isPressed = false
                        if (dragging) finishDrag()
                    }
                }
                true
            }
            // A touch anywhere else closes the open card, like a menu.
            root.setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_OUTSIDE && expanded) expand(false)
                false
            }
            ViewCompat.addAccessibilityAction(
                dot,
                tr("Close reminder bubble", "Cerrar burbuja del recordatorio"),
            ) { _, _ ->
                dismissNow()
                true
            }
            ViewCompat.replaceAccessibilityAction(
                dot,
                AccessibilityActionCompat.ACTION_CLICK,
                tr("Read reminder", "Leer recordatorio"),
                null,
            )
            ViewCompat.replaceAccessibilityAction(
                card,
                AccessibilityActionCompat.ACTION_CLICK,
                tr("Collapse", "Contraer"),
                null,
            )
            ViewCompat.setAccessibilityDelegate(
                dismiss,
                object : androidx.core.view.AccessibilityDelegateCompat() {
                    override fun onInitializeAccessibilityNodeInfo(
                        host: View,
                        info: androidx.core.view.accessibility.AccessibilityNodeInfoCompat,
                    ) {
                        super.onInitializeAccessibilityNodeInfo(host, info)
                        info.className = android.widget.Button::class.java.name
                    }
                },
            )
        }

        /** Removes the window now instead of waiting for the next state check. */
        private fun dismissNow() {
            store.unpin(reminder)
            show(false)
        }

        private fun finishDrag() {
            dragging = false
            val next = DotLayout.spot(point, area(), size)
            spot = next
            store.moved(reminder, next)
        }

        fun update(rule: BubbleRule, count: Int, spot: DotSpot?, index: Int, visible: Boolean) {
            val styled = rule != this.rule || count != this.count
            val moved = spot != this.spot || index != this.index || rule.dock != this.rule.dock
            this.rule = rule
            this.count = count
            if (!dragging) this.spot = spot
            this.index = index
            if (styled) style()
            show(visible)
            if (moved && !dragging) place()
        }

        fun relayout() {
            if (shown) {
                if (styledWidth != area().width) style()
                place()
            }
        }

        fun collapse() = expand(false)

        private var styledWidth = 0

        private fun style() {
            val tint = rule.color.tint().toArgb()
            val surface = (rule.opacity.coerceIn(25, 100) * 255 / 100)
            circle.setColor(tint)
            circle.alpha = surface
            cardShape.setColor(tint)
            // The open card is for reading: keep it nearly solid whatever the circle uses.
            cardShape.alpha = maxOf(surface, 230)
            badgeShape.alpha = surface
            letter.text = bubbleLetter(rule.text)
            // Text opacity applies to the letters only; the circle uses the bubble opacity.
            val ink = Color.argb((rule.circleTextAlpha * 255).roundToInt().coerceIn(0, 255), 255, 255, 255)
            letter.setTextColor(ink)
            badge.setTextColor(ink)
            badge.text = "×$count"
            // ×0 after midnight shows the count started over.
            badge.visibility = View.VISIBLE
            message.text = rule.text.trim()
            styledWidth = area().width
            message.maxWidth = minOf(dp(260), styledWidth - dp(80))
            card.contentDescription =
                tr(
                    "${rule.text.trim()}. Shown $count ${if (count == 1) "time" else "times"} today.",
                    "${rule.text.trim()}. Apareció $count ${if (count == 1) "vez" else "veces"} hoy.",
                )
            times.text =
                tr(
                    "$count ${if (count == 1) "time" else "times"} today",
                    "$count ${if (count == 1) "vez" else "veces"} hoy",
                )
            dot.contentDescription =
                tr(
                    "${rule.text.trim()}. Shown $count ${if (count == 1) "time" else "times"} today. Drag to move.",
                    "${rule.text.trim()}. Apareció $count ${if (count == 1) "vez" else "veces"} hoy. Arrastra para mover.",
                )
        }

        private fun collapsedPoint(area: DotArea) =
            spot?.let { DotLayout.origin(it, area, size) }
                ?: DotLayout.origin(rule.dock, index, area, size, dp(8))

        private fun place() {
            if (dragging) return
            val area = area()
            point = collapsedPoint(area)
            move(
                if (expanded && root.width > 0)
                    DotLayout.card(point, size, root.width, root.height, area)
                else point,
            )
        }

        private fun move(at: DotPoint) {
            if (params.x == at.x && params.y == at.y) return
            params.x = at.x
            params.y = at.y
            apply()
        }

        private fun expand(open: Boolean) {
            if (open == expanded) return
            if (open) collapseOthers(this)
            expanded = open
            dot.visibility = if (open) View.GONE else View.VISIBLE
            card.visibility = if (open) View.VISIBLE else View.GONE
            place()
            // Move TalkBack to the card; the circle it was on is gone.
            if (open) card.post { card.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
        }

        /** A hidden circle has no window at all, so it can never catch a touch. */
        private fun show(visible: Boolean) {
            if (visible == shown) return
            if (!visible) {
                if (expanded) expand(false)
                if (dragging) finishDrag()
                runCatching { wm.removeViewImmediate(root) }
                shown = false
                return
            }
            // The screen may have rotated while hidden.
            if (styledWidth != area().width) style()
            place()
            shown = runCatching { wm.addView(root, params) }.isSuccess
        }

        private fun apply() {
            // Added windows have a parent even before their first frame.
            if (shown && root.parent != null) runCatching { wm.updateViewLayout(root, params) }
        }

        fun close() = show(false)
    }
}
