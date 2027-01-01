package app.mediaauto

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

private const val LANG = "U"
private const val API = "https://b.jw-cdn.org/apis/mediator/v1/categories"
private const val CACHE_NANOS = 3_600_000_000_000L
val KEY = Regex("[A-Za-z0-9_-]+")

data class MediaFile(val url: String, val mimeType: String, val height: Int, val subtitled: Boolean)

data class Media(
    val category: String,
    val key: String,
    val title: String,
    val video: Boolean,
    val durationMs: Long,
    val art: String?,
    val files: List<MediaFile>,
    val categoryName: String = "",
    /** Art for 16:9 cards; [art] prefers square. */
    val wide: String? = art,
)

data class Category(
    val key: String,
    val name: String,
    val art: String?,
    val subcategories: List<Category>,
    val media: List<Media>,
    val type: String = "",
)

object Catalog {
    private val cache = ConcurrentHashMap<String, Pair<Long, Category>>()

    // Separate from the service's pool: its threads wait for these, and these submit nothing themselves.
    private val fanOut = Executors.newFixedThreadPool(6) { Thread(it).apply { isDaemon = true } }

    /** Blocking. Every playable item under [key]. */
    fun all(key: String): List<Media> =
        collectAll(category(key, nested = true), fanOut) { category(it, nested = true) }

    // shortcut: searches only Audio and LatestVideos, so older videos are not found;
    // use all("VideoOnDemand") if that is ever needed.
    fun search(query: String): List<Media> =
        (category("Audio", nested = true).subcategories.flatMap { it.media } + category("LatestVideos").media)
            .filter { it.title.contains(query.trim(), ignoreCase = true) }
            .distinctBy { it.key }

    /** What [category] would return without the network, if it is fresh. */
    fun cached(key: String): Category? =
        cache[url(key, false)]?.takeIf { System.nanoTime() - it.first < CACHE_NANOS }?.second

    private fun url(key: String, nested: Boolean) =
        "$API/$LANG/$key?detailed=1&clientType=www" + if (nested) "" else "&mediaLimit=0"

    /** Blocking. [nested] also loads the media of subcategories, which is much heavier. */
    fun category(key: String, nested: Boolean = false): Category {
        // Keys arrive in media ids from any client of the exported service.
        require(KEY.matches(key)) { "Bad category key" }
        val url = url(key, nested)
        cache[url]?.let { (time, category) -> if (System.nanoTime() - time < CACHE_NANOS) return category }
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 20_000
        val text = try {
            if (connection.responseCode !in 200..299) throw IOException("HTTP ${connection.responseCode}")
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
        return parseCategory(JSONObject(text).getJSONObject("category")).also { cache[url] = System.nanoTime() to it }
    }
}

/** Own media, or everything below: branches are loaded in parallel, one failing branch is skipped. */
fun collectAll(top: Category, pool: ExecutorService, load: (String) -> Category): List<Media> {
    if (top.media.isNotEmpty()) return top.media.distinctBy { it.key }
    val failures = ConcurrentHashMap.newKeySet<Exception>()
    fun walk(category: Category, depth: Int): List<Media> = when {
        category.media.isNotEmpty() -> category.media
        category.type != "container" || depth > 2 -> emptyList()
        else -> try {
            val full = if (category.subcategories.isEmpty()) load(category.key) else category
            if (full.media.isNotEmpty()) full.media else full.subcategories.flatMap { walk(it, depth + 1) }
        } catch (e: Exception) {
            failures.add(e)
            emptyList()
        }
    }
    val found = top.subcategories.map { sub -> pool.submit<List<Media>> { walk(sub, 1) } }
        .flatMap { it.get() }
        .distinctBy { it.key }
    if (found.isEmpty()) failures.firstOrNull()?.let { throw IOException("Nothing loaded", it) }
    return found
}

fun parseCategory(json: JSONObject): Category {
    val key = json.getString("key")
    val name = json.optString("name", key)
    return Category(
        key = key,
        name = name,
        art = parseArt(json.optJSONObject("images")),
        subcategories = json.optJSONArray("subcategories").objects().map(::parseCategory),
        media = json.optJSONArray("media").objects()
            .mapNotNull { parseMedia(key, it)?.copy(categoryName = name) },
        type = json.optString("type"),
    )
}

private fun parseMedia(category: String, json: JSONObject): Media? {
    val files = json.optJSONArray("files").objects().mapNotNull { file ->
        val url = file.optString("progressiveDownloadURL")
        if (!url.startsWith("https://")) return@mapNotNull null
        MediaFile(
            url = url,
            mimeType = file.optString("mimetype"),
            height = file.optString("label").removeSuffix("p").toIntOrNull() ?: 0,
            subtitled = file.optBoolean("subtitled"),
        )
    }
    val key = json.optString("naturalKey")
    if (files.isEmpty() || key.isEmpty()) return null
    return Media(
        category = category,
        key = key,
        title = json.optString("title", key),
        video = json.optString("type") == "video",
        durationMs = (json.optDouble("duration", 0.0) * 1000).toLong(),
        art = parseArt(json.optJSONObject("images")),
        files = files,
        wide = parseArt(json.optJSONObject("images"), listOf("lsr", "wss", "pnr", "sqr")),
    )
}

private fun parseArt(images: JSONObject?, shapes: List<String> = listOf("sqr", "lsr", "wss", "pnr")): String? =
    shapes.firstNotNullOfOrNull { shape ->
        val sizes = images?.optJSONObject(shape) ?: return@firstNotNullOfOrNull null
        listOf("lg", "xl", "sm").map { sizes.optString(it) }.firstOrNull { it.startsWith("https://") }
    }

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

/** The car plays only the sound, so it takes the smallest file; the phone takes the best up to 720p. */
fun pickFile(files: List<MediaFile>, car: Boolean): MediaFile {
    val candidates = files.filterNot { it.subtitled }.ifEmpty { files }
    val smallest = candidates.minBy { it.height }
    return if (car) smallest else candidates.filter { it.height <= 720 }.maxByOrNull { it.height } ?: smallest
}
