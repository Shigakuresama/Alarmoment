package app.bridgealarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import java.time.LocalDate
import java.time.ZoneId

internal data class WidgetBubble(
    val letter: String,
    val color: Int,
    val count: Int,
    val description: String,
    val text: String = "",
)

/** Everything the home-screen widget shows. Built from data the app already keeps. */
internal data class WidgetModel(
    val label: String,
    val time: String,
    val detail: String,
    val bubbles: List<WidgetBubble>,
    val newAlarm: String,
    val openBubbles: String,
) {
    val description
        get() = "$label, $time, $detail"
}

/** At most this many circles, even on a wide widget. The rest show as "+k". */
internal const val WIDGET_BUBBLES = 4

/** Which layout a widget size gets, and how many circles fit beside or under the alarm. */
internal data class WidgetFit(val large: Boolean, val circles: Int, val more: Int) {
    val tally
        get() = circles > 0 || more > 0
}

// Sizes in dp, from the layouts. A circle is 38dp wide plus a 4dp gap; "+k" needs about 30dp.
private const val CIRCLE = 42f
private const val MORE = 30f
/** Compact: padding, the + button, the gap before the tally and room for the time to read. */
private const val COMPACT_FIXED = 14f + 44f + 4f + 72f
/** Large: horizontal padding around the tally row. */
private const val LARGE_FIXED = 24f

/**
 * The large layout stacks padding (22), the label and + (48), two detail lines and, with reminders,
 * the tally row (40). It is chosen only when the time still has at least 32dp left; otherwise the
 * compact layout keeps everything on one row. Larger fonts need more height.
 */
internal fun widgetLargeHeight(tally: Boolean, fontScale: Float): Float =
    22f + 48f + (if (tally) 40f else 0f) + kotlin.math.ceil(2 * 14 * 1.35f * fontScale) + 32f

internal fun widgetFit(width: Float, height: Float, bubbles: Int, fontScale: Float): WidgetFit {
    val large = height >= widgetLargeHeight(bubbles > 0, fontScale)
    // The alarm's time and detail get their room first; the tally takes what is left.
    val room = width - if (large) LARGE_FIXED else COMPACT_FIXED
    val more = MORE * fontScale
    if (bubbles == 0) return WidgetFit(large, 0, 0)
    if (bubbles <= WIDGET_BUBBLES && bubbles * CIRCLE <= room) return WidgetFit(large, bubbles, 0)
    val circles = ((room - more) / CIRCLE).toInt().coerceIn(0, minOf(bubbles, WIDGET_BUBBLES))
    return when {
        circles > 0 || room >= more -> WidgetFit(large, circles, bubbles - circles)
        // Too narrow even for "+k": the alarm keeps the whole width.
        else -> WidgetFit(large, 0, 0)
    }
}

/** Widths each with their own RemoteViews on Android 12+, so the tally always fits. */
private val WIDGET_WIDTHS = listOf(110f, 150f, 200f, 250f, 300f, 360f)

internal fun widgetBubbles(
    reminders: List<BubbleEntry>,
    counts: Map<String, Int>,
    color: (BubbleColor) -> Int,
) =
    bubbleTally(reminders, counts).map {
        WidgetBubble(
            it.letter,
            color(it.color),
            it.count,
            tr(
                "${it.text}: ${it.count} ${if (it.count == 1) "time" else "times"} today",
                "${it.text}: ${it.count} ${if (it.count == 1) "vez" else "veces"} hoy",
            ),
            it.text,
        )
    }

internal fun widgetModel(
    alarms: List<Alarm>,
    reminders: List<BubbleEntry>,
    counts: Map<String, Int>,
    time: (Long) -> String,
    day: (Long) -> String,
    color: (BubbleColor) -> Int,
): WidgetModel {
    // The same choice as Home's large card: the first alarm Android confirmed.
    val schedule = homeSchedule(alarms)
    val next = schedule.next
    val (shown, detail) =
        when {
            next != null ->
                time(next.fire) to
                    (day(next.fire) +
                        (if (next.isHourly) " · " + next.repeatLabel() else "") +
                        next.title.trim().let { if (it.isEmpty()) "" else " · $it" })
            schedule.attention.isNotEmpty() ->
                tr("Not scheduled", "Sin programar") to
                    tr("Open Alarmoment to check", "Abre Alarmoment para revisar")
            else ->
                tr("No alarm scheduled", "Sin alarmas programadas") to
                    tr("Tap + to add one", "Toca + para crear una")
        }
    // Home's tally, shown only while a reminder is on.
    val tally =
        if (reminders.none { it.active }) emptyList() else widgetBubbles(reminders, counts, color)
    return WidgetModel(
        tr("Next alarm", "Próxima alarma"),
        shown,
        detail,
        tally,
        tr("New alarm", "Nueva alarma"),
        tr("Open bubble reminders", "Abrir recordatorios flotantes"),
    )
}

/**
 * Pushes the widget only when what it shows changes: after the alarm schedule is published, after
 * bubble reminders or today's counts change, at local midnight and when time, zone or language
 * change. No periodic updates.
 */
internal object AlarmWidget {
    const val NEW_ALARM = "app.bridgealarm.NEW_ALARM"
    const val DAY = "app.bridgealarm.WIDGET_DAY"
    private var shown: WidgetModel? = null

    private fun ids(
        c: Context,
        provider: Class<out AppWidgetProvider> = AlarmWidgetProvider::class.java,
    ): IntArray =
        runCatching {
            AppWidgetManager.getInstance(c)?.getAppWidgetIds(ComponentName(c, provider))
        }
            .getOrNull() ?: IntArray(0)

    fun model(c: Context): WidgetModel {
        val app = c.applicationContext
        val now = System.currentTimeMillis()
        val bubbles = (app as BridgeApp).bubbles
        return widgetModel(
            app.engine().data.value.alarms,
            bubbles.reminders.value,
            bubbles.shownToday.value.on(now),
            { app.time(it) },
            ::day,
            { it.tint().toArgb() },
        )
    }

    /** Forget the last push so the next refresh redraws, for example for a newly added widget. */
    @Synchronized
    fun invalidate() {
        shown = null
        BubbleWidget.invalidate()
    }

    fun refresh(c: Context, done: () -> Unit = {}) {
        val app = c.applicationContext
        val ids = ids(app)
        val daily = ids(app, BubbleWidgetProvider::class.java)
        // Before the first unlock the bubble settings cannot be read. Boot refreshes again.
        if ((ids.isEmpty() && daily.isEmpty()) || !app.unlocked()) return done()
        val engine = app.engine()
        if (!engine.data.value.ready) {
            // Publishing the first read calls refresh again.
            engine.load(done)
            return
        }
        try {
            nextDay(app)
            if (daily.isNotEmpty()) {
                try {
                    BubbleWidget.push(app, daily)
                } catch (e: RuntimeException) {
                    // A launcher rejecting one layout should not prevent the alarm update.
                    Log.w("Alarmoment", "bubble widget " + e.javaClass.simpleName)
                }
            }
            if (ids.isNotEmpty()) push(app, ids)
        } catch (e: RuntimeException) {
            Log.w("Alarmoment", "widget " + e.javaClass.simpleName)
        } finally {
            done()
        }
    }

    @Synchronized
    private fun push(c: Context, ids: IntArray) {
        val model = model(c)
        if (model == shown) return
        val tall = widgetLargeHeight(model.bubbles.isNotEmpty(), fontScale(c))
        val sizes = WIDGET_WIDTHS.flatMap { width -> listOf(SizeF(width, 40f), SizeF(width, tall)) }
        publish(c, ids, sizes) { w, h -> views(c, model, w, h) }
        shown = model
    }

    internal fun publish(
        c: Context,
        ids: IntArray,
        sizes: List<SizeF>,
        render: (Float, Float) -> RemoteViews,
    ) {
        val manager = AppWidgetManager.getInstance(c)
        if (Build.VERSION.SDK_INT >= 31) {
            manager.updateAppWidget(
                ids,
                RemoteViews(sizes.associateWith { render(it.width, it.height) }),
            )
        } else
            for (id in ids) {
                val options = manager.getAppWidgetOptions(id)
                // Portrait size, as most launchers report it. Unknown sizes get a roomy guess.
                val width =
                    options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 }
                        ?: 250
                val height =
                    options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 }
                        ?: 250
                manager.updateAppWidget(id, render(width.toFloat(), height.toFloat()))
            }
    }

    private fun fontScale(c: Context) = c.resources.configuration.fontScale

    /** The views for one widget size, in dp. */
    internal fun views(c: Context, model: WidgetModel, width: Float, height: Float): RemoteViews {
        val fit = widgetFit(width, height, model.bubbles.size, fontScale(c))
        return views(
            c,
            model,
            if (fit.large) R.layout.widget_alarm else R.layout.widget_alarm_small,
            fit,
        )
    }

    internal fun activity(c: Context, code: Int, action: String?) =
        PendingIntent.getActivity(
            c,
            code,
            Intent(c, MainActivity::class.java)
                .setAction(action)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                ),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun views(c: Context, model: WidgetModel, layout: Int, fit: WidgetFit) =
        RemoteViews(c.packageName, layout).apply {
            setTextViewText(R.id.widget_label, model.label)
            setTextViewText(R.id.widget_time, model.time)
            setTextViewText(R.id.widget_detail, model.detail)
            setContentDescription(R.id.widget_open, model.description)
            setOnClickPendingIntent(R.id.widget_open, activity(c, 0, null))
            setContentDescription(R.id.widget_add, model.newAlarm)
            setOnClickPendingIntent(R.id.widget_add, activity(c, 1, NEW_ALARM))
            removeAllViews(R.id.widget_tally)
            if (!fit.tally) setViewVisibility(R.id.widget_tally, View.GONE)
            else {
                setViewVisibility(R.id.widget_tally, View.VISIBLE)
                model.bubbles.take(fit.circles).forEach { bubble ->
                    addView(
                        R.id.widget_tally,
                        circle(c, bubble),
                    )
                }
                if (fit.more > 0)
                    addView(
                        R.id.widget_tally,
                        RemoteViews(c.packageName, R.layout.widget_bubble_more).apply {
                            setTextViewText(R.id.widget_bubble_more, "+${fit.more}")
                        },
                    )
                setContentDescription(R.id.widget_tally, model.openBubbles)
                setOnClickPendingIntent(R.id.widget_tally, activity(c, 2, BubbleAccess.OPEN))
            }
        }

    internal fun circle(c: Context, bubble: WidgetBubble, layout: Int = R.layout.widget_bubble) =
        RemoteViews(c.packageName, layout).apply {
            setInt(R.id.widget_bubble_dot, "setColorFilter", bubble.color)
            setTextViewText(R.id.widget_bubble_letter, bubble.letter)
            setTextViewText(R.id.widget_bubble_count, "×${bubble.count}")
            setContentDescription(R.id.widget_bubble, bubble.description)
        }

    /** "Today" becomes "Tomorrow" and the counts restart at midnight. Not a wakeup alarm. */
    private fun nextDay(c: Context) {
        val zone = ZoneId.systemDefault()
        val midnight = LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        runCatching {
            c.getSystemService(AlarmManager::class.java)
                .setWindow(AlarmManager.RTC, midnight + 1_000L, 10 * 60_000L, dayIntent(c))
        }
    }

    fun stop(c: Context) {
        if (ids(c).isEmpty() && ids(c, BubbleWidgetProvider::class.java).isEmpty())
            c.getSystemService(AlarmManager::class.java).cancel(dayIntent(c))
        invalidate()
    }

    private fun dayIntent(c: Context) =
        PendingIntent.getBroadcast(
            c,
            0,
            Intent(c, AlarmWidgetProvider::class.java).setAction(DAY),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}

open class AlarmWidgetProvider : AppWidgetProvider() {
    private fun redraw(c: Context) {
        val pending = goAsync()
        AlarmWidget.invalidate()
        BridgeLanguage.refresh(c)
        AlarmWidget.refresh(c) { pending.finish() }
    }

    override fun onReceive(c: Context, intent: Intent) {
        when (intent.action) {
            AlarmWidget.DAY,
            Intent.ACTION_LOCALE_CHANGED -> redraw(c)
            else -> super.onReceive(c, intent)
        }
    }

    override fun onUpdate(c: Context, manager: AppWidgetManager, ids: IntArray) = redraw(c)

    override fun onAppWidgetOptionsChanged(
        c: Context,
        manager: AppWidgetManager,
        id: Int,
        options: Bundle,
    ) = redraw(c)

    override fun onDisabled(c: Context) = AlarmWidget.stop(c)
}
