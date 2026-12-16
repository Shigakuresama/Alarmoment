package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class CalendarLabelsTest {
    private val home = CalendarChoice("a", 10, "Plans", "home@example.invalid", true, true)
    private val office = home.copy(id = "b", local = 20, account = "office@example.invalid")

    @Test
    fun onlyAmbiguousNamesNeedAnAccountInThePicker() {
        val unique = home.copy(id = "c", local = 30, name = "Walks")
        val labels = calendarLabelsFor(listOf(home, office.copy(name = "plans"), unique))
        assertEquals("Plans · home@example.invalid", labels.getValue(home.id).full)
        assertEquals("plans · office@example.invalid", labels.getValue(office.id).full)
        assertEquals("Walks", labels.getValue(unique.id).full)
        assertNull(labels.getValue(unique.id).account)
        assertEquals("Plans", home.name)
    }

    @Test
    fun identicalNamesInOneAccountStayDistinctWhenTheProviderReordersRows() {
        val second = home.copy(id = "d", local = 40)
        val calendars = listOf(second, office, home)
        val labels = calendarLabelsFor(calendars)
        assertEquals(labels, calendarLabelsFor(calendars.reversed()))
        assertEquals("Plans (1)", labels.getValue(home.id).title)
        assertEquals("Plans (2)", labels.getValue(second.id).title)
        assertEquals("Plans", labels.getValue(office.id).title)
        assertEquals(3, labels.values.map { it.full }.distinct().size)
    }
}
