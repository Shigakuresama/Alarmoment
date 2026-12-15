package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class HelperContactTest {
    @Test
    fun permitsClearingAndNormalizesOnlyPlainTelephoneNumbers() {
        assertEquals("", dialNumber(""))
        assertEquals("+12025550123", dialNumber("+1 (202) 555-0123"))
        for (value in
            listOf(
                "911",
                "1234567890123456",
                "tel:+123456",
                "-+()",
                "*1234#",
                "12345;67",
                "12345,67",
                "A12345",
                "12345\n",
            )) assertNull(value, dialNumber(value))
    }
}
