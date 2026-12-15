package app.bridgealarm

import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RestoreAccountTest {
    private val origin = "https://alarmoment.example"
    private val options = RestoreAccount(origin)
    private val value = "T".repeat(43)

    private fun response(key: String, data: Any) =
        payload("clientExtensionResults" to payload("largeBlob" to payload(key to data))).toString()

    @Test
    fun onlyTheBoundServiceCanReceiveTheRestoredValue() {
        val request = JSONObject(options.write(value))
        assertEquals("alarmoment.example", request.getString("rpId"))
        val extension = request.getJSONObject("extensions").getJSONObject("largeBlob")
        assertEquals(setOf("write"), extension.keys().asSequence().toSet())
        val encoded = extension.getString("write")
        val record = JSONObject(String(Base64.getUrlDecoder().decode(encoded)))
        assertEquals(setOf("v", "origin", "transfer"), record.keys().asSequence().toSet())
        val result = response("blob", encoded)
        assertEquals(value, options.restored(result))
        assertNull(RestoreAccount("https://other.example").restored(result))
        assertThrows(IllegalArgumentException::class.java) {
            RestoreAccount("http://alarmoment.example")
        }
        assertThrows(IllegalArgumentException::class.java) { options.write("short") }
    }

    @Test
    fun silentRestoreUsesNewChallengesAndNeverCombinesReadWithWrite() {
        val create = JSONObject(options.create("opaque-id"))
        assertEquals("alarmoment.example", create.getJSONObject("rp").getString("id"))
        assertEquals(-7, create.getJSONArray("pubKeyCredParams").getJSONObject(0).getInt("alg"))
        assertEquals(
            setOf("support"),
            create
                .getJSONObject("extensions")
                .getJSONObject("largeBlob")
                .keys()
                .asSequence()
                .toSet(),
        )
        assertEquals(
            "opaque-id",
            String(Base64.getUrlDecoder().decode(create.getJSONObject("user").getString("id"))),
        )
        val read = JSONObject(options.read())
        assertEquals(
            setOf("read"),
            read.getJSONObject("extensions").getJSONObject("largeBlob").keys().asSequence().toSet(),
        )
        assertFalse(read.has("allowCredentials"))
        val challenges =
            listOf(create, read, JSONObject(options.read())).map { it.getString("challenge") }
        assertTrue(challenges.all { it.matches(Regex("[A-Za-z0-9_-]{43}")) })
        assertEquals(3, challenges.distinct().size)
        assertThrows(IllegalArgumentException::class.java) { options.create("") }
    }

    @Test
    fun unsupportedOrIncompleteTransfersLeaveOrdinarySignInAvailable() {
        assertFalse(options.supported("{}"))
        assertFalse(options.written("{}"))
        assertTrue(options.supported(response("supported", true)))
        assertTrue(options.written(response("written", true)))
        assertNull(options.restored("{}"))
        for (invalid in listOf("", "not valid", "A".repeat(2000), "e30")) assertNull(
            options.restored(response("blob", invalid)),
        )
    }
}
