package app.mediaauto

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest

private const val MAX_BYTES = 10L * 1024 * 1024

fun httpsUrl(url: String, hostAllowed: (String) -> Boolean): URL? {
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    val host = uri.host?.lowercase() ?: return null
    val allowed = uri.scheme == "https" && uri.rawUserInfo == null && hostAllowed(host)
    return if (allowed) uri.toURL() else null
}

fun allowedImageUrl(url: String): URL? = httpsUrl(url) { it == "jw-cdn.org" || it.endsWith(".jw-cdn.org") }

/** Follows redirects by hand, so that [allowed] checks every hop. The caller disconnects the result. */
fun openChecked(
    start: URL,
    allowed: (String) -> URL?,
    configure: HttpURLConnection.() -> Unit = {},
): HttpURLConnection {
    var url = start
    repeat(4) {
        val connection = url.openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        connection.configure()
        val code = try {
            connection.responseCode
        } catch (e: IOException) {
            connection.disconnect()
            throw e
        }
        if (code !in 300..399) return connection
        val location = connection.getHeaderField("Location")
        connection.disconnect()
        url = location?.let { allowed(URL(url, it).toString()) } ?: throw IOException("Redirect refused")
    }
    throw IOException("Too many redirects")
}

/** Copies at most [max] bytes and fails on more. */
fun InputStream.copyCapped(output: OutputStream, max: Long, progress: (Long) -> Unit = {}) {
    val buffer = ByteArray(16 * 1024)
    var total = 0L
    while (true) {
        val read = read(buffer)
        if (read < 0) return
        total += read
        if (total > max) throw IOException("Too large")
        output.write(buffer, 0, read)
        progress(total)
    }
}

/** Android Auto accepts only content:// artwork. Exported, so it fetches nothing but jw-cdn.org images. */
class ArtworkProvider : ContentProvider() {
    companion object {
        fun uriFor(url: String): Uri =
            Uri.Builder().scheme("content").authority("app.mediaauto.art").appendQueryParameter("u", url).build()
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Read-only")
        val url = uri.getQueryParameter("u")?.let(::allowedImageUrl) ?: throw FileNotFoundException("Refused")
        val dir = File(context!!.cacheDir, "art").apply { mkdirs() }
        val name = MessageDigest.getInstance("SHA-256").digest(url.toString().toByteArray())
            .joinToString("") { "%02x".format(it) }
        val file = File(dir, name)
        if (!file.exists()) {
            try {
                download(url, file)
            } catch (e: IOException) {
                throw FileNotFoundException(e.message)
            }
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun download(start: URL, target: File) {
        val connection = openChecked(start, ::allowedImageUrl)
        try {
            val code = connection.responseCode
            if (code != 200 || connection.contentType?.startsWith("image/") != true) {
                throw IOException("Not an image: HTTP $code")
            }
            val temp = File.createTempFile("art", ".tmp", target.parentFile)
            try {
                connection.inputStream.use { input -> temp.outputStream().use { input.copyCapped(it, MAX_BYTES) } }
                if (!temp.renameTo(target)) throw IOException("Rename failed")
            } finally {
                temp.delete()
            }
        } finally {
            connection.disconnect()
        }
    }

    override fun onCreate() = true
    override fun getType(uri: Uri) = "image/*"
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
}
