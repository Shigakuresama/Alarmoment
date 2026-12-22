package app.bridgealarm

import android.Manifest
import android.accounts.Account
import android.content.ContentResolver
import android.content.Context
import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.provider.ContactsContract

// This asks the existing Google calendar adapter to sync its own account. No sync settings
// are changed, and the OS may defer the request. A request is not proof of delivery.
object CalendarSync {
    // A single global switch. It is only a diagnostic hint. Never block a local read,
    // infer that a specific account has synced, or change account settings.
    fun automatic(): Boolean? = runCatching {
        ContentResolver.getMasterSyncAutomatically()
    }
        .getOrNull()

    fun request(account: String, userInitiated: Boolean): Boolean {
        if (account.isBlank()) return false
        return runCatching {
            ContentResolver.requestSync(
                Account(account, "com.google"),
                CalendarContract.AUTHORITY,
                Bundle().apply {
                    // Only a deliberate refresh may request the user-initiated priority.
                    if (userInitiated) putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true)
                },
            )
        }
            .isSuccess
    }
}

// While a screen is open it must reflect moves even if Android defers the background job.
// Only one serialized reconciliation and one scheduler write alarm state.
class VisibleCalendarChanges(private val app: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private var pending = false
    private val reconcile = Runnable {
        pending = false
        if (watching && app.canReadFeeds()) app.engine().refresh()
    }
    private var watching = false
    private val observer =
        object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                if (!watching || selfChange) return
                // Continuous changes must not postpone the first read indefinitely.
                if (!pending) {
                    pending = true
                    handler.postDelayed(reconcile, 300)
                }
            }
        }

    fun attach() {
        if (watching || !app.canReadFeeds()) return
        watching =
            runCatching {
                if (app.has(Manifest.permission.READ_CALENDAR))
                    watch(CalendarContract.CONTENT_URI)
                if (app.has(Manifest.permission.READ_CONTACTS))
                    watch(ContactsContract.AUTHORITY_URI)
            }
                .isSuccess
    }

    private fun watch(uri: android.net.Uri) =
        app.contentResolver.registerContentObserver(uri, true, observer)

    // Some adapters refresh their tables in batches without a final notification.
    // Use Android's minute signal only while visible, never as an alarm or a network poll.
    fun checkIfStale(now: Long) {
        val view = app.engine().data.value
        if (
            watching &&
                !pending &&
                view.sources.isNotEmpty() &&
                (now < view.checked || now - view.checked >= 45_000L)
        ) {
            reconcile.run()
        }
    }

    fun detach() {
        handler.removeCallbacks(reconcile)
        pending = false
        if (watching) runCatching { app.contentResolver.unregisterContentObserver(observer) }
        watching = false
    }
}
