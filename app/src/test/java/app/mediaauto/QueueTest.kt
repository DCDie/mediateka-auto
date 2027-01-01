package app.mediaauto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.Executors

class QueueTest {
    private fun media(key: String, category: String = "c") =
        Media(category, key, key, false, 0, null, emptyList())

    private fun category(key: String, vararg subs: Category, media: List<Media> = emptyList(), type: String = "container") =
        Category(key, key, null, subs.toList(), media, type)

    @Test
    fun parsesIds() {
        assertEquals(MediaRef.Folder("Audio"), parseId("cat/Audio"))
        assertEquals(MediaRef.Track("Cat", "pub-a_1"), parseId("media/Cat/pub-a_1"))
        assertEquals(MediaRef.Playlist("1-b"), parseId("pl/1-b"))
        assertEquals(MediaRef.PlaylistItem("p", "C", "k"), parseId("plitem/p/C/k"))
        assertEquals(MediaRef.Bulk(true, false, "Audio"), parseId("shuffle/cat/Audio"))
        assertEquals(MediaRef.Bulk(true, true, "p"), parseId("shuffle/pl/p"))
        assertEquals(MediaRef.Bulk(false, false, "Audio"), parseId("play/cat/Audio"))
        assertEquals(MediaRef.Bulk(false, true, "p"), parseId("play/pl/p"))
        listOf(
            "", "root", "playlists", "cat/", "cat/../x", "cat/a?b", "media/Cat", "media/Cat/", "media//k",
            "media/Cat/a/b", "shuffle/x/Audio", "shuffle/cat/", "play/Audio", "pl/a b", "plitem/p/C", "other/a",
        ).forEach { assertNull(it, parseId(it)) }
    }

    @Test
    fun capsQueues() {
        val items = (0 until 500).toList()
        assertEquals((0 until 200).toList() to 0, bulk(items, shuffle = false))
        val (queue, start) = bulk(items, shuffle = true)
        assertEquals(200, queue.toSet().size)
        assertTrue(start in queue.indices)
        listOf(0, 199, 300, 499).forEach {
            val (cut, index) = window(items, it)
            assertEquals(200, cut.size)
            assertEquals(it, cut[index])
        }
        assertThrows(IllegalArgumentException::class.java) { window(items, -1) }
        assertThrows(IllegalArgumentException::class.java) { bulk(emptyList<Int>(), shuffle = true) }
    }

    @Test
    fun collectsRecursivelyWithoutDuplicates() {
        val pool = Executors.newFixedThreadPool(2)
        val top = category("top", category("one"), category("two"), category("broken"))
        val found = collectAll(top, pool) { key ->
            when (key) {
                "one" -> category("one", category("a", media = listOf(media("x"), media("y")), type = "ondemand"))
                "two" -> category("two", category("deeper"))
                "deeper" -> category("deeper", category("b", media = listOf(media("y"), media("z")), type = "ondemand"))
                else -> throw IOException("down")
            }
        }
        assertEquals(listOf("x", "y", "z"), found.map { it.key })
        assertThrows(IOException::class.java) { collectAll(top, pool) { throw IOException("down") } }
        pool.shutdown()
    }

    @Test
    fun resolvesEntriesLoadingEachCategoryOnce() {
        val entries = listOf("a" to "one", "b" to "gone", "c" to "broken", "d" to "one")
            .map { (key, category) -> Entry(category, key, key, null, false, 0) }
        val loaded = mutableListOf<String>()
        val found = resolveEntries(entries) { category ->
            loaded += category
            if (category == "broken") throw IOException("down")
            listOf(media("a", category), media("d", category))
        }
        assertEquals(listOf("a", "d"), found.map { it.key })
        assertEquals(listOf("one", "gone", "broken"), loaded)
        assertThrows(IllegalStateException::class.java) { resolveEntries(entries) { emptyList() } }
    }

    @Test
    fun formatsDurations() {
        assertEquals("4:14", formatDuration(254_000))
        assertEquals("1:02:03", formatDuration(3_723_000))
    }
}
