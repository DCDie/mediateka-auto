@file:kotlin.OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package app.mediaauto

import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.RepeatModeUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay

private val MediaItem.isVideo get() = mediaMetadata.mediaType == MediaMetadata.MEDIA_TYPE_VIDEO

/** Position and duration, polled only while playing. Read it in the smallest possible scope. */
@Composable
private fun progress(state: PlayerState): State<Pair<Long, Long>> {
    val player = state.controller
    return produceState(0L to 0L, player, state.version) {
        while (player != null) {
            value = player.currentPosition to player.duration.coerceAtLeast(0)
            if (!player.isPlaying) break
            delay(500)
        }
    }
}

/** Wavy while playing, flat when paused or when animations are off. */
@Composable
private fun Wave(progress: () -> Float, playing: Boolean, modifier: Modifier = Modifier) {
    val still = reduceMotion() || !playing
    LinearWavyProgressIndicator(
        progress = progress,
        modifier = modifier,
        amplitude = { if (still) 0f else 1f },
    )
}

private fun Pair<Long, Long>.fraction() = if (second > 0) (first.toFloat() / second).coerceIn(0f, 1f) else 0f

/** A circle while paused, a rounded square while playing. */
@Composable
private fun PlayPause(state: PlayerState, large: Boolean) {
    // The controller is the same instance after every event: without this read nothing here updates.
    state.version
    val player = state.controller ?: return
    val playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED &&
        player.playbackState != Player.STATE_IDLE
    val corner by animateIntAsState(
        if (playing) 30 else 50,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "shape",
    )
    val shape: Shape = RoundedCornerShape(corner.coerceIn(0, 50))
    val toggle: () -> Unit = {
        if (playing) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
            player.play()
        }
    }
    FilledIconButton(onClick = toggle, shape = shape, modifier = Modifier.size(if (large) 96.dp else 48.dp)) {
        Icon(
            painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
            stringResource(if (playing) R.string.pause else R.string.play),
            Modifier.size(if (large) 40.dp else 24.dp),
        )
    }
}

@Composable
private fun Button(icon: Int, label: Int, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, shapes = IconButtonDefaults.shapes(), enabled = enabled) {
        Icon(painterResource(icon), stringResource(label))
    }
}

/** A filled, differently shaped background, not only a colour, marks it as on. */
@Composable
private fun Toggle(icon: Int, label: Int, checked: Boolean, onClick: () -> Unit) {
    IconToggleButton(
        checked = checked,
        onCheckedChange = { onClick() },
        shapes = IconButtonDefaults.toggleableShapes(),
        colors = IconButtonDefaults.iconToggleButtonColors(
            checkedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
            checkedContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ),
    ) {
        Icon(painterResource(icon), stringResource(label))
    }
}

@Composable
fun MiniPlayer(state: PlayerState) {
    state.version
    val player = state.controller ?: return
    val item = player.currentMediaItem ?: return
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        state.version
        Column(Modifier.clickable { state.fullPlayer = true }) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = item.mediaMetadata.artworkUri,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(48.dp).clip(MaterialTheme.shapes.medium),
                )
                Text(
                    item.mediaMetadata.title?.toString().orEmpty(),
                    Modifier.weight(1f).padding(horizontal = 12.dp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMediumEmphasized,
                )
                PlayPause(state, large = false)
                Button(R.drawable.ic_next, R.string.next, player.hasNextMediaItem()) { player.seekToNextMediaItem() }
            }
            val progress = progress(state)
            Wave(
                { progress.value.fraction() },
                player.isPlaying,
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
            )
        }
    }
}

@Composable
private fun SeekBar(state: PlayerState) {
    val player = state.controller ?: return
    val progress = progress(state)
    val (position, duration) = progress.value
    var dragged by remember { mutableStateOf<Float?>(null) }
    val shown = dragged?.toLong() ?: position
    val label = formatDuration(shown)
    Column {
        // A normal slider for dragging and accessibility, its own track hidden over a wavy one.
        Box(contentAlignment = Alignment.Center) {
            Wave(
                { (shown to duration).fraction() },
                player.isPlaying && dragged == null,
                Modifier.fillMaxWidth(),
            )
            Slider(
                value = shown.toFloat().coerceIn(0f, duration.toFloat()),
                onValueChange = { dragged = it },
                onValueChangeFinished = {
                    dragged?.let { player.seekTo(it.toLong()) }
                    dragged = null
                },
                valueRange = 0f..duration.toFloat(),
                enabled = duration > 0,
                colors = SliderDefaults.colors(
                    activeTrackColor = Color.Transparent,
                    inactiveTrackColor = Color.Transparent,
                    disabledActiveTrackColor = Color.Transparent,
                    disabledInactiveTrackColor = Color.Transparent,
                ),
                modifier = Modifier.semantics { contentDescription = label },
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(formatDuration(duration), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun Video(state: PlayerState, controls: Boolean, modifier: Modifier) {
    AndroidView(
        factory = { context ->
            PlayerView(context).apply {
                setShowShuffleButton(true)
                setRepeatToggleModes(
                    RepeatModeUtil.REPEAT_TOGGLE_MODE_ONE or RepeatModeUtil.REPEAT_TOGGLE_MODE_ALL,
                )
            }
        },
        modifier = modifier,
        update = { view ->
            state.version // Runs again on every player event.
            val player = state.controller
            view.useController = controls
            view.player = player
            view.keepScreenOn = player?.isPlaying == true
        },
        onRelease = { it.player = null },
    )
}

@Composable
private fun HideSystemBars() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

@Composable
fun FullPlayer(state: PlayerState) {
    val version = state.version
    val player = state.controller
    val item = player?.currentMediaItem
    val video = item?.isVideo == true
    val window = LocalWindowInfo.current.containerSize
    val landscape = window.width > window.height

    if (video && landscape) {
        HideSystemBars()
        Video(state, controls = true, Modifier.fillMaxSize().background(Color.Black))
        return
    }
    var queue by rememberSaveable { mutableStateOf(false) }
    Surface(Modifier.fillMaxSize()) {
        state.version
        Column(
            Modifier.safeDrawingPadding().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth()) {
                Button(R.drawable.ic_down, R.string.collapse) { state.fullPlayer = false }
            }
            if (player == null || item == null) {
                Box(Modifier.fillMaxSize(), Alignment.Center) { LoadingIndicator(Modifier.size(96.dp)) }
                return@Column
            }
            // The picture takes what the controls leave, so nothing is pushed off a small screen.
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                if (video) {
                    Video(state, controls = false, Modifier.fillMaxWidth().aspectRatio(16f / 9))
                } else {
                    AsyncImage(
                        model = item.mediaMetadata.artworkUri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.aspectRatio(1f).clip(MaterialTheme.shapes.extraLarge),
                    )
                }
                if (player.playbackState == Player.STATE_BUFFERING) LoadingIndicator(Modifier.size(96.dp))
            }
            // In a short window (phone on its side) the texts give way to the controls.
            if (!landscape) {
                Text(
                    item.mediaMetadata.title?.toString().orEmpty(),
                    Modifier.padding(top = 16.dp),
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    item.mediaMetadata.artist?.toString().orEmpty(),
                    Modifier.padding(bottom = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            SeekBar(state)
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalIconButton(
                    onClick = { player.seekToPrevious() },
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.size(64.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_previous), stringResource(R.string.previous))
                }
                PlayPause(state, large = true)
                FilledTonalIconButton(
                    onClick = { player.seekToNextMediaItem() },
                    shapes = IconButtonDefaults.shapes(),
                    enabled = player.hasNextMediaItem(),
                    modifier = Modifier.size(64.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_next), stringResource(R.string.next))
                }
            }
            HorizontalFloatingToolbar(expanded = true, modifier = Modifier.padding(bottom = 16.dp)) {
                state.version
                val shuffle = player.shuffleModeEnabled
                Toggle(R.drawable.ic_shuffle, if (shuffle) R.string.shuffle_on else R.string.shuffle_off, shuffle) {
                    player.shuffleModeEnabled = !shuffle
                }
                val repeat = player.repeatMode
                Toggle(
                    if (repeat == Player.REPEAT_MODE_ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
                    when (repeat) {
                        Player.REPEAT_MODE_ONE -> R.string.repeat_one
                        Player.REPEAT_MODE_ALL -> R.string.repeat_all
                        else -> R.string.repeat_off
                    },
                    repeat != Player.REPEAT_MODE_OFF,
                ) {
                    player.repeatMode = when (repeat) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                        else -> Player.REPEAT_MODE_OFF
                    }
                }
                Button(R.drawable.ic_queue, R.string.queue) { queue = true }
            }
        }
    }
    if (queue && player != null) QueueSheet(player, version) { queue = false }
}

/** The current item and what follows it, in the order it will really play. */
private fun upcoming(player: Player): List<Int> = buildList {
    val timeline = player.currentTimeline
    var index = player.currentMediaItemIndex
    while (index != C.INDEX_UNSET && index < timeline.windowCount && size < timeline.windowCount) {
        add(index)
        index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
    }
}

@Composable
private fun QueueSheet(player: Player, version: Int, onDismiss: () -> Unit) {
    val order = remember(player, version) { upcoming(player) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            stringResource(R.string.queue),
            Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            style = MaterialTheme.typography.titleLargeEmphasized,
        )
        LazyColumn {
            itemsIndexed(order, key = { _, index -> index }) { position, index ->
                if (index >= player.mediaItemCount) return@itemsIndexed
                Text(
                    player.getMediaItemAt(index).mediaMetadata.title?.toString().orEmpty(),
                    Modifier.fillMaxWidth()
                        .clickable {
                            player.seekToDefaultPosition(index)
                            player.play()
                        }
                        .padding(horizontal = 24.dp, vertical = 14.dp),
                    fontWeight = if (position == 0) FontWeight.Bold else null,
                    color = if (position == 0) MaterialTheme.colorScheme.primary else Color.Unspecified,
                )
            }
        }
    }
}
