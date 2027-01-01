@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package app.mediaauto

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val SEARCH_ROUTE = "search"
private const val ABOUT_ROUTE = "about"

private class Tab(val route: String, val title: Int, val icon: Int)

private val TABS = listOf(
    Tab("cat/Audio", R.string.tab_audio, R.drawable.ic_music),
    Tab("cat/VideoOnDemand", R.string.tab_video, R.drawable.ic_video),
    Tab("cat/LatestVideos", R.string.tab_latest, R.drawable.ic_new),
    Tab(PLAYLISTS_ID, R.string.tab_playlists, R.drawable.ic_playlist),
)

/** What the screens can do. */
class Actions(
    val player: PlayerState,
    val library: List<Playlist>,
    val open: (String) -> Unit,
    val back: () -> Unit,
    /** Asks which playlist; the entries are loaded after the choice, off the main thread. */
    val addToPlaylist: (() -> List<Entry>) -> Unit,
    val play: (id: String, video: Boolean) -> Unit,
    /** Runs a change of the playlists and says so if it could not be saved. */
    val edit: (PlaylistStore.() -> Unit) -> Unit,
)

@Composable
fun App(player: PlayerState, playlists: PlaylistStore, phone: Boolean) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val stack = rememberSaveable(saver = listSaver({ it.toList() }, { it.toMutableStateList() })) {
        mutableListOf<String>().toMutableStateList()
    }
    val screens = rememberSaveableStateHolder()
    var library by remember { mutableStateOf(playlists.all()) }
    var adding by remember { mutableStateOf<(() -> List<Entry>)?>(null) }

    DisposableEffect(playlists) {
        val listener: () -> Unit = { context.mainExecutor.execute { library = playlists.all() } }
        playlists.listeners.add(listener)
        library = playlists.all()
        onDispose { playlists.listeners.remove(listener) }
    }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    val actions = Actions(
        player = player,
        library = library,
        open = { stack.add(it) },
        back = { stack.removeLastOrNull() },
        addToPlaylist = { adding = it },
        play = { id, video ->
            // Bulk queues can take a while to collect.
            if (id.startsWith("play/") || id.startsWith(SHUFFLE_PREFIX)) toast(resources.getString(R.string.preparing))
            player.play(id, video)
        },
        edit = { change ->
            runCatching { playlists.change() }.onFailure { toast(resources.getString(R.string.save_error)) }
        },
    )

    val spring = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    AnimatedContent(
        targetState = player.fullPlayer,
        transitionSpec = {
            if (targetState) {
                (slideInVertically(spring) { it } + fadeIn(fade)) togetherWith fadeOut(fade)
            } else {
                (fadeIn(fade) togetherWith slideOutVertically(spring) { it } + fadeOut(fade))
                    .apply { targetContentZIndex = -1f }
            }
        },
        label = "player",
    ) { full ->
        if (full) {
            BackHandler { player.fullPlayer = false }
            FullPlayer(player)
        } else {
            BackHandler(stack.isNotEmpty()) { stack.removeLastOrNull() }
            val route = stack.lastOrNull() ?: TABS[tab].route
            Scaffold(
                topBar = {
                    if (stack.isEmpty()) {
                        TopAppBar(
                            navigationIcon = {
                                Icon(
                                    painterResource(R.drawable.ic_logo),
                                    null,
                                    Modifier.padding(start = 16.dp, end = 8.dp).size(32.dp),
                                    tint = Color.Unspecified,
                                )
                            },
                            title = {
                                Text(
                                    stringResource(TABS[tab].title),
                                    style = MaterialTheme.typography.headlineMediumEmphasized,
                                )
                            },
                            actions = {
                                IconButton(
                                    onClick = { stack.add(SEARCH_ROUTE) },
                                    shapes = IconButtonDefaults.shapes(),
                                ) {
                                    Icon(painterResource(R.drawable.ic_search), stringResource(R.string.search))
                                }
                                // Updates are installed on the phone only.
                                if (phone) {
                                    IconButton(
                                        onClick = { stack.add(ABOUT_ROUTE) },
                                        shapes = IconButtonDefaults.shapes(),
                                    ) {
                                        Icon(painterResource(R.drawable.ic_info), stringResource(R.string.about))
                                    }
                                }
                            },
                        )
                    }
                },
                bottomBar = {
                    Column(Modifier.imePadding()) {
                        MiniPlayer(player)
                        ShortNavigationBar {
                            TABS.forEachIndexed { index, item ->
                                ShortNavigationBarItem(
                                    selected = tab == index,
                                    onClick = {
                                        tab = index
                                        stack.clear()
                                    },
                                    icon = { Icon(painterResource(item.icon), null) },
                                    label = { Text(stringResource(item.title), maxLines = 1) },
                                )
                            }
                        }
                    }
                },
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                    // Each level of each tab keeps its own scroll position.
                    screens.SaveableStateProvider("$tab/${stack.size}/$route") {
                        when {
                            route == SEARCH_ROUTE -> SearchScreen(actions)
                            route == ABOUT_ROUTE -> AboutScreen(actions.back)
                            route == PLAYLISTS_ID -> PlaylistsScreen(actions)
                            route.startsWith("pl/") -> PlaylistScreen(route.removePrefix("pl/"), actions)
                            stack.isEmpty() && route == "cat/LatestVideos" -> LatestScreen(actions)
                            stack.isEmpty() -> SectionScreen(route.removePrefix("cat/"), actions)
                            else -> CategoryScreen(route.removePrefix("cat/"), actions)
                        }
                    }
                }
            }
        }
    }

    if (phone) UpdatePrompt()

    adding?.let { load ->
        AddDialog(
            library = library,
            onDismiss = { adding = null },
            onPick = { id, newName ->
                adding = null
                scope.launch {
                    val entries = runCatching { withContext(Dispatchers.IO) { load() } }.getOrNull()
                    if (entries == null) {
                        toast(resources.getString(R.string.error))
                    } else {
                        actions.edit {
                            val count = add(id ?: create(newName), entries)
                            toast(resources.getString(R.string.added, count))
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun AddDialog(library: List<Playlist>, onDismiss: () -> Unit, onPick: (id: String?, name: String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_to_playlist)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                library.forEach { playlist ->
                    Box(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onPick(playlist.id, "") },
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(playlist.name)
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.new_playlist)) },
                    singleLine = true,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(null, name.trim()) }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.create))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun NameDialog(title: Int, initial: String, confirm: Int, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.playlist_name)) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name.trim()) }, enabled = name.isNotBlank()) {
                Text(stringResource(confirm))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
