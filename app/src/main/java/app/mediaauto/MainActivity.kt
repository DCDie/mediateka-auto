package app.mediaauto

import android.content.ComponentName
import android.os.Bundle
import android.view.Display
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

/** The player as the UI sees it. */
class PlayerState {
    var controller by mutableStateOf<MediaController?>(null)

    /** Bumped on every player event; read it to follow anything of the controller. */
    var version by mutableIntStateOf(0)

    /** Separate from [version], so that lists recompose only when the track changes. */
    var playingKey by mutableStateOf<String?>(null)
    var fullPlayer by mutableStateOf(false)
    var openOnVideo = false

    fun update(player: Player) {
        playingKey = player.currentMediaItem?.mediaId?.substringAfterLast('/')
        version++
    }

    fun play(mediaId: String, video: Boolean = false) {
        val player = controller ?: return
        openOnVideo = true
        if (video) fullPlayer = true
        player.setMediaItem(MediaItem.Builder().setMediaId(mediaId).build())
        player.prepare()
        player.play()
    }
}

class MainActivity : ComponentActivity() {
    private val state = PlayerState()
    private var future: ListenableFuture<MediaController>? = null
    private var onCarScreen = false

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = state.update(player)

        // A video that has just been picked opens the full player.
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (state.openOnVideo && reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                state.openOnVideo = false
                if (mediaItem?.mediaMetadata?.mediaType == MediaMetadata.MEDIA_TYPE_VIDEO) state.fullPlayer = true
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            Toast.makeText(this@MainActivity, R.string.playback_error, Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        state.fullPlayer = savedInstanceState?.getBoolean("full") ?: false
        val playlists = PlaylistStore.of(this)
        val phone = !isOnCarScreen()
        setContent { AppTheme { App(state, playlists, phone) } }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("full", state.fullPlayer)
    }

    override fun onStart() {
        super.onStart()
        onCarScreen = isOnCarScreen()
        connect()
        if (!onCarScreen) Updater.autoCheck(this)
    }

    // Back from the "install unknown apps" setting.
    override fun onResume() {
        super.onResume()
        Updater.resume(this)
    }

    override fun onStop() {
        // The car host closes the activity when the car moves; video must not go on behind it.
        if (onCarScreen || isOnCarScreen()) state.controller?.pause()
        state.controller?.removeListener(listener)
        state.controller = null
        future?.let(MediaController::releaseFuture)
        future = null
        super.onStop()
    }

    private fun isOnCarScreen() = ContextCompat.getDisplayOrDefault(this).displayId != Display.DEFAULT_DISPLAY

    private fun connect() {
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val connecting = MediaController.Builder(this, token).buildAsync()
        future = connecting
        connecting.addListener({
            if (connecting !== future) return@addListener
            val controller = runCatching { connecting.get() }.getOrNull()
            if (controller == null) {
                Toast.makeText(this, R.string.playback_error, Toast.LENGTH_LONG).show()
                return@addListener
            }
            controller.addListener(listener)
            state.controller = controller
            state.update(controller)
        }, mainExecutor)
    }
}
