package app.bridgealarm

import android.content.Context
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb

private const val HEADING = 48f
private const val ROW = 32f
private const val SHORTEST_LIST = HEADING + 2 * ROW
/** A narrower list keeps its whole heading and leaves the total out. */
private const val WITH_TOTAL = 200f

/** Padding and heading take 48dp. Each list row, including "+3 more", takes 32dp. */
internal fun bubbleWidgetFit(width: Float, height: Float, count: Int): WidgetFit {
    val list = height >= SHORTEST_LIST
    // Compact has 12dp padding, a 32dp total and 42dp per circle.
    val capacity = if (list) ((height - HEADING) / ROW).toInt() else ((width - 44) / 42).toInt()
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
                    listOf(SHORTEST_LIST, 176f, 272f).map { height -> SizeF(width, height) }
                }
        AlarmWidget.publish(c, ids, sizes) { w, h -> views(c, rows, w, h) }
        shown = rows
    }

    fun views(c: Context, rows: List<WidgetBubble>, width: Float, height: Float): RemoteViews {
        val fit = bubbleWidgetFit(width, height, rows.size)
        val total = rows.sumOf { it.count }
        val times = if (total == 1) tr("1 time", "1 vez") else tr("$total times", "$total veces")
        val name = tr("Bubbles today", "Burbujas de hoy")
        val invite = tr("Add a bubble", "Añade una burbuja")
        val layout = if (fit.large) R.layout.widget_bubbles_list else R.layout.widget_bubbles
        return RemoteViews(c.packageName, layout).apply {
            setOnClickPendingIntent(R.id.widget_open, AlarmWidget.activity(c, 2, BubbleAccess.OPEN))
            setContentDescription(
                R.id.widget_open,
                "$name: ${if (rows.isEmpty()) invite else times}. " +
                    tr("Open bubbles", "Abrir burbujas"),
            )
            // Android may reuse the views of the last update, so every state is set each time.
            removeAllViews(R.id.widget_tally)
            setTextViewText(
                R.id.widget_label,
                if (fit.large || rows.isEmpty()) name else tr("Today", "Hoy"),
            )
            setTextViewText(
                R.id.widget_total,
                when {
                    !fit.large -> if (rows.isEmpty()) invite else "×$total"
                    rows.isEmpty() || width < WITH_TOTAL -> ""
                    else -> times
                },
            )
            setViewVisibility(
                R.id.widget_total,
                if (fit.large && (rows.isEmpty() || width < WITH_TOTAL)) View.GONE else View.VISIBLE,
            )
            for (item in rows.take(fit.circles)) addView(
                    R.id.widget_tally,
                    if (fit.large) row(c, item) else AlarmWidget.circle(c, item),
                )
            if (fit.large && rows.isEmpty())
                addView(R.id.widget_tally, line(c, R.layout.widget_bubbles_overflow, invite))
            if (fit.more > 0)
                addView(
                    R.id.widget_tally,
                    if (fit.large)
                        line(
                            c,
                            R.layout.widget_bubbles_overflow,
                            tr("+${fit.more} more", "+${fit.more} más"),
                        )
                    else line(c, R.layout.widget_bubbles_extra, "+${fit.more}"),
                )
        }
    }

    private fun row(c: Context, item: WidgetBubble) =
        RemoteViews(c.packageName, R.layout.widget_bubbles_row).apply {
            setInt(R.id.widget_bubble_dot, "setColorFilter", item.color)
            setTextViewText(R.id.widget_bubble_letter, item.letter)
            setTextViewText(R.id.bubble_title, item.text)
            setTextViewText(R.id.widget_bubble_count, "×${item.count}")
            setContentDescription(R.id.bubble_row, item.description)
        }

    private fun line(c: Context, layout: Int, text: String) =
        RemoteViews(c.packageName, layout).apply { setTextViewText(R.id.widget_bubble_more, text) }
}

class BubbleWidgetProvider : AlarmWidgetProvider()
