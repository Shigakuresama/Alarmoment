package app.bridgealarm

import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AccountProfileTest {
    private val secret = "studio lantern 42"

    private fun note(message: String = "Bring the water ☕ — trae el agua, ¿vale? 🌅") =
        PrivateEnvelope("note", "studio_demo", "", message, "", 1_700_000_000_000L)

    private fun card() =
        PrivateEnvelope(
            "profile",
            "sam_example",
            "Señora Ñandú 🌙",
            "Hola desde el estudio.\nSee you at 7.",
            Artwork.MOON.name,
            1_700_000_000_000L,
        )

    @Test
    fun displayNameIsOneTrimmedLineWithSingleSpaces() {
        assertEquals("Alex Rivera", sanitizeDisplayName("  Alex \n\t Rivera  "))
        assertEquals("Ana María", sanitizeDisplayName("Ana\u0000\u0007María"))
        assertEquals("Studio Demo", sanitizeDisplayName("Studio\u202E   Demo\r\n"))
        assertEquals("", sanitizeDisplayName(" \n\t "))
        assertEquals("José 🌅", sanitizeDisplayName("José 🌅"))
    }

    @Test
    fun displayNameStopsAtFortyCharactersWithoutSplittingEmoji() {
        assertEquals(40, sanitizeDisplayName("a".repeat(80)).length)
        // A cut that ends in a space leaves no trailing space behind.
        assertEquals("a".repeat(39), sanitizeDisplayName("a".repeat(39) + " bcd"))
        val emoji = sanitizeDisplayName("b".repeat(39) + "🌅🌅")
        assertEquals("b".repeat(39), emoji)
        assertFalse(Character.isHighSurrogate(emoji.last()))
    }

    @Test
    fun avatarChoicesAndMonogramFallbacks() {
        assertEquals(10, AVATAR_CHOICES.size)
        assertEquals(Artwork.PAW, avatarArt("PAW"))
        assertNull(avatarArt("CLOCK"))
        assertNull(avatarArt(""))
        assertEquals("S", monogram(AccountProfile(), "@sam_example"))
        assertEquals("Ñ", monogram(AccountProfile("ñandú"), "sam"))
        assertEquals("🌙", monogram(AccountProfile("🌙 Night"), "sam"))
        assertEquals("?", monogram(AccountProfile(), ""))
    }

    @Test
    fun hugePhotosAreSampledDownBeforeDecoding() {
        assertEquals(1, photoSampleSize(256, 256, 256))
        assertEquals(1, photoSampleSize(400, 300, 256))
        assertEquals(2, photoSampleSize(600, 800, 256))
        assertEquals(8, photoSampleSize(4032, 9000, 256))
        assertTrue(4032 / photoSampleSize(4032, 3024, 256) >= 256)
    }

    @Test
    fun noteRoundTripsWithSpanishAndEmoji() {
        val encoded = PrivateTransfer.encrypt(note(), secret)
        assertTrue(encoded.startsWith(PrivateTransfer.PREFIX))
        assertFalse(encoded.contains("water"))
        assertEquals(note(), PrivateTransfer.decrypt(encoded, secret))
        // Surrounding whitespace from a chat app is fine.
        assertEquals(note(), PrivateTransfer.decrypt("  \n$encoded \n", "  $secret "))
    }

    @Test
    fun profileCardRoundTripsWithAvatar() {
        val encoded = PrivateTransfer.encrypt(card(), secret)
        val opened = PrivateTransfer.decrypt(encoded, secret)
        assertEquals(card(), opened)
        assertEquals(Artwork.MOON, avatarArt(opened!!.avatarArt))
    }

    @Test
    fun eachEncryptionUsesFreshSaltAndNonce() {
        val one = PrivateTransfer.encrypt(note(), secret)
        val two = PrivateTransfer.encrypt(note(), secret)
        assertNotEquals(one, two)
        val bytes = Base64.getUrlDecoder().decode(one.removePrefix(PrivateTransfer.PREFIX))
        assertTrue(bytes.size > PrivateTransfer.SALT_BYTES + PrivateTransfer.IV_BYTES + 16)
    }

    @Test
    fun wrongSecretTamperingAndTruncationAreRejected() {
        val encoded = PrivateTransfer.encrypt(card(), secret)
        assertNull(PrivateTransfer.decrypt(encoded, "studio lantern 43"))
        val raw = Base64.getUrlDecoder().decode(encoded.removePrefix(PrivateTransfer.PREFIX))
        for (index in listOf(0, PrivateTransfer.SALT_BYTES, raw.size / 2, raw.size - 1)) {
            val flipped = raw.copyOf()
            flipped[index] = (flipped[index].toInt() xor 1).toByte()
            val text =
                PrivateTransfer.PREFIX +
                    Base64.getUrlEncoder().withoutPadding().encodeToString(flipped)
            assertNull("byte $index", PrivateTransfer.decrypt(text, secret))
        }
        assertNull(PrivateTransfer.decrypt(encoded.dropLast(4), secret))
        assertNull(PrivateTransfer.decrypt(PrivateTransfer.PREFIX + "AAAA", secret))
        assertNull(PrivateTransfer.decrypt(PrivateTransfer.PREFIX + "not base64 !!", secret))
        assertNull(PrivateTransfer.decrypt("", secret))
    }

    @Test
    fun wrongPrefixAndShortSecretAreRejected() {
        val encoded = PrivateTransfer.encrypt(note(), secret)
        assertNull(PrivateTransfer.decrypt(encoded.replace("AMPRIV1:", "AMPRIV2:"), secret))
        assertNull(PrivateTransfer.decrypt(encoded.removePrefix(PrivateTransfer.PREFIX), secret))
        assertNull(PrivateTransfer.decrypt(encoded, "abc"))
        for (weak in listOf("", "     ", "12345", "  1234  "))
            assertThrows(IllegalArgumentException::class.java) {
                PrivateTransfer.encrypt(note(), weak)
            }
        assertNotNull(PrivateTransfer.encrypt(note(), "123456"))
    }

    @Test
    fun overlongOrMalformedEnvelopesAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            PrivateTransfer.encrypt(note("x".repeat(501)), secret)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PrivateTransfer.encrypt(note().copy(kind = "alarm"), secret)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PrivateTransfer.encrypt(note().copy(senderHandle = "s".repeat(33)), secret)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PrivateTransfer.encrypt(note().copy(avatarArt = "CLOCK"), secret)
        }
        // A long display name is shortened rather than refused.
        val long = PrivateTransfer.encrypt(card().copy(displayName = "N".repeat(60)), secret)
        assertEquals(40, PrivateTransfer.decrypt(long, secret)!!.displayName.length)
        val longest = PrivateTransfer.encrypt(note("y".repeat(500)), secret)
        assertEquals(500, PrivateTransfer.decrypt(longest, secret)!!.message.length)

        fun sealed(json: JSONObject) =
            PrivateTransfer.seal(json.toString().toByteArray(Charsets.UTF_8), secret)

        fun valid() =
            JSONObject()
                .put("v", 1)
                .put("kind", "profile")
                .put("from", "sam_example")
                .put("name", "Sam")
                .put("msg", "Hi")
                .put("art", "SUN")
                .put("at", 1L)
        assertNotNull(PrivateTransfer.decrypt(sealed(valid()), secret))
        assertNull(PrivateTransfer.decrypt(sealed(valid().put("msg", "m".repeat(501))), secret))
        assertNull(PrivateTransfer.decrypt(sealed(valid().put("name", "n".repeat(41))), secret))
        assertNull(PrivateTransfer.decrypt(sealed(valid().put("name", "Two\nLines")), secret))
        assertNull(PrivateTransfer.decrypt(sealed(valid().put("from", "s".repeat(33))), secret))
        assertNull(PrivateTransfer.decrypt(sealed(valid().put("from", "../evil")), secret))
        assertNull(PrivateTransfer.decrypt(sealed(valid().put("kind", "alarm")), secret))
        assertNull(PrivateTransfer.decrypt(sealed(valid().put("art", "../../photo")), secret))
        assertNull(PrivateTransfer.decrypt(sealed(valid().put("v", 2)), secret))
        assertNull(PrivateTransfer.decrypt(sealed(valid().apply { remove("at") }), secret))
        assertNull(
            PrivateTransfer.decrypt(
                PrivateTransfer.seal("not json".toByteArray(), secret),
                secret,
            ),
        )
    }

    @Test
    fun allEightExifOrientationsMapToExactTransforms() {
        assertEquals(0 to false, AccountProfileStore.orientationTransform(android.media.ExifInterface.ORIENTATION_NORMAL))
        assertEquals(0 to true, AccountProfileStore.orientationTransform(android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL))
        assertEquals(180 to false, AccountProfileStore.orientationTransform(android.media.ExifInterface.ORIENTATION_ROTATE_180))
        assertEquals(180 to true, AccountProfileStore.orientationTransform(android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL))
        assertEquals(270 to true, AccountProfileStore.orientationTransform(android.media.ExifInterface.ORIENTATION_TRANSPOSE))
        assertEquals(90 to false, AccountProfileStore.orientationTransform(android.media.ExifInterface.ORIENTATION_ROTATE_90))
        assertEquals(90 to true, AccountProfileStore.orientationTransform(android.media.ExifInterface.ORIENTATION_TRANSVERSE))
        assertEquals(270 to false, AccountProfileStore.orientationTransform(android.media.ExifInterface.ORIENTATION_ROTATE_270))
    }
}
