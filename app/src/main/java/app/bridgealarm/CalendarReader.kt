package app.bridgealarm

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit

internal fun calendarAccountsToRefresh(
    choices: List<CalendarChoice>,
    linked: Set<String>,
) = choices.filter { !it.deviceOnly && it.id in linked && it.sync }.map { it.account }.distinct()

// Only this worker contacts the provider and runs the optional text model. It
// creates a proposal, never edits Room, schedules an alarm or controls playback.
internal class CalendarReader(
    private val app: Context,
    private val feed: Feed,
    private val prefs: SharedPreferences,
    private val smart: TitleGenerator,
) {
    fun fetch(request: ScanRequest, sources: List<Source>, saved: List<Alarm>): CalendarBatch {
        val now = System.currentTimeMillis()
        var error = ""
        val askAdapter = request.askAdapter
        val manualRequest = request.manual
        if (!app.canReadFeeds()) {
            // With nothing connected, the waiting jobs would only keep waking the phone.
            if (sources.isEmpty()) runCatching { FeedJob.watch(app, false) }
            return noPermission(sources)
        }
        val automaticSync = if (sources.isEmpty()) null else CalendarSync.automatic()
        fun readError() {
            error =
                tr(
                    "Could not read this calendar. Existing alarms kept.",
                    "No se pudo leer el calendario. Se conservan las alarmas.",
                )
        }
        // A background job registration failure must not prevent an immediate local read.
        runCatching { FeedJob.watch(app, sources.isNotEmpty()) }
            .onFailure {
                error =
                    tr(
                        "Background updates unavailable. Check battery settings.",
                        "Sin actualizaciones en segundo plano. Revisa la batería.",
                    )
            }
        try {
            val linked = sources.mapTo(hashSetOf()) { it.id }
            val inventory =
                (feed as? InventoryFeed)?.inventory() ?: CalendarInventory(feed.choices())
            val choices = inventory.choices.sortedBy { it.id !in linked }
            val calendars = choices.associateBy { it.id }
            val bySource = saved.groupBy { it.source }
            val reads = mutableListOf<ReadCalendar>()
            if (askAdapter && linked.isNotEmpty() && app.groups().access.allowed) {
                val last = prefs.getLong("syncRequest", 0L)
                val shouldRequest = manualRequest || now < last || now - last >= 120000L
                if (shouldRequest) {
                    val accounts = calendarAccountsToRefresh(choices, linked)
                    if (accounts.isNotEmpty()) {
                        val results = accounts.map { CalendarSync.request(it, manualRequest) }
                        if (results.any { it }) {
                            prefs.edit { putLong("syncRequest", now) }
                            runCatching { FeedJob.verify(app) }
                        } else
                            error =
                                tr(
                                    "Phone sync unavailable. Check Google Calendar.",
                                    "Sincronización no disponible. Revisa Google Calendar.",
                                )
                    }
                }
            }
            for (source in sources) {
                val calendar = calendars[source.id]
                if (calendar == null || !calendar.sync) {
                    error =
                        when {
                            source.id == CONTACT_BIRTHDAYS ->
                                tr(
                                    "Allow contacts to keep birthdays current. Existing alarms kept.",
                                    "Permite los contactos para actualizar los cumpleaños. Se conservan las alarmas.",
                                )
                            !app.has(Manifest.permission.READ_CALENDAR) ->
                                tr(
                                    "Allow calendar access to receive changes.",
                                    "Permite el acceso para recibir cambios.",
                                )
                            else ->
                                tr(
                                    "Check Google Calendar sync. Existing alarms kept.",
                                    "Revisa la sincronización. Se conservan las alarmas.",
                                )
                        }
                    continue
                }
                try {
                    val result = feed.read(calendar, now, bySource[source.id].orEmpty())
                    reads.add(ReadCalendar(source, calendar, result))
                } catch (e: Exception) {
                    if (e is SecurityException) throw e
                    readError()
                    Log.w("Alarmoment", "Calendar read unavailable: " + e.javaClass.simpleName)
                }
            }
            if (!app.canReadFeeds()) throw SecurityException()

            val checked = System.currentTimeMillis()
            val changes = CalendarPlanner.changes(reads, saved, checked, request.selection, smart)
            val reports = reads.associate {
                it.source.id to CalendarReport.from(it.scan, checked, it.source.allDayMinutes)
            }
            if (reads.any { it.scan.seriesUnavailable })
                error =
                    tr(
                        "Couldn’t verify every repeat. Check calendar sync.",
                        "No se pudo verificar cada repetición. Revisa la sincronización del calendario.",
                    )
            return CalendarBatch(
                checked,
                choices,
                reports,
                automaticSync,
                changes,
                error,
                inventory.skipped,
            )
        } catch (e: Exception) {
            Log.w("Alarmoment", "Calendar unavailable: " + e.javaClass.simpleName)
            readError()
            return CalendarBatch(now, error = error)
        }
    }

    fun noPermission(sources: List<Source>) =
        CalendarBatch(
            0,
            error = permissionNote(sources),
        )
}

/** What to allow so the connected sources stay current. */
internal fun permissionNote(sources: List<Source>) =
    when {
        sources.isEmpty() -> ""
        sources.all { it.id == CONTACT_BIRTHDAYS } ->
            tr(
                "Allow contacts to keep birthdays current. Existing alarms kept.",
                "Permite los contactos para actualizar los cumpleaños. Se conservan las alarmas.",
            )
        else ->
            tr(
                "Allow calendar access to receive changes.",
                "Permite el acceso para recibir cambios.",
            )
    }
