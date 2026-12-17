package app.bridgealarm

import android.animation.ValueAnimator
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.toArgb
import androidx.core.net.toUri
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal enum class BubbleResult {
    SHOWN,
    SWITCH,
    GAME,
    UNKNOWN,
    LOCKED,
    FULL,
    TYPING,
    UNAVAILABLE;

    fun message() =
        when (this) {
            SHOWN ->
                tr(
                    "Bubble shown. Your regular schedule is unchanged.",
                    "Burbuja mostrada. Tu horario no ha cambiado.",
                )
            SWITCH ->
                tr(
                    "Go Home or open another app before the test ends.",
                    "Ve al inicio o abre otra app antes de que termine la prueba.",
                )
            GAME ->
                tr("Skipped because a game was open.", "Se omitió porque había un juego abierto.")
            UNKNOWN ->
                tr(
                    "Skipped because Alarmoment couldn't verify the app. Try the Home screen.",
                    "No se pudo identificar la app. Prueba en la pantalla de inicio.",
                )
            LOCKED ->
                tr(
                    "Skipped during a call, alarm or screen lock.",
                    "Se omitió por llamada, alarma o bloqueo de pantalla.",
                )
            FULL ->
                tr(
                    "Skipped while the system bars were hidden. Leave full screen to try again.",
                    "Se omitió con las barras ocultas. Sal de pantalla completa para volver a probar.",
                )
            TYPING ->
                tr("Skipped while the keyboard was open.", "Se omitió con el teclado abierto.")
            UNAVAILABLE ->
                tr(
                    "Check display and usage access, then try again.",
                    "Revisa los permisos de superposición y uso e inténtalo de nuevo.",
                )
        }
}

/** Kept in memory only for the lifetime of one bubble. Never collects titles or view content. */
@RequiresApi(30)
internal class BubbleForeground(private val context: Context) {
    private val pm = context.packageManager
    private val usage = context.getSystemService(UsageStatsManager::class.java)
    private var since = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(2)
    private var foreground: String? = null
    private var verified: String? = null
    private val home by lazy {
        pm.resolveActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                PackageManager.MATCH_DEFAULT_ONLY,
            )
            ?.activityInfo
            ?.packageName
    }
    private val browser by lazy {
        pm.resolveActivity(
                Intent(Intent.ACTION_VIEW, "https://example.org/".toUri())
                    .addCategory(Intent.CATEGORY_BROWSABLE),
                PackageManager.MATCH_DEFAULT_ONLY,
            )
            ?.activityInfo
            ?.packageName
    }

    suspend fun check(): BubbleResult? =
        withContext(Dispatchers.IO) {
            runCatching { checkNow() }.getOrElse { BubbleResult.UNKNOWN }
        }

    @Suppress("DEPRECATION")
    private fun checkNow(): BubbleResult? {
        val end = System.currentTimeMillis() + 1
        val events = usage.queryEvents(since, end) ?: return BubbleResult.UNKNOWN
        // Include a short overlap in case Android reports a transition a little late.
        since = end - 2000
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> foreground = event.packageName
                UsageEvents.Event.ACTIVITY_PAUSED ->
                    if (event.packageName == foreground) foreground = null
                UsageEvents.Event.DEVICE_SHUTDOWN -> foreground = null
            }
        }
        val name = foreground ?: return BubbleResult.UNKNOWN
        if (name == context.packageName) return BubbleResult.SWITCH
        if (verified != null) return if (name == verified) null else BubbleResult.UNKNOWN
        val info = pm.getApplicationInfo(name, 0)
        val game =
            info.category == ApplicationInfo.CATEGORY_GAME ||
                info.flags and ApplicationInfo.FLAG_IS_GAME != 0
        val identified =
            info.category != ApplicationInfo.CATEGORY_UNDEFINED || name == home || name == browser
        val restricted =
            name == "android" ||
                name == "com.android.settings" ||
                name == "com.android.systemui" ||
                name.endsWith(".permissioncontroller") ||
                name.endsWith(".packageinstaller") ||
                name.endsWith(".incallui")
        if (!allowBubbleOverApp(game, identified, restricted))
            return if (game) BubbleResult.GAME else BubbleResult.UNKNOWN
        verified = name
        return null
    }
}

internal fun interface ActiveBubble {
    fun hide()
}

/** One small non-touchable window. Keep it transparent until Android reports the actual insets. */
@RequiresApi(30)
internal class BubbleWindow(private val context: Context) : ActiveBubble {
    private val display =
        checkNotNull(
            context
                .getSystemService(DisplayManager::class.java)
                .getDisplay(Display.DEFAULT_DISPLAY),
        )
    private val ui =
        context
            .createDisplayContext(display)
            .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    private val wm = ui.getSystemService(WindowManager::class.java)
    private val density = ui.resources.displayMetrics.density

    private fun dp(value: Int) = (value * density).toInt()

    private var content: View? = null
    private var animation: ValueAnimator? = null
    private var block: BubbleResult? = null

    override fun hide() {
        animation?.cancel()
        animation = null
        val view = content ?: return
        content = null
        view.visibility = View.INVISIBLE
        runCatching { wm.removeViewImmediate(view) }
    }

    private fun blocked(insets: WindowInsets?): BubbleResult? {
        if (insets == null) return BubbleResult.UNKNOWN
        val visible =
            insets.isVisible(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
        val typing = insets.isVisible(WindowInsets.Type.ime())
        if (!visible) return BubbleResult.FULL
        if (typing) return BubbleResult.TYPING
        return null
    }

    suspend fun show(rule: BubbleRule, allowed: () -> Boolean): BubbleResult {
        val app = BubbleForeground(context)
        app.check()?.let {
            return it
        }
        if (!allowed()) return BubbleResult.LOCKED
        val bounds = wm.currentWindowMetrics.bounds
        val label =
            TextView(ui).apply {
                text = rule.text
                setTextColor(Color.WHITE)
                textSize = rule.size.sp.toFloat()
                setPadding(dp(18), dp(13), dp(18), dp(13))
                if (rule.effect == BubbleEffect.GLOW) {
                    setTextColor(0xfffff3b5.toInt())
                    setShadowLayer(15f, 0f, 1f, 0xffff8c52.toInt())
                } else setShadowLayer(5f, 0f, 1f, Color.BLACK)
                gravity = Gravity.CENTER
                typeface =
                    Typeface.create(
                        when (rule.font) {
                            BubbleFont.BOOK -> Typeface.SERIF
                            BubbleFont.MONO -> Typeface.MONOSPACE
                            else -> Typeface.SANS_SERIF
                        },
                        Typeface.BOLD,
                    )
                maxWidth = minOf(dp(340), bounds.width() - dp(36))
            }
        val view =
            FrameLayout(ui).apply {
                addView(
                    label,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                    ),
                )
                background =
                    GradientDrawable().apply {
                        cornerRadius = dp(26).toFloat()
                        setColor(rule.color.tint().toArgb())
                    }
                isClickable = false
                isFocusable = false
                setOnApplyWindowInsetsListener { v, insets ->
                    block = blocked(insets)
                    // Hide in the same frame if the other app enters immersive mode or starts
                    // typing.
                    if (block != null) v.alpha = 0f
                    insets
                }
            }
        val params =
            WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM,
                    PixelFormat.TRANSLUCENT,
                )
                .apply {
                    gravity = Gravity.CENTER
                    alpha = 0f
                    title = "Alarmoment reminder"
                }
        content = view
        try {
            wm.addView(view, params)
            // No content is visible until the window has real dimensions and safety signals.
            repeat(20) {
                if (view.rootWindowInsets == null || view.width == 0) delay(25)
            }
            blocked(view.rootWindowInsets)?.let {
                return it
            }
            if (view.width == 0 || view.height == 0 || !allowed() || content !== view)
                return BubbleResult.LOCKED
            app.check()?.let {
                return it
            }
            if (!allowed() || content !== view) return BubbleResult.LOCKED
            blocked(view.rootWindowInsets)?.let {
                return it
            }
            blocked(wm.currentWindowMetrics.windowInsets)?.let {
                return it
            }
            val ceiling =
                if (Build.VERSION.SDK_INT >= 31)
                    context
                        .getSystemService(InputManager::class.java)
                        .maximumObscuringOpacityForTouch
                else 0.8f
            // Android limits the whole overlay. Apply the two independent fades inside that limit.
            params.alpha = minOf(ceiling, .8f)
            if (params.alpha <= 0f) return BubbleResult.UNAVAILABLE
            label.alpha = (rule.textAlpha / params.alpha).coerceAtMost(1f)
            val surfaceAlpha = (rule.opacity / 100f / params.alpha).coerceAtMost(1f)
            (view.background as GradientDrawable).alpha = (surfaceAlpha * 255).toInt()
            view.alpha = 1f
            val dx = ((bounds.width() - view.width) / 2 - dp(18)).coerceAtLeast(0)
            val dy = ((bounds.height() - view.height) / 2 - dp(96)).coerceAtLeast(0)
            val direction = rule.direction.pick(!ValueAnimator.areAnimatorsEnabled())
            val colorEvaluator = android.animation.ArgbEvaluator()
            fun move(factor: Float) {
                if (content !== view || !view.isAttachedToWindow) return
                val phase = ((factor + 1f) * .5f * rule.travelMillis / rule.cycleMillis) % 1f
                if (rule.color == BubbleColor.AURORA)
                    (view.background as GradientDrawable).setColor(rule.color.tint(phase).toArgb())
                if (rule.effect == BubbleEffect.PULSE) {
                    view.scaleX = pulseScale(phase)
                    view.scaleY = view.scaleX
                } else if (rule.effect == BubbleEffect.SHIMMER) {
                    val shine = (pulseScale(phase) - .91f) / .09f
                    label.setTextColor(
                        colorEvaluator.evaluate(shine, Color.WHITE, 0xffffce81.toInt()) as Int,
                    )
                }
                when (direction) {
                    BubbleDirection.RIGHT -> params.x = (dx * factor).toInt()
                    BubbleDirection.LEFT -> params.x = (-dx * factor).toInt()
                    BubbleDirection.DOWN -> params.y = (dy * factor).toInt()
                    BubbleDirection.UP -> params.y = (-dy * factor).toInt()
                    else -> Unit
                }
                runCatching { wm.updateViewLayout(view, params) }
                    .onFailure {
                        view.alpha = 0f
                        block = BubbleResult.UNAVAILABLE
                    }
            }
            move(-1f)
            if (
                ValueAnimator.areAnimatorsEnabled() &&
                    (direction != BubbleDirection.STILL ||
                        rule.color == BubbleColor.AURORA ||
                        rule.effect in listOf(BubbleEffect.PULSE, BubbleEffect.SHIMMER))
            ) {
                animation =
                    ValueAnimator.ofFloat(-1f, 1f).apply {
                        duration = rule.travelMillis.toLong()
                        interpolator = LinearInterpolator()
                        addUpdateListener { move(it.animatedValue as Float) }
                        start()
                    }
            }
            val until = android.os.SystemClock.elapsedRealtime() + rule.travelMillis + 500
            while (android.os.SystemClock.elapsedRealtime() < until && content === view) {
                if (
                    !allowed() ||
                        block != null ||
                        !view.isAttachedToWindow ||
                        blocked(view.rootWindowInsets) != null ||
                        blocked(wm.currentWindowMetrics.windowInsets) != null
                )
                    break
                if (app.check() != null) break
                delay(250)
            }
            return BubbleResult.SHOWN
        } finally {
            hide()
        }
    }
}
