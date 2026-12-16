package app.bridgealarm

/**
 * Local labels for account and rule pickers. Never replace a provider name in a stored rule, a
 * lock-screen phrase or a shared calendar request.
 */
internal data class CalendarLabel(val title: String, val account: String? = null) {
    val full: String
        get() = if (account == null) title else "$title · $account"
}

internal fun calendarLabelsFor(choices: List<CalendarChoice>): Map<String, CalendarLabel> =
    buildMap {
        for (matches in choices.groupBy { it.name.trim().lowercase() }.values) {
            if (matches.size == 1) {
                val calendar = matches.single()
                put(calendar.id, CalendarLabel(calendar.name))
                continue
            }
            // Even one account can have two calendars with the same visible name. Sort by the
            // stable source key so that a provider refresh cannot swap their numbers.
            for (siblings in matches.groupBy { it.account.trim().lowercase() }.values) {
                siblings
                    .sortedBy { it.id }
                    .forEachIndexed { index, calendar ->
                        val title =
                            if (siblings.size == 1) calendar.name
                            else "${calendar.name} (${index + 1})"
                        put(calendar.id, CalendarLabel(title, calendar.account))
                    }
            }
        }
    }
