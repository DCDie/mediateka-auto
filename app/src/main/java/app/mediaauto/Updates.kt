package app.mediaauto

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

private const val API = "https://api.github.com/repos/DCDie/mediateka-auto/releases/latest"
private const val MAX_APK = 200L * 1024 * 1024
private const val MAX_JSON = 1L * 1024 * 1024
private const val MAX_NOTES = 2000
private const val DAY_MS = 24L * 60 * 60 * 1000

data class Release(val version: String, val notes: String, val url: String, val size: Long, val sha256: String)

private fun parseVersion(tag: String): List<Long>? =
    Regex("v?(\\d{1,9}(\\.\\d{1,9}){1,3})").matchEntire(tag)?.groupValues?.get(1)?.split('.')?.map { it.toLong() }

/** False whenever either side is not a version number. */
fun isNewer(tag: String, installed: String): Boolean {
    val new = parseVersion(tag) ?: return false
    val old = parseVersion(installed) ?: return false
    for (i in 0 until maxOf(new.size, old.size)) {
        val difference = new.getOrElse(i) { 0 }.compareTo(old.getOrElse(i) { 0 })
        if (difference != 0) return difference > 0
    }
    return false
}

fun allowedDownloadUrl(url: String): URL? =
    httpsUrl(url) { it == "github.com" || it.endsWith(".githubusercontent.com") }

private fun allowedApiUrl(url: String): URL? = httpsUrl(url) { it == "api.github.com" }

/** Null if the release has nothing that could be installed and verified. */
fun parseRelease(json: String): Release? {
    val release = JSONObject(json)
    val tag = release.optString("tag_name")
    if (parseVersion(tag) == null) return null
    val assets = release.optJSONArray("assets") ?: return null
    val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
        .singleOrNull { it.optString("name").endsWith(".apk") } ?: return null
    val digest = Regex("sha256:([0-9a-fA-F]{64})").matchEntire(apk.optString("digest")) ?: return null
    val url = apk.optString("browser_download_url")
    val size = apk.optLong("size")
    if (allowedDownloadUrl(url) == null || size !in 1..MAX_APK) return null
    val notes = if (release.isNull("body")) "" else release.optString("body")
    return Release(
        tag.removePrefix("v"),
        if (notes.length > MAX_NOTES) notes.take(MAX_NOTES) + "…" else notes,
        url,
        size,
        digest.groupValues[1].lowercase(),
    )
}

/** A clock that was set back counts as due. */
fun checkDue(now: Long, last: Long) = now < last || now - last >= DAY_MS

sealed interface Step {
    data object Idle : Step
    data object Checking : Step
    data object Latest : Step
    data object NoRelease : Step
    data object CheckFailed : Step
    data object Available : Step
    data object NeedsPermission : Step
    data object Downloading : Step
    data object Installing : Step
    data class Confirm(val intent: Intent, val session: Int) : Step
    data class Failed(val message: Int) : Step
    data object Installed : Step
}

/** One per process, so that a download goes on while screens change. Main thread only. */
object Updater {
    var step by mutableStateOf<Step>(Step.Idle)
    var release by mutableStateOf<Release?>(null)
        private set

    /** What the automatic check offers; null once answered. */
    var prompt by mutableStateOf<Release?>(null)
    var progress by mutableFloatStateOf(0f)
        private set

    private val scope = MainScope()
    private var download: Job? = null
    private var autoRunning = false
    private val busy: Boolean
        get() = step.let {
            it == Step.Checking || it == Step.Downloading || it == Step.Installing || it is Step.Confirm
        }

    private fun prefs(context: Context) = context.getSharedPreferences("updates", Context.MODE_PRIVATE)

    fun isAuto(context: Context) = prefs(context).getBoolean("auto", true)

    fun setAuto(context: Context, on: Boolean) = prefs(context).edit().putBoolean("auto", on).apply()

    fun installedVersion(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

    fun autoCheck(context: Context) {
        val app = context.applicationContext
        if (autoRunning || busy || !isAuto(app)) return
        if (!checkDue(System.currentTimeMillis(), prefs(app).getLong("checked", 0))) return
        autoRunning = true
        scope.launch {
            // Silent on failure.
            val found = runCatching { fetch(app) }.getOrNull()
            autoRunning = false
            if (found == null || busy || !isNewer(found.version, installedVersion(app))) return@launch
            release = found
            step = Step.Available
            if (found.version != prefs(app).getString("skipped", null)) prompt = found
        }
    }

    fun check(context: Context) {
        val app = context.applicationContext
        if (busy) return
        step = Step.Checking
        scope.launch {
            step = runCatching { fetch(app) }.fold(
                { found ->
                    when {
                        found == null -> Step.NoRelease
                        !isNewer(found.version, installedVersion(app)) -> Step.Latest
                        else -> {
                            release = found
                            Step.Available
                        }
                    }
                },
                { Step.CheckFailed },
            )
        }
    }

    /** Null when nothing usable is published. Remembers the time of a successful answer. */
    private suspend fun fetch(context: Context): Release? {
        val found = withContext(Dispatchers.IO) {
            val connection = openChecked(URL(API), ::allowedApiUrl) {
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "MediatekaAuto")
            }
            try {
                when (val code = connection.responseCode) {
                    HttpURLConnection.HTTP_NOT_FOUND -> null
                    HttpURLConnection.HTTP_OK -> {
                        val body = ByteArrayOutputStream()
                        connection.inputStream.use { it.copyCapped(body, MAX_JSON) }
                        parseRelease(body.toString("UTF-8"))
                    }
                    else -> throw IOException("HTTP $code")
                }
            } finally {
                connection.disconnect()
            }
        }
        prefs(context).edit().putLong("checked", System.currentTimeMillis()).apply()
        return found
    }

    fun later(context: Context) {
        prompt?.let { prefs(context).edit().putString("skipped", it.version).apply() }
        prompt = null
    }

    fun update(context: Context) {
        val app = context.applicationContext
        val target = release ?: return
        if (busy) return
        if (!app.packageManager.canRequestPackageInstalls()) {
            step = Step.NeedsPermission
            return
        }
        progress = 0f
        step = Step.Downloading
        download = scope.launch {
            var failure = R.string.update_download_failed
            try {
                val apk = withContext(Dispatchers.IO) {
                    val file = download(app, target) { progress = it }
                    failure = R.string.update_bad_file
                    verify(app, file, target)
                    file
                }
                failure = R.string.update_failed
                step = Step.Installing
                withContext(Dispatchers.IO) { install(app, apk) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                step = Step.Failed(failure)
            }
        }
    }

    fun resume(context: Context) {
        if (step == Step.NeedsPermission && context.packageManager.canRequestPackageInstalls()) update(context)
    }

    fun openPermissionSettings(context: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
        runCatching { context.startActivity(intent) }.onFailure { step = Step.Failed(R.string.update_failed) }
    }

    fun cancel(context: Context) {
        val confirm = step as? Step.Confirm
        download?.cancel()
        step = Step.Available
        if (confirm != null) {
            runCatching { context.packageManager.packageInstaller.abandonSession(confirm.session) }
        }
    }

    private suspend fun download(context: Context, release: Release, onProgress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val url = allowedDownloadUrl(release.url) ?: throw IOException("Refused")
            val connection = openChecked(url, ::allowedDownloadUrl) {
                setRequestProperty("User-Agent", "MediatekaAuto")
            }
            val temp = File.createTempFile("update", ".tmp", dir)
            try {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP error")
                connection.inputStream.use { input ->
                    temp.outputStream().use { output ->
                        input.copyCapped(output, MAX_APK) {
                            ensureActive()
                            onProgress((it.toFloat() / release.size).coerceAtMost(1f))
                        }
                    }
                }
                val apk = File(dir, "update.apk")
                if (!temp.renameTo(apk)) throw IOException("Rename failed")
                apk
            } finally {
                temp.delete()
                connection.disconnect()
            }
        }

    /** Deletes the file unless it is exactly what was published and a newer build of this app. */
    private fun verify(context: Context, apk: File, release: Release) {
        var good = false
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            apk.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            val manager = context.packageManager
            val info = manager.getPackageArchiveInfo(apk.path, 0)
            good = digest.digest().joinToString("") { "%02x".format(it) } == release.sha256 &&
                info?.packageName == context.packageName &&
                info.longVersionCode > manager.getPackageInfo(context.packageName, 0).longVersionCode
            if (!good) throw IOException("Verification failed")
        } finally {
            if (!good) apk.delete()
        }
    }

    private fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(apk.length())
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("apk", 0, apk.length()).use { output ->
                    apk.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
                // The system fills in the status extras, so the intent has to be mutable.
                val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val result = PendingIntent.getBroadcast(
                    context, id, Intent(context, InstallReceiver::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or mutable,
                )
                session.commit(result.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        } finally {
            apk.delete()
        }
    }
}

/** Not exported: only the installer reaches it, through our own PendingIntent. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        Updater.step = when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm == null) {
                    Step.Failed(R.string.update_failed)
                } else {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    // Blocked silently if the app is in the background; the button on screen opens it then.
                    runCatching { context.startActivity(confirm) }
                    Step.Confirm(confirm, intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1))
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Step.Installed
            PackageInstaller.STATUS_FAILURE_ABORTED -> Step.Failed(R.string.update_aborted)
            PackageInstaller.STATUS_FAILURE_BLOCKED -> Step.Failed(R.string.update_blocked)
            PackageInstaller.STATUS_FAILURE_CONFLICT,
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE,
            -> Step.Failed(R.string.update_conflict)
            PackageInstaller.STATUS_FAILURE_STORAGE -> Step.Failed(R.string.update_storage)
            else -> Step.Failed(R.string.update_failed)
        }
    }
}
