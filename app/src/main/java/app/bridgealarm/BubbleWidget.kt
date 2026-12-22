package app.bridgealarm

import android.content.Context
import android.util.SizeF
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb

/** Header and padding use 36dp. Each list row, including the overflow row, takes 36dp. */
internal fun bubbleWidgetFit(width: Float, height: Float, count: Int): WidgetFit {
    val list = height >= 108f
    // Compact has 12dp padding, a 32dp total and 42dp per circle.
    val capacity = if (list) ((height - 36) / 36).toInt() else ((width - 44) / 42).toInt()
    val visible =
        when {
            count <= capacity -> count
            list -> capacity - 1
            else -> ((width - 44 - 24) / 42).toInt()
        }.coerceIn(0, count)
    return WidgetFit(list, visible, count - visible)
}

internal object BubbleWidget {
    private var shown: List<WidgetBubble>? = null

    @Synchronized
    fun invalidate() {
        shown = null
    }

    @Synchronized
    fun push(c: Context, ids: IntArray) {
        val store = (c.applicationContext as BridgeApp).bubbles
        val rows =
            widgetBubbles(
                store.reminders.value,
                store.shownToday.value.on(System.currentTimeMillis()),
            ) {
                it.tint().toArgb()
            }
        if (shown == rows) return
        // A wide launcher must have a tall variant near its width too, or Android may
        // select the compact row even when several reminders fit. Limit the map to 16.
        val sizes =
            listOf(110f, 152f, 194f, 236f, 278f, 320f, 362f).map { SizeF(it, 40f) } +
                listOf(110f, 236f, 362f).flatMap { width ->
                    listOf(108f, 180f, 288f).map { height -> SizeF(width, height) }
                }
        AlarmWidget.publish(c, ids, sizes) { w, h -> views(c, rows, w, h) }
        shown = rows
    }

    fun views(c: Context, rows: List<WidgetBubble>, width: Float, height: Float): RemoteViews {
        val fit = bubbleWidgetFit(width, height, rows.size)
        val total = rows.sumOf { it.count }
        val title = tr("Today · $total", "Hoy · $total")
        val layout = if (fit.large) R.layout.widget_bubbles_list else R.layout.widget_bubbles
        return RemoteViews(c.packageName, layout).apply {
            setOnClickPendingIntent(R.id.widget_open, AlarmWidget.activity(c, 2, BubbleAccess.OPEN))
            setContentDescription(
                R.id.widget_open,
                title + ". " + tr("Open bubbles", "Abrir burbujas"),
            )
            removeAllViews(R.id.widget_tally)
            if (rows.isEmpty()) {
                setTextViewText(R.id.widget_label, tr("Add a bubble", "Añade una burbuja"))
                setViewVisibility(R.id.widget_tally, android.view.View.GONE)
                return@apply
            }
            setViewVisibility(R.id.widget_tally, android.view.View.VISIBLE)
            setTextViewText(R.id.widget_label, if (fit.large) title else "×$total")
            for (item in rows.take(fit.circles)) {
                val dot = AlarmWidget.circle(c, item, R.layout.widget_bubbles_dot)
                if (!fit.large) addView(R.id.widget_tally, dot)
                else {
                    val row = RemoteViews(c.packageName, R.layout.widget_bubbles_row)
                    row.removeAllViews(R.id.bubble_icon)
                    row.addView(R.id.bubble_icon, dot)
                    row.setTextViewText(R.id.bubble_title, item.text)
                    row.setContentDescription(R.id.bubble_row, item.description)
                    addView(R.id.widget_tally, row)
                }
            }
            if (fit.more > 0) {
                val more =
                    RemoteViews(
                        c.packageName,
                        if (fit.large) R.layout.widget_bubbles_overflow
                        else R.layout.widget_bubbles_extra,
                    )
                val label =
                    if (fit.large) tr("+${fit.more} more", "+${fit.more} más") else "+${fit.more}"
                more.setTextViewText(R.id.widget_bubble_more, label)
                addView(R.id.widget_tally, more)
            }
        }
    }
}

class BubbleWidgetProvider : AlarmWidgetProvider()
