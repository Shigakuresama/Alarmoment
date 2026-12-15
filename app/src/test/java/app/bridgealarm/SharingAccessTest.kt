package app.bridgealarm

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class SharingAccessTest {
    private val day = LocalDate.of(2026, 12, 15)

    @Test
    fun noDefaultOrInvalidAgeCanEnableGroups() {
        for (birth in listOf("", "199", "0000", "2027", "199X", "0999", "12345")) {
            assertNull(ageCheck(birth, "1", "1", day))
        }
        assertNull(ageCheck("2012", "2", "30", day))
        assertNull(ageCheck("2026", "12", "16", day))
        assertNull(ageCheck("2012", "12", "", day))
        assertNull(ageCheck("2012", "00", "02", day))
        assertNull(ageCheck("2012", "1", "002", day))
        assertNull(ageCheck("2008", "2", "0", day))
        assertNull(ageCheck("2008", "2", "-1", day))
    }

    @Test
    fun underEighteenStaysOfflineThroughTheDayBeforeTheirBirthday() {
        for (year in listOf("2017", "2014", "2013", "2012", "2009", "2008")) {
            assertEquals(false, ageCheck(year, "12", "16", day))
        }
        assertEquals(true, ageCheck("2008", "12", "15", day))
        assertEquals(true, ageCheck("1992", "2", "29", day))
        assertEquals(false, ageCheck("2008", "2", "29", LocalDate.of(2026, 2, 28)))
        assertEquals(true, ageCheck("2008", "2", "29", LocalDate.of(2026, 3, 1)))
    }

    @Test
    fun onlyAnExplicitAdultDecisionCanContactTheService() {
        assertEquals(SharingMode.ASK, SharingMode.read(null))
        assertFalse(SharingMode.read("unknown").connected)
        assertFalse(SharingMode.ASK.connected)
        assertFalse(SharingMode.PERSONAL.connected)
        assertFalse(SharingMode.OFF.connected)
        assertTrue(SharingMode.read("ADULT").connected)
    }
}
