package app.mediaauto

import kotlin.random.Random

const val QUEUE_CAP = 200
const val PLAYLISTS_ID = "playlists"
const val SHUFFLE_PREFIX = "shuffle/"

/** A media id. It says what to play and which queue goes with it. */
sealed interface MediaRef {
    data class Track(val category: String, val key: String) : MediaRef
    data class Folder(val category: String) : MediaRef
    data class Playlist(val id: String) : MediaRef
    data class PlaylistItem(val id: String, val category: String, val key: String) : MediaRef
    data class Bulk(val shuffle: Boolean, val playlist: Boolean, val source: String) : MediaRef
}

// Ids come from any client of the exported service, hence the strict check of every part.
fun parseId(id: String): MediaRef? {
    val parts = id.split("/")
    fun ok(vararg indexes: Int) = indexes.all { KEY.matches(parts[it]) }
    return when {
        parts.size == 2 && parts[0] == "cat" && ok(1) -> MediaRef.Folder(parts[1])
        parts.size == 2 && parts[0] == "pl" && ok(1) -> MediaRef.Playlist(parts[1])
        parts.size == 3 && parts[0] == "media" && ok(1) && parts[2].isNotEmpty() ->
            MediaRef.Track(parts[1], parts[2])
        parts.size == 3 && parts[0] in listOf("shuffle", "play") && parts[1] in listOf("cat", "pl") && ok(2) ->
            MediaRef.Bulk(parts[0] == "shuffle", parts[1] == "pl", parts[2])
        parts.size == 4 && parts[0] == "plitem" && ok(1, 2) && parts[3].isNotEmpty() ->
            MediaRef.PlaylistItem(parts[1], parts[2], parts[3])
        else -> null
    }
}

/** The queue of a "play all" or "shuffle all" and the item to start with. */
fun <T> bulk(items: List<T>, shuffle: Boolean, random: Random = Random): Pair<List<T>, Int> {
    require(items.isNotEmpty()) { "Nothing to play" }
    if (!shuffle) return items.take(QUEUE_CAP) to 0
    val queue = items.shuffled(random).take(QUEUE_CAP)
    return queue to random.nextInt(queue.size)
}

/** At most [QUEUE_CAP] items around the picked one. */
fun <T> window(items: List<T>, index: Int): Pair<List<T>, Int> {
    require(index in items.indices) { "Not in the queue" }
    val from = index.coerceAtMost((items.size - QUEUE_CAP).coerceAtLeast(0))
    return items.subList(from, minOf(items.size, from + QUEUE_CAP)) to index - from
}

/** Fresh media for saved entries, one load per category; what is gone from the catalogue is skipped. */
fun resolveEntries(entries: List<Entry>, load: (String) -> List<Media>): List<Media> {
    var failure: Throwable? = null
    val found = entries.map { it.category }.distinct().associateWith { category ->
        runCatching { load(category).associateBy { it.key } }.onFailure { failure = it }.getOrDefault(emptyMap())
    }
    return entries.mapNotNull { found[it.category]?.get(it.key) }
        .also { if (it.isEmpty()) throw IllegalStateException("Nothing to play", failure) }
}

fun formatDuration(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    val tail = "%02d".format(seconds % 60)
    return if (seconds < 3600) "${seconds / 60}:$tail" else "%d:%02d:%s".format(seconds / 3600, seconds / 60 % 60, tail)
}
