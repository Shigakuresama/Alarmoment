package app.bridgealarm

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MediaLibraryTest {
    @get:Rule val root = TemporaryFolder()
    private val dir by lazy { root.newFolder("scene-media") }
    private var durable = emptyList<MediaItem>()
    private var complete = false
    private var thumbnails = 0

    private fun open() =
        MediaLibrary(
            dir,
            { 300 * MB },
            {
                thumbnails++
                it.take(2).toByteArray()
            },
            { rows, marker ->
                durable = rows
                complete = marker
            },
            durable,
            complete,
        )

    @Test
    fun deduplicatesAcrossRestartsAndWritesThumbnailOnce() {
        val bytes = "unique".toByteArray()
        val entry = open().add(bytes, false)
        assertEquals(digest("unique"), entry.mediaId)
        assertEquals(entry, open().add(bytes, false))
        assertEquals(1, thumbnails)
        assertArrayEquals(bytes, dir.media(entry.mediaId).readBytes())
        assertArrayEquals(bytes.copyOf(2), dir.thumb(entry.mediaId).readBytes())
        assertEquals(8L, entry.bytes)
        assertEquals(1, durable.size)
        assertTrue(THUMB_EDGE <= 320 && CACHE_BYTES <= 16 * MB)
        listOf("lost.part", "lost.tmp", "missing.media").forEach { File(dir, it).createNewFile() }
        open().sweep()
        assertEquals(2, dir.listFiles()!!.size)
    }

    @Test
    fun limitsIncludeIncomingFileAndReserve() {
        for (q in LibraryQuota.entries) {
            q.check(List(q.count - 1) { 1L }, q.bytes - q.count + 1)
            assertThrows(LibraryFull::class.java) { q.check(List(q.count) { 1L }, 1) }
            assertThrows(LibraryFull::class.java) { q.check(listOf(q.bytes - 1), 2) }
        }
        reserve(101 * MB, MB)
        assertThrows(StorageLow::class.java) { reserve(100 * MB - 1) }
        assertThrows(StorageLow::class.java) { reserve(101 * MB, MB + 1) }
    }

    @Test
    fun lockedMigrationIsANoopAndFailedPointerCommitReplays() {
        val old = File(root.root, "ring-scene.jpg").apply { writeText("old") }
        val category =
            File(root.root, "ring-scene-${digest("office")}.media").apply { writeText("work") }
        val orphan =
            File(root.root, "ring-scene-${digest("gone")}.media").apply { writeText("orphan") }
        val owners = listOf("", "office")
        open().migrate(false, owners) { fail() }
        assertTrue(old.exists() && durable.isEmpty())
        assertThrows(IllegalStateException::class.java) {
            open().migrate(true, owners) { error("interrupted") }
        }
        assertTrue(old.exists() && category.exists() && orphan.exists() && !complete)
        open().migrate(true, owners) {
            assertTrue(old.exists())
            assertEquals(mapOf("" to digest("old"), "office" to digest("work")), it)
        }
        assertTrue(complete)
        assertFalse(old.exists() || category.exists() || orphan.exists())
        open().migrate(true, owners) { fail() }
        assertEquals(3, durable.size)
        assertEquals(3, thumbnails)
    }

    private fun legacy(name: String, token: String) {
        val frame =
            listOf(33, 249, 4, 0, 10, 0, 0, 0, 44, 0, 0, 0, 0, 1, 0, 1, 0, 0, 2, 2, 68, 1, 0)
        val gif = listOf(1, 0, 1, 0, 128, 0, 0, 0, 0, 0, 255, 255, 255) + frame + frame + 59
        File(root.root, name)
            .writeBytes(
                ("AMG1" + token + "GIF89a").toByteArray() + gif.map { it.toByte() }.toByteArray(),
            )
    }

    @Test
    fun aGifFromBeforeTheLibraryPlaysWhenItsFileIsRecoveredLater() {
        val file = File(root.root, "ring-scene.media")
        file.writeBytes(("AMG1" + "a".repeat(36) + "BROKEN").toByteArray())
        assertFalse(open().migrate(true, listOf("")) {})
        assertTrue(durable.isEmpty())
        // The GIFs already in the library are switched on once, before this one arrives.
        open().playOlderThan(Long.MAX_VALUE)
        legacy(file.name, "a".repeat(36))
        assertTrue(open().migrate(true, listOf("")) {})
        assertTrue(durable.single().isGif)
        assertTrue(durable.single().gifApproved)
    }

    @Test
    fun aRecoveredCopyLeavesAGifHeldStillAlone() {
        legacy("ring-scene.media", "a".repeat(36))
        legacy("ring-scene-${digest("work")}.media", "b".repeat(36))
        open().migrate(true, listOf("", "work")) { assertEquals(1, it.values.toSet().size) }
        val id = durable.single().mediaId
        open().approve(id, false)
        complete = false
        legacy("ring-scene.media", "a".repeat(36))
        open().migrate(true, listOf("")) {}
        assertEquals(id, durable.single().mediaId)
        assertFalse(durable.single().gifApproved)
    }

    @Test
    fun deletingCategoryKeepsSharedFileAndDeleteDetachesBeforeUnlink() {
        val db = open()
        val id = db.add(byteArrayOf(1, 2, 3), false).mediaId
        val options = OptionStore(MemoryPrefs())
        options.linkMedia(mapOf("" to id, "work" to id))
        options.setFaceOverride("work", AlarmFace.PHOTO)
        options.clearCategory("work")
        assertEquals("", options.mediaId("work"))
        assertEquals(id, options.mediaId(""))
        assertTrue(dir.media(id).exists())
        assertThrows(IllegalStateException::class.java) { db.delete(id) { error("commit failed") } }
        db.delete(id) {
            assertTrue(dir.media(id).exists())
            options.detach(id)
        }
        assertEquals("", options.mediaId(""))
        assertFalse(dir.media(id).exists() || dir.thumb(id).exists())
    }

    @Test
    fun interruptedLegacyAtomicWriteUsesBackupAndCurrentDefaultWinsOverJpg() {
        val current = File(root.root, "ring-scene.media").apply { writeText("incomplete") }
        val backup = File(root.root, "ring-scene.media.bak").apply { writeText("current") }
        File(root.root, "ring-scene.jpg").writeText("older")
        open().migrate(true, listOf("")) {
            assertEquals(mapOf("" to digest("current")), it)
            assertTrue(current.exists())
        }
        assertFalse(backup.exists() || current.exists())
        assertEquals(setOf(digest("current"), digest("older")), durable.map { it.mediaId }.toSet())
    }

    @Test
    fun reserveIsRecheckedAfterWritingAndBeforePublishing() {
        var calls = 0
        val db =
            MediaLibrary(
                dir,
                { if (++calls < 3) 200 * MB else 99 * MB },
                { it },
                { _, _ -> fail() },
                emptyList(),
                true,
            )
        assertThrows(StorageLow::class.java) { db.add(byteArrayOf(1), false) }
        assertTrue(dir.listFiles()!!.isEmpty())
        assertTrue(db.items.isEmpty())
    }

    @Test
    fun newlyImportedGifIsStillUntilApprovedForItsOwnHash() {
        val db = open()
        val first = db.add(byteArrayOf(1), true)
        assertFalse(first.gifApproved)
        db.approve(first.mediaId, true)
        assertTrue(open().add(byteArrayOf(1), true).gifApproved)
        assertFalse(open().add(byteArrayOf(2), true).gifApproved)
    }

    @Test
    fun clipsFromOlderVersionsPlayWithoutTouchingLaterChoices() {
        val db = open()
        val old = db.add(byteArrayOf(1), true)
        val photo = db.add(byteArrayOf(2), false)
        val released = old.createdAt + 1
        durable = durable.map { if (it.mediaId == photo.mediaId) it.copy(createdAt = 1) else it }
        val held = MediaItem("c".repeat(64), true, 1, released)
        durable = durable + held
        open().playOlderThan(released)
        assertTrue(durable.single { it.mediaId == old.mediaId }.gifApproved)
        assertFalse(durable.single { it.mediaId == photo.mediaId }.gifApproved)
        assertFalse(durable.single { it.mediaId == held.mediaId }.gifApproved)
    }

    @Test
    fun oneCorruptLegacyFileDoesNotBlockGoodFiles() {
        val good = File(root.root, "ring-scene.jpg").apply { writeText("good") }
        val corrupt =
            File(root.root, "ring-scene-${digest("bad")}.media").apply {
                writeBytes(("AMG1" + "c".repeat(36) + "BROKEN").toByteArray())
            }
        val links = mutableMapOf<String, String>()
        val done = open().migrate(true, listOf("", "bad")) { links.putAll(it) }
        assertFalse(done)
        assertFalse(complete)
        assertEquals(mapOf("" to digest("good")), links)
        assertEquals(listOf(digest("good")), durable.map { it.mediaId })
        assertFalse(good.exists())
        assertTrue(corrupt.exists())
    }

    @Test
    fun legacyMigrationExemptsOverQuotaSetsWhileNewImportsStillEnforceLimits() {
        repeat(LibraryQuota.MEDIA.count + 2) { i ->
            val name =
                if (i == 0) "ring-scene.jpg" else "ring-scene-${digest("cat-$i")}.media"
            File(root.root, name).writeText("legacy-$i")
        }
        val owners = listOf("") + (1..LibraryQuota.MEDIA.count + 1).map { "cat-$it" }
        val links = mutableMapOf<String, String>()
        val done = open().migrate(true, owners) { links.putAll(it) }
        assertTrue(done)
        assertTrue(complete)
        assertEquals(LibraryQuota.MEDIA.count + 2, durable.size)
        assertEquals(LibraryQuota.MEDIA.count + 2, links.size)
        assertThrows(LibraryFull::class.java) { open().add("brand-new".toByteArray(), false) }
    }

    @Test
    fun legacyMigrationSucceedsWithLowFreeSpaceWhileNewImportsAreBlocked() {
        File(root.root, "ring-scene.jpg").writeText("legacy-low-space")
        val db =
            MediaLibrary(
                dir,
                { 20 * MB },
                { it.take(2).toByteArray() },
                { rows, marker ->
                    durable = rows
                    complete = marker
                },
                durable,
                complete,
            )
        val links = mutableMapOf<String, String>()
        assertTrue(db.migrate(true, listOf("")) { links.putAll(it) })
        assertEquals(mapOf("" to digest("legacy-low-space")), links)
        assertThrows(StorageLow::class.java) { db.add("brand-new".toByteArray(), false) }
    }
}
