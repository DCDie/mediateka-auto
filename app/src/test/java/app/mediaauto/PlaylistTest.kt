package app.mediaauto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class PlaylistTest {
    @get:Rule
    val folder = TemporaryFolder()

    // AtomicFile is Android-only, so the tests read and write the plain file.
    private fun store(file: File) = PlaylistStore(file, { it.readText() }, { f, text -> f.writeText(text) })

    private fun entry(key: String) = Entry("Cat", key, "Title $key", null, false, 1000)

    private fun PlaylistStore.keys(id: String) = get(id)!!.entries.map { it.key }

    @Test
    fun addsWithoutDuplicatesMovesAndPersists() {
        val file = File(folder.root, "p.json")
        val store = store(file)
        val id = store.create("Mine")
        assertEquals(2, store.add(id, listOf(entry("a"), entry("b"), entry("a"))))
        assertEquals(1, store.add(id, listOf(entry("b"), entry("c"))))
        store.move(id, "c", -1)
        store.move(id, "a", -1)
        assertEquals(listOf("a", "c", "b"), store.keys(id))
        store.remove(id, "c")
        store.rename(id, "New name")
        val again = store(file)
        assertEquals("New name", again.get(id)!!.name)
        assertEquals(listOf(entry("a"), entry("b")), again.get(id)!!.entries)
        again.delete(id)
        assertTrue(store(file).all().isEmpty())
    }

    @Test
    fun corruptFileIsKeptAside() {
        val file = File(folder.root, "p.json").apply { writeText("{broken") }
        val store = store(file)
        assertTrue(store.all().isEmpty())
        store.create("Mine")
        assertEquals("{broken", File(folder.root, "p.json.bad").readText())
        assertEquals(1, store(file).all().size)
    }

    @Test
    fun failedWriteChangesNothing() {
        val store = PlaylistStore(File(folder.root, "p.json"), { it.readText() }, { _, _ -> throw IOException() })
        assertThrows(IOException::class.java) { store.create("Mine") }
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun unreadableFileIsNotOverwritten() {
        val file = File(folder.root, "p.json").apply { writeText("keep") }
        val store = PlaylistStore(file, { throw IOException() }, { f, text -> f.writeText(text) })
        assertThrows(IOException::class.java) { store.create("Mine") }
        assertEquals("keep", file.readText())
    }
}
