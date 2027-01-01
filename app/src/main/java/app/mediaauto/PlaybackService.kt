package app.mediaauto

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.ControllerInfo
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import java.util.concurrent.Callable
import java.util.concurrent.Executors

const val ROOT_ID = "root"
private val SHUFFLE_COMMAND = SessionCommand("app.mediaauto.SHUFFLE", Bundle.EMPTY)
private val REPEAT_COMMAND = SessionCommand("app.mediaauto.REPEAT", Bundle.EMPTY)
private const val PREF_SHUFFLE = "shuffle"
private const val PREF_REPEAT = "repeat"

private class Queue(val media: List<Media>, val index: Int, val shuffle: Boolean? = null)

@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    private val io = MoreExecutors.listeningDecorator(Executors.newFixedThreadPool(4))
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaLibrarySession
    private val playlists by lazy { PlaylistStore.of(this) }
    private val prefs by lazy { getSharedPreferences("player", MODE_PRIVATE) }
    private var pinShuffleStart = false
    private var knownPlaylists = emptySet<String>()

    private val modes = object : Player.Listener {
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            prefs.edit().putBoolean(PREF_SHUFFLE, shuffleModeEnabled).apply()
            updateButtons()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            prefs.edit().putInt(PREF_REPEAT, repeatMode).apply()
            updateButtons()
        }

        // A new shuffled queue must start its shuffle order at the first item played,
        // otherwise everything ordered before that item is never heard.
        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (!pinShuffleStart || timeline.isEmpty) return
            pinShuffleStart = false
            val first = player.currentMediaItemIndex
            val rest = (0 until player.mediaItemCount).filter { it != first }.shuffled()
            player.setShuffleOrder(DefaultShuffleOrder((listOf(first) + rest).toIntArray(), System.nanoTime()))
        }
    }

    private val onPlaylistsChanged: () -> Unit = {
        mainExecutor.execute {
            val all = playlists.all()
            session.notifyChildrenChanged(PLAYLISTS_ID, all.size, null)
            // Deleted ones too, so that a browser showing one of them reloads.
            (knownPlaylists + all.map { it.id }).forEach { id ->
                session.notifyChildrenChanged("pl/$id", playlists.get(id)?.entries?.size ?: 0, null)
            }
            knownPlaylists = all.mapTo(HashSet()) { it.id }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val attributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(attributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.shuffleModeEnabled = prefs.getBoolean(PREF_SHUFFLE, false)
        player.repeatMode = prefs.getInt(PREF_REPEAT, Player.REPEAT_MODE_OFF)
        player.addListener(modes)
        val activity = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        session = MediaLibrarySession.Builder(this, player, callback).setSessionActivity(activity).build()
        updateButtons()
        knownPlaylists = playlists.all().mapTo(HashSet()) { it.id }
        playlists.listeners.add(onPlaylistsChanged)
    }

    override fun onGetSession(controllerInfo: ControllerInfo) = session

    override fun onDestroy() {
        playlists.listeners.remove(onPlaylistsChanged)
        session.release()
        player.release()
        io.shutdown()
        super.onDestroy()
    }

    private fun updateButtons() {
        val shuffle = player.shuffleModeEnabled
        val (repeatIcon, repeatName) = when (player.repeatMode) {
            Player.REPEAT_MODE_ONE -> CommandButton.ICON_REPEAT_ONE to R.string.repeat_one
            Player.REPEAT_MODE_ALL -> CommandButton.ICON_REPEAT_ALL to R.string.repeat_all
            else -> CommandButton.ICON_REPEAT_OFF to R.string.repeat_off
        }
        session.setMediaButtonPreferences(
            listOf(
                CommandButton.Builder(if (shuffle) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF)
                    .setDisplayName(getString(if (shuffle) R.string.shuffle_on else R.string.shuffle_off))
                    .setSessionCommand(SHUFFLE_COMMAND)
                    .build(),
                CommandButton.Builder(repeatIcon)
                    .setDisplayName(getString(repeatName))
                    .setSessionCommand(REPEAT_COMMAND)
                    .build(),
            ),
        )
    }

    private val callback = object : MediaLibrarySession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: ControllerInfo,
        ): MediaSession.ConnectionResult = MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            .setAvailableSessionCommands(
                MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                    .add(SHUFFLE_COMMAND)
                    .add(REPEAT_COMMAND)
                    .build(),
            )
            .build()

        override fun onCustomCommand(
            session: MediaSession,
            controller: ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                SHUFFLE_COMMAND.customAction -> player.shuffleModeEnabled = !player.shuffleModeEnabled
                REPEAT_COMMAND.customAction -> player.repeatMode = when (player.repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
                else -> return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(
                LibraryResult.ofItem(
                    folder(ROOT_ID, getString(R.string.app_name), null),
                    LibraryParams.Builder().setExtras(
                        Bundle().apply {
                            putInt(
                                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                            )
                            putInt(
                                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                            )
                        },
                    ).build(),
                ),
            )

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ) = list(page, pageSize, params) { children(parentId) }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = io.submit(Callable {
            try {
                LibraryResult.ofItem(item(mediaId), null)
            } catch (e: Exception) {
                LibraryResult.ofError(SessionError.ERROR_IO)
            }
        })

        override fun onSearch(
            session: MediaLibrarySession,
            browser: ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> {
            io.execute {
                // A failure still has to be announced, otherwise legacy browsers wait forever.
                val count = runCatching { Catalog.search(query).size }.getOrDefault(0)
                mainExecutor.execute { session.notifySearchResultChanged(browser, query, count, params) }
            }
            return Futures.immediateFuture(LibraryResult.ofVoid())
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ) = list(page, pageSize, params) { Catalog.search(query).map { it.toItem() } }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> {
            val car = mediaSession.isAutoCompanionController(controller)
            return reportFailure(
                io.submit(Callable {
                    mediaItems.flatMap { item ->
                        val query = item.requestMetadata.searchQuery
                        val ref = parseId(item.mediaId)
                        val found = when {
                            query != null -> voiceResults(query)
                            ref is MediaRef.Track -> listOf(find(ref))
                            else -> resolve(item.mediaId).media
                        }
                        found.map { it.toItem(car) }
                    }
                }),
            )
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: ControllerInfo,
            mediaItems: List<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaItemsWithStartPosition> {
            val car = mediaSession.isAutoCompanionController(controller)
            val resolved = io.submit(Callable {
                val single = mediaItems.singleOrNull()
                val query = single?.requestMetadata?.searchQuery
                when {
                    query != null -> Queue(voiceResults(query), 0)
                    single != null -> resolve(single.mediaId)
                    else -> Queue(mediaItems.map { find(parseId(it.mediaId) as MediaRef.Track) }, startIndex)
                }
            })
            // The player is touched here, on its own thread, and only once resolving has succeeded.
            val applied = Futures.transform(
                resolved,
                { queue ->
                    queue!!.shuffle?.let { player.shuffleModeEnabled = it }
                    pinShuffleStart = player.shuffleModeEnabled
                    MediaItemsWithStartPosition(queue.media.map { it.toItem(car) }, queue.index, startPositionMs)
                },
                mainExecutor,
            )
            return reportFailure(applied)
        }
    }

    /** The session drops a failed request silently, so say it on the phone. */
    private fun <T> reportFailure(future: ListenableFuture<T>): ListenableFuture<T> {
        future.addListener({
            if (runCatching { Futures.getDone(future) }.isFailure) {
                Toast.makeText(this, R.string.playback_error, Toast.LENGTH_LONG).show()
            }
        }, mainExecutor)
        return future
    }

    /** Blocking. */
    private fun resolve(mediaId: String): Queue = when (val ref = parseId(mediaId)) {
        // One picked track queues its whole category, so next/previous work.
        is MediaRef.Track -> {
            val all = Catalog.category(ref.category).media
            val (queue, index) = window(all, all.indexOfFirst { it.key == ref.key })
            Queue(queue, index)
        }
        is MediaRef.PlaylistItem -> {
            val all = playlistMedia(ref.id)
            val (queue, index) = window(all, all.indexOfFirst { it.key == ref.key })
            Queue(queue, index)
        }
        is MediaRef.Bulk -> {
            val all = if (ref.playlist) playlistMedia(ref.source) else Catalog.all(ref.source)
            val (queue, index) = bulk(all, ref.shuffle)
            Queue(queue, index, ref.shuffle)
        }
        else -> throw IllegalArgumentException("Not playable")
    }

    private fun playlistMedia(id: String) =
        resolveEntries(requireNotNull(playlists.get(id)).entries) { Catalog.category(it).media }

    private fun children(parentId: String): List<MediaItem> {
        if (parentId == ROOT_ID) return tabs()
        if (parentId == PLAYLISTS_ID) return playlists.all().map { it.toItem() }
        return when (val ref = parseId(parentId)) {
            is MediaRef.Folder -> {
                val category = Catalog.category(ref.category)
                val items = category.subcategories.map { folder("cat/${it.key}", it.name, it.art) } +
                    category.media.map { it.toItem() }
                val video = category.media.firstOrNull()?.video == true
                if (items.isEmpty()) items else listOf(shuffleRow("cat/${ref.category}", video)) + items
            }
            is MediaRef.Playlist -> {
                val entries = requireNotNull(playlists.get(ref.id)).entries
                val items = entries.map { it.toItem(ref.id) }
                if (items.isEmpty()) items else listOf(shuffleRow("pl/${ref.id}", entries.first().video)) + items
            }
            else -> throw IllegalArgumentException("Not a folder")
        }
    }

    private fun item(mediaId: String): MediaItem {
        if (mediaId == ROOT_ID) return folder(ROOT_ID, getString(R.string.app_name), null)
        tabs().find { it.mediaId == mediaId }?.let { return it }
        return when (val ref = parseId(mediaId)) {
            is MediaRef.Folder -> Catalog.category(ref.category).let { folder(mediaId, it.name, it.art) }
            is MediaRef.Playlist -> requireNotNull(playlists.get(ref.id)).toItem()
            is MediaRef.Track -> find(ref).toItem()
            is MediaRef.PlaylistItem ->
                requireNotNull(playlists.get(ref.id)).entries.first { it.key == ref.key }.toItem(ref.id)
            is MediaRef.Bulk -> shuffleRow((if (ref.playlist) "pl/" else "cat/") + ref.source, false)
            null -> throw IllegalArgumentException("Bad id")
        }
    }

    private fun list(
        page: Int,
        pageSize: Int,
        params: MediaLibraryService.LibraryParams?,
        load: () -> List<MediaItem>,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = io.submit(Callable {
        try {
            val items = load()
            // Long math: pageSize may be Int.MAX_VALUE.
            val from = (page.toLong() * pageSize).coerceIn(0L, items.size.toLong())
            val to = (from + pageSize).coerceIn(from, items.size.toLong())
            LibraryResult.ofItemList(items.subList(from.toInt(), to.toInt()), params)
        } catch (e: Exception) {
            LibraryResult.ofError(SessionError.ERROR_IO)
        }
    })

    private fun tabs() = listOf(
        tab("cat/Audio", R.string.tab_audio, R.drawable.ic_music),
        tab("cat/VideoOnDemand", R.string.tab_video, R.drawable.ic_video),
        tab("cat/LatestVideos", R.string.tab_latest, R.drawable.ic_new),
        tab(PLAYLISTS_ID, R.string.tab_playlists, R.drawable.ic_playlist),
    )

    private fun tab(id: String, title: Int, icon: Int) = folder(id, getString(title), null, resourceUri(icon))

    private fun resourceUri(drawable: Int): Uri =
        Uri.parse("android.resource://$packageName/drawable/${resources.getResourceEntryName(drawable)}")

    private fun find(ref: MediaRef.Track): Media = Catalog.category(ref.category).media.first { it.key == ref.key }

    private fun voiceResults(query: String): List<Media> =
        (if (query.isBlank()) Catalog.category("AudioOriginalSongs").media else Catalog.search(query))
            .take(QUEUE_CAP)
            .also { require(it.isNotEmpty()) { "Nothing found" } }

    private fun folder(
        id: String,
        title: String,
        art: String?,
        icon: Uri? = art?.let(ArtworkProvider::uriFor),
    ) = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtworkUri(icon)
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                .build(),
        )
        .build()

    private fun style(video: Boolean) = Bundle().apply {
        putInt(
            MediaConstants.EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM,
            if (video) {
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            } else {
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            },
        )
    }

    private fun shuffleRow(source: String, video: Boolean) = MediaItem.Builder()
        .setMediaId(SHUFFLE_PREFIX + source)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(getString(R.string.shuffle_row))
                .setArtworkUri(resourceUri(R.drawable.ic_shuffle))
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                .setExtras(style(video))
                .build(),
        )
        .build()

    private fun Playlist.toItem() = folder("pl/$id", name, entries.firstOrNull()?.art)

    private fun Entry.toItem(playlist: String) = MediaItem.Builder()
        .setMediaId("plitem/$playlist/$category/$key")
        .setMediaMetadata(metadata(title, art, video, durationMs).setSubtitle(subtitle(durationMs)).build())
        .build()

    /** With [car] set the item carries a stream URI; without it the item is only for browsing. */
    private fun Media.toItem(car: Boolean? = null): MediaItem {
        val metadata = metadata(title, art, video, durationMs)
        // The player shows the category under the title, the lists show the duration.
        if (car == null) metadata.setSubtitle(subtitle(durationMs)) else metadata.setArtist(categoryName)
        val builder = MediaItem.Builder()
            .setMediaId("media/$category/$key")
            .setMediaMetadata(metadata.build())
        if (car != null) {
            val file = pickFile(files, car)
            builder.setUri(file.url).setMimeType(file.mimeType)
        }
        return builder.build()
    }

    private fun subtitle(durationMs: Long) = durationMs.takeIf { it > 0 }?.let(::formatDuration)

    private fun metadata(title: String, art: String?, video: Boolean, durationMs: Long) = MediaMetadata.Builder()
        .setTitle(title)
        .setArtworkUri(art?.let(ArtworkProvider::uriFor))
        .setDurationMs(durationMs.takeIf { it > 0 })
        .setIsBrowsable(false)
        .setIsPlayable(true)
        .setMediaType(if (video) MediaMetadata.MEDIA_TYPE_VIDEO else MediaMetadata.MEDIA_TYPE_MUSIC)
        .setExtras(style(video))
}
