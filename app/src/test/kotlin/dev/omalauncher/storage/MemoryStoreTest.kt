package dev.omalauncher.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class MemoryStoreTest {
    private fun store(): Pair<MemoryStore, File> {
        val dir = createTempDirectory("memory").toFile()
        return MemoryStore(File(dir, "memory")) to dir
    }

    @Test fun addsListsAndReadsBack() {
        val (memory, root) = store()
        try {
            val entry = memory.add("# Plans\nBuy milk and call mom", now = 1000)
            assertEquals("Plans", entry.title)
            assertTrue(entry.id.startsWith("1000-"))
            assertEquals("# Plans\nBuy milk and call mom\n", memory.get(entry.id))
            assertEquals(listOf(entry.id), memory.list().map { it.id })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun searchesCaseInsensitivelyWithSnippet() {
        val (memory, root) = store()
        try {
            val entry = memory.add("Remember to buy MILK tomorrow", now = 1000)
            val hits = memory.search("milk")
            assertEquals(1, hits.size)
            assertEquals(entry.id, hits.first().entry.id)
            assertTrue(hits.first().snippet.contains("MILK"))
            assertTrue(memory.search("nothing-like-this").isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun deletesAndRejectsUnsafeIds() {
        val (memory, root) = store()
        try {
            val entry = memory.add("temporary", now = 1000)
            assertNull(memory.get("../outside"))
            assertFalse(memory.delete("../outside"))
            assertTrue(memory.delete(entry.id))
            assertNull(memory.get(entry.id))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun linksNotesBySharedWords() {
        val (memory, root) = store()
        try {
            val first = memory.add("deploy release notes for quest headset", now = 1000)
            val second = memory.add("quest headset release plan", now = 2000)
            val third = memory.add("shopping list", now = 3000)
            val related = MemoryLinks.related(memory.list(), first)
            assertEquals(listOf(second.id), related.map { it.id })
            assertFalse(related.map { it.id }.contains(third.id))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun savesTextFileAndRejectsBinary() {
        val (memory, root) = store()
        try {
            val entry = memory.addFile("notes.md", "# Notes\nline two".toByteArray(), now = 1000)
            assertEquals("notes.md", entry.title)
            assertTrue(memory.get(entry.id)!!.contains("line two"))
            var failed = false
            try {
                memory.addFile("image.png", byteArrayOf(0, 1, 2))
            } catch (e: IllegalArgumentException) {
                failed = true
            }
            assertTrue(failed)
        } finally {
            root.deleteRecursively()
        }
    }
}
