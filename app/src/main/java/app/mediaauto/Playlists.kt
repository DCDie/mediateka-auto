package app.mediaauto

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

data class Entry(
    val category: String,
    val key: String,
    val title: String,
    val art: String?,
    val video: Boolean,
    val durationMs: Long,
)

data class Playlist(val id: String, val name: String, val entries: List<Entry>)

fun Media.toEntry() = Entry(category, key, title, art, video, durationMs)

/** Playlists in one JSON file. Changes throw when they cannot be saved, and then nothing changes. */
class PlaylistStore(
    private val file: File,
    private val read: (File) -> String = { AtomicFile(it).readFully().decodeToString() },
    private val write: (File, String) -> Unit = ::writeAtomically,
) {
    val listeners = CopyOnWriteArrayList<() -> Unit>()
    private var writable = true
    private var playlists = load()

    private fun load(): List<Playlist> {
        val text = try {
            read(file)
        } catch (e: FileNotFoundException) {
            return emptyList()
        } catch (e: IOException) {
            writable = false // Unreadable is not empty: never write over it.
            return emptyList()
        }
        return try {
            parse(text)
        } catch (e: Exception) {
            var aside = File(file.path + ".bad")
            if (aside.exists()) aside = File(file.path + ".${System.currentTimeMillis()}.bad")
            writable = file.renameTo(aside)
            emptyList()
        }
    }

    @Synchronized
    fun all(): List<Playlist> = playlists

    fun get(id: String): Playlist? = all().find { it.id == id }

    fun create(name: String): String {
        val id = UUID.randomUUID().toString()
        change { it + Playlist(id, name, emptyList()) }
        return id
    }

    fun rename(id: String, name: String) = edit(id) { it.copy(name = name) }

    fun delete(id: String) = change { all -> all.filterNot { it.id == id } }

    /** Returns how many were new to the playlist. */
    @Synchronized
    fun add(id: String, entries: List<Entry>): Int {
        val before = get(id)?.entries ?: return 0
        val known = before.mapTo(HashSet()) { it.key }
        val fresh = entries.filter { known.add(it.key) }.take(QUEUE_CAP)
        if (fresh.isNotEmpty()) edit(id) { it.copy(entries = before + fresh) }
        return fresh.size
    }

    fun remove(id: String, key: String) = edit(id) { p -> p.copy(entries = p.entries.filterNot { it.key == key }) }

    fun move(id: String, key: String, delta: Int) = edit(id) { playlist ->
        val from = playlist.entries.indexOfFirst { it.key == key }
        val to = from + delta
        if (from < 0 || to !in playlist.entries.indices) return@edit playlist
        playlist.copy(entries = playlist.entries.toMutableList().apply { add(to, removeAt(from)) })
    }

    private fun edit(id: String, transform: (Playlist) -> Playlist) =
        change { all -> all.map { if (it.id == id) transform(it) else it } }

    private fun change(transform: (List<Playlist>) -> List<Playlist>) {
        synchronized(this) {
            if (!writable) throw IOException("Playlist file is not writable")
            val next = transform(playlists)
            write(file, serialize(next))
            playlists = next
        }
        listeners.forEach { it() }
    }

    private fun serialize(value: List<Playlist>) = JSONArray(
        value.map { playlist ->
            JSONObject().put("id", playlist.id).put("name", playlist.name).put(
                "entries",
                JSONArray(
                    playlist.entries.map {
                        JSONObject().put("category", it.category).put("key", it.key).put("title", it.title)
                            .put("art", it.art).put("video", it.video).put("durationMs", it.durationMs)
                    },
                ),
            )
        },
    ).toString()

    private fun parse(text: String): List<Playlist> {
        val array = JSONArray(text)
        return (0 until array.length()).map { i ->
            val playlist = array.getJSONObject(i)
            val entries = playlist.getJSONArray("entries")
            Playlist(
                playlist.getString("id"),
                playlist.getString("name"),
                (0 until entries.length()).map { j ->
                    val it = entries.getJSONObject(j)
                    Entry(
                        it.getString("category"), it.getString("key"), it.getString("title"),
                        it.optString("art").ifEmpty { null }, it.getBoolean("video"), it.getLong("durationMs"),
                    )
                },
            )
        }
    }

    companion object {
        @Volatile
        private var instance: PlaylistStore? = null

        fun of(context: Context): PlaylistStore = instance ?: synchronized(this) {
            instance ?: PlaylistStore(File(context.filesDir, "playlists.json")).also { instance = it }
        }
    }
}

private fun writeAtomically(file: File, text: String) {
    val atomic = AtomicFile(file)
    val stream = atomic.startWrite()
    try {
        stream.write(text.toByteArray())
        atomic.finishWrite(stream)
    } catch (e: IOException) {
        atomic.failWrite(stream)
        throw e
    }
}
