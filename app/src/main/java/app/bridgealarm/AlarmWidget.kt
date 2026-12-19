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
)

/** Everything the home-screen widget shows. Built from data the app already keeps. */
internal data class WidgetModel(
    val label: String,
    val time: String,
    val detail: String,
    val bubbles: List<WidgetBubble>,
    val more: Int,
    val newAlarm: String,
    val openBubbles: String,
) {
    val description
        get() = "$label, $time, $detail"
}

internal const val WIDGET_BUBBLES = 4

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
                    (day(next.fire) + next.title.trim().let { if (it.isEmpty()) "" else " · $it" })
            schedule.attention.isNotEmpty() ->
                tr("Not scheduled", "Sin programar") to
                    tr("Open Alarmoment to check", "Abre Alarmoment para revisar")
            else ->
                tr("No alarm scheduled", "Sin alarmas programadas") to
                    tr("Tap + to add one", "Toca + para crear una")
        }
    // Home's tally, shown only while a reminder is on.
    val tally =
        if (reminders.none { it.active }) emptyList()
        else
            bubbleTally(reminders, counts).map {
                WidgetBubble(
                    it.letter,
                    color(it.color),
                    it.count,
                    tr(
                        "${it.text}: ${it.count} ${if (it.count == 1) "time" else "times"} today",
                        "${it.text}: ${it.count} ${if (it.count == 1) "vez" else "veces"} hoy",
                    ),
                )
            }
    return WidgetModel(
        tr("Next alarm", "Próxima alarma"),
        shown,
        detail,
        tally.take(WIDGET_BUBBLES),
        (tally.size - WIDGET_BUBBLES).coerceAtLeast(0),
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

    private fun ids(c: Context): IntArray =
        runCatching {
                AppWidgetManager.getInstance(c)
                    ?.getAppWidgetIds(ComponentName(c, AlarmWidgetProvider::class.java))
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
    }

    fun refresh(c: Context, done: () -> Unit = {}) {
        val app = c.applicationContext
        val ids = ids(app)
        // Before the first unlock the bubble settings cannot be read. Boot refreshes again.
        if (ids.isEmpty() || !app.unlocked()) return done()
        val engine = app.engine()
        if (!engine.data.value.ready) {
            // Publishing the first read calls refresh again.
            engine.load(done)
            return
        }
        try {
            push(app, ids)
        } catch (e: RuntimeException) {
            Log.w("Alarmoment", "widget " + e.javaClass.simpleName)
        } finally {
            done()
        }
    }

    @Synchronized
    private fun push(c: Context, ids: IntArray) {
        val model = model(c)
        nextDay(c)
        if (model == shown) return
        val manager = AppWidgetManager.getInstance(c)
        val small = views(c, model, R.layout.widget_alarm_small)
        val large = views(c, model, R.layout.widget_alarm)
        if (Build.VERSION.SDK_INT >= 31)
            manager.updateAppWidget(
                ids,
                RemoteViews(mapOf(SizeF(40f, 40f) to small, SizeF(100f, 110f) to large)),
            )
        else
            for (id in ids) {
                val height =
                    manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
                manager.updateAppWidget(id, if (height in 1 until 110) small else large)
            }
        shown = model
    }

    private fun activity(c: Context, code: Int, action: String?) =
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

    private fun views(c: Context, model: WidgetModel, layout: Int) =
        RemoteViews(c.packageName, layout).apply {
            setTextViewText(R.id.widget_label, model.label)
            setTextViewText(R.id.widget_time, model.time)
            setTextViewText(R.id.widget_detail, model.detail)
            setContentDescription(R.id.widget_open, model.description)
            setOnClickPendingIntent(R.id.widget_open, activity(c, 0, null))
            setContentDescription(R.id.widget_add, model.newAlarm)
            setOnClickPendingIntent(R.id.widget_add, activity(c, 1, NEW_ALARM))
            removeAllViews(R.id.widget_tally)
            if (model.bubbles.isEmpty()) setViewVisibility(R.id.widget_tally, View.GONE)
            else {
                setViewVisibility(R.id.widget_tally, View.VISIBLE)
                model.bubbles.forEach { bubble ->
                    addView(
                        R.id.widget_tally,
                        RemoteViews(c.packageName, R.layout.widget_bubble).apply {
                            setInt(R.id.widget_bubble_dot, "setColorFilter", bubble.color)
                            setTextViewText(R.id.widget_bubble_letter, bubble.letter)
                            setTextViewText(R.id.widget_bubble_count, "×${bubble.count}")
                            setContentDescription(R.id.widget_bubble, bubble.description)
                        },
                    )
                }
                if (model.more > 0)
                    addView(
                        R.id.widget_tally,
                        RemoteViews(c.packageName, R.layout.widget_bubble_more).apply {
                            setTextViewText(R.id.widget_bubble_more, "+${model.more}")
                        },
                    )
                setContentDescription(R.id.widget_tally, model.openBubbles)
                setOnClickPendingIntent(R.id.widget_tally, activity(c, 2, BubbleAccess.OPEN))
            }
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

class AlarmWidgetProvider : AppWidgetProvider() {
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
