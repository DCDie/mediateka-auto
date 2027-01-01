@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.mediaauto

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private class Load<T>(val value: T?, val failed: Boolean, val retry: () -> Unit)

@Composable
private fun <T> load(key: String, initial: () -> T? = { null }, block: () -> T): Load<T> {
    var attempt by remember(key) { mutableIntStateOf(0) }
    var value by remember(key) { mutableStateOf(initial()) }
    var failed by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key, attempt) {
        failed = false
        if (value != null) return@LaunchedEffect
        val result = withContext(Dispatchers.IO) { runCatching(block) }
        value = result.getOrNull()
        failed = result.isFailure
    }
    return Load(value, failed) { attempt++ }
}

@Composable
private fun loadCategory(key: String) = load(key, { Catalog.cached(key) }) { Catalog.category(key) }

/** Catalogue art goes through the same guarded provider as in the car. */
@Composable
fun Art(url: String?, modifier: Modifier = Modifier) {
    AsyncImage(
        model = url?.let(ArtworkProvider::uriFor),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest),
    )
}

@Composable
private fun Thumbnail(url: String?, size: Dp = 56.dp) = Art(url, Modifier.size(size).clip(MaterialTheme.shapes.medium))

/** A scalloped badge around an icon. */
@Composable
private fun Badge(icon: Int, size: Dp) {
    Box(
        Modifier.size(size).clip(MaterialShapes.Cookie9Sided.toShape())
            .background(MaterialTheme.colorScheme.tertiaryContainer),
        Alignment.Center,
    ) {
        Icon(
            painterResource(icon),
            null,
            Modifier.size(size / 2),
            tint = MaterialTheme.colorScheme.onTertiaryContainer,
        )
    }
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxWidth().padding(48.dp), Alignment.Center) { LoadingIndicator(Modifier.size(72.dp)) }
}

@Composable
private fun Message(text: String, action: String? = null, icon: Int? = null, onAction: () -> Unit = {}) {
    Column(
        Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (icon != null) Badge(icon, 96.dp)
        Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (action != null) Button(onClick = onAction, shapes = ButtonDefaults.shapes()) { Text(action) }
    }
}

@Composable
private fun <T> Loaded(load: Load<T>, content: @Composable (T) -> Unit) {
    val value = load.value
    when {
        value != null -> content(value)
        load.failed -> Message(stringResource(R.string.error), stringResource(R.string.retry), onAction = load.retry)
        else -> Loading()
    }
}

@Composable
private fun Hero(title: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
            .background(Brush.linearGradient(listOf(Color(0xFF00504E), Color(0xFF007C78), Color(0xFF9A6410))))
            .clickable(onClick = onClick).padding(24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineSmallEmphasized, color = Color.White)
            Text(stringResource(R.string.hero_hint), color = Color.White)
        }
        Spacer(Modifier.width(16.dp))
        Badge(R.drawable.ic_shuffle, 72.dp)
    }
}

@Composable
private fun CategoryCard(category: Category, onClick: () -> Unit) {
    Card(onClick = onClick, shape = MaterialTheme.shapes.large) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            Art(category.art, Modifier.fillMaxSize())
            Text(
                category.name,
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6001F1E))))
                    .padding(start = 12.dp, end = 12.dp, top = 32.dp, bottom = 12.dp),
                color = Color.White,
                style = MaterialTheme.typography.titleMediumEmphasized,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The root of Music and Video. */
@Composable
fun SectionScreen(key: String, actions: Actions) {
    val video = key != "Audio"
    val load = loadCategory(key)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // The hero does not need the category list, so it is there at once.
        item(span = { GridItemSpan(maxLineSpan) }) {
            Hero(stringResource(if (video) R.string.watch_shuffle else R.string.listen_shuffle)) {
                actions.play("shuffle/cat/$key", video)
            }
        }
        val category = load.value
        if (category == null) {
            item(span = { GridItemSpan(maxLineSpan) }) { Loaded(load) {} }
        } else {
            items(category.subcategories, key = { it.key }) { CategoryCard(it) { actions.open("cat/${it.key}") } }
        }
    }
}

@Composable
fun LatestScreen(actions: Actions) {
    Loaded(loadCategory("LatestVideos")) { category ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(300.dp),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(category.media.distinctBy { it.key }, key = { it.key }) { media ->
                Card(
                    onClick = { actions.play("media/${media.category}/${media.key}", media.video) },
                    shape = MaterialTheme.shapes.large,
                ) {
                    Art(media.wide, Modifier.fillMaxWidth().aspectRatio(16f / 9))
                    Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
                            Text(media.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                            Text(
                                if (actions.player.playingKey == media.key) {
                                    stringResource(R.string.now_playing)
                                } else {
                                    formatDuration(media.durationMs)
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        OverflowMenu { close ->
                            AddItem(actions, close) { listOf(media.toEntry()) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OverflowMenu(content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, shapes = IconButtonDefaults.shapes()) {
            Icon(painterResource(R.drawable.ic_more), stringResource(R.string.more))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) { content { open = false } }
    }
}

@Composable
private fun MenuItem(text: Int, close: () -> Unit, enabled: Boolean = true, action: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(text)) },
        enabled = enabled,
        onClick = {
            close()
            action()
        },
    )
}

@Composable
private fun AddItem(actions: Actions, close: () -> Unit, entries: () -> List<Entry>) =
    MenuItem(R.string.add_to_playlist, close) { actions.addToPlaylist(entries) }

@Composable
private fun TrackRow(
    title: String,
    art: String?,
    durationMs: Long,
    playing: Boolean,
    onClick: () -> Unit,
    category: String? = null,
    menu: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick)
            .background(if (playing) colors.secondaryContainer else Color.Transparent)
            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Thumbnail(art)
            if (playing) {
                Box(
                    Modifier.size(56.dp).clip(MaterialTheme.shapes.medium).background(Color(0x99000000)),
                    Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_music), stringResource(R.string.now_playing), tint = Color.White)
                }
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(
                title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (playing) FontWeight.Bold else null,
            )
            val details = listOfNotNull(category, formatDuration(durationMs).takeIf { durationMs > 0 })
            if (details.isNotEmpty()) {
                Text(
                    details.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        OverflowMenu(menu)
    }
}

@Composable
private fun Header(
    title: String,
    art: String?,
    count: Int?,
    actions: Actions,
    playId: String,
    video: Boolean,
    enabled: Boolean = true,
    menu: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    Column(Modifier.statusBarsPadding().padding(bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            BackButton(actions.back)
            OverflowMenu(menu)
        }
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Thumbnail(art, 104.dp)
            Column(Modifier.padding(start = 16.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmallEmphasized)
                if (count != null) {
                    Text(
                        pluralStringResource(R.plurals.items, count, count),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = { actions.play("play/$playId", video) },
                enabled = enabled,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
            ) {
                Icon(painterResource(R.drawable.ic_play), null)
                Text(stringResource(R.string.play), Modifier.padding(start = 8.dp))
            }
            FilledTonalButton(
                onClick = { actions.play("shuffle/$playId", video) },
                enabled = enabled,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
            ) {
                Icon(painterResource(R.drawable.ic_shuffle), null)
                Text(stringResource(R.string.shuffle), Modifier.padding(start = 8.dp), maxLines = 1)
            }
        }
    }
}

@Composable
fun BackButton(onClick: () -> Unit) {
    IconButton(onClick = onClick, shapes = IconButtonDefaults.shapes()) {
        Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
    }
}

@Composable
fun CategoryScreen(key: String, actions: Actions) {
    val load = loadCategory(key)
    Column(Modifier.fillMaxSize()) {
        if (load.value == null) Box(Modifier.statusBarsPadding()) { BackButton(actions.back) }
        Loaded(load) { category ->
            // A container does not say what is in it; only the video tree has containers below the tabs.
            val video = category.media.firstOrNull()?.video ?: key.startsWith("VOD")
            val playing = actions.player.playingKey
            LazyColumn(Modifier.fillMaxSize()) {
                item(key = "header") {
                    Header(
                        title = category.name,
                        art = category.art,
                        count = category.media.size.takeIf { it > 0 },
                        actions = actions,
                        playId = "cat/$key",
                        video = video,
                    ) { close ->
                        MenuItem(R.string.add_all, close) {
                            actions.addToPlaylist { Catalog.all(key).map { it.toEntry() } }
                        }
                    }
                }
                itemsIndexed(category.subcategories, key = { _, it -> "cat/${it.key}" }) { _, sub ->
                    Row(
                        Modifier.fillMaxWidth().clickable { actions.open("cat/${sub.key}") }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Thumbnail(sub.art, 72.dp)
                        Text(
                            sub.name,
                            Modifier.padding(start = 16.dp),
                            style = MaterialTheme.typography.titleMediumEmphasized,
                        )
                    }
                }
                itemsIndexed(category.media, key = { index, it -> "$index/${it.key}" }) { _, media ->
                    TrackRow(
                        title = media.title,
                        art = media.art,
                        durationMs = media.durationMs,
                        playing = playing == media.key,
                        onClick = { actions.play("media/${media.category}/${media.key}", media.video) },
                    ) { close -> AddItem(actions, close) { listOf(media.toEntry()) } }
                }
            }
        }
    }
}

@Composable
fun SearchScreen(actions: Actions) {
    var query by rememberSaveable { mutableStateOf("") }
    var search by remember { mutableStateOf(query.trim()) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(query) {
        delay(400)
        search = query.trim()
    }
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackButton(actions.back)
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.search_hint)) },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }, shapes = IconButtonDefaults.shapes()) {
                            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.clear))
                        }
                    }
                },
                modifier = Modifier.weight(1f).padding(end = 16.dp, bottom = 8.dp).focusRequester(focus),
            )
        }
        if (search.isEmpty()) {
            Message(stringResource(R.string.search_start), icon = R.drawable.ic_search)
        } else {
            Loaded(load(search) { Catalog.search(search) }) { results ->
                if (results.isEmpty()) Message(stringResource(R.string.empty), icon = R.drawable.ic_search)
                val playing = actions.player.playingKey
                LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(results, key = { _, it -> it.key }) { _, media ->
                        TrackRow(
                            title = media.title,
                            art = media.art,
                            durationMs = media.durationMs,
                            playing = playing == media.key,
                            category = media.categoryName,
                            onClick = { actions.play("media/${media.category}/${media.key}", media.video) },
                        ) { close -> AddItem(actions, close) { listOf(media.toEntry()) } }
                    }
                }
            }
        }
    }
}

/** The first four pictures of a playlist, in a scalloped shape. */
@Composable
private fun Cover(playlist: Playlist) {
    val arts = playlist.entries.mapNotNull { it.art }.distinct().take(4)
    if (arts.isEmpty()) return Badge(R.drawable.ic_playlist, 72.dp)
    Box(Modifier.size(72.dp).clip(MaterialShapes.Cookie9Sided.toShape())) {
        if (arts.size < 4) {
            Art(arts[0], Modifier.fillMaxSize())
        } else {
            Column { arts.chunked(2).forEach { pair -> Row { pair.forEach { Art(it, Modifier.size(36.dp)) } } } }
        }
    }
}

@Composable
fun PlaylistsScreen(actions: Actions) {
    var creating by rememberSaveable { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item(key = "new") {
            FilledTonalButton(
                onClick = { creating = true },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth().padding(16.dp).height(56.dp),
            ) {
                Icon(painterResource(R.drawable.ic_add), null)
                Text(stringResource(R.string.new_playlist), Modifier.padding(start = 8.dp))
            }
        }
        if (actions.library.isEmpty()) {
            item(key = "empty") { Message(stringResource(R.string.no_playlists), icon = R.drawable.ic_playlist) }
        }
        itemsIndexed(actions.library, key = { _, it -> it.id }) { _, playlist ->
            Row(
                Modifier.fillMaxWidth().clickable { actions.open("pl/${playlist.id}") }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Cover(playlist)
                Column(Modifier.padding(start = 16.dp)) {
                    Text(playlist.name, style = MaterialTheme.typography.titleMediumEmphasized)
                    val count = playlist.entries.size
                    Text(
                        pluralStringResource(R.plurals.items, count, count),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    if (creating) {
        NameDialog(R.string.new_playlist, "", R.string.create, { creating = false }) { name ->
            creating = false
            actions.edit { create(name) }
        }
    }
}

@Composable
fun PlaylistScreen(id: String, actions: Actions) {
    val playlist = actions.library.find { it.id == id } ?: return
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val playing = actions.player.playingKey
    val video = playlist.entries.firstOrNull()?.video == true
    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "header") {
            Header(
                title = playlist.name,
                art = playlist.entries.firstOrNull()?.art,
                count = playlist.entries.size,
                actions = actions,
                playId = "pl/$id",
                video = video,
                enabled = playlist.entries.isNotEmpty(),
            ) { close ->
                MenuItem(R.string.rename, close) { renaming = true }
                MenuItem(R.string.delete, close) { deleting = true }
            }
        }
        if (playlist.entries.isEmpty()) {
            item(key = "empty") { Message(stringResource(R.string.empty_playlist), icon = R.drawable.ic_playlist) }
        }
        itemsIndexed(playlist.entries, key = { _, it -> it.key }) { index, entry ->
            TrackRow(
                title = entry.title,
                art = entry.art,
                durationMs = entry.durationMs,
                playing = playing == entry.key,
                onClick = { actions.play("plitem/$id/${entry.category}/${entry.key}", entry.video) },
            ) { close ->
                MenuItem(R.string.move_up, close, index > 0) { actions.edit { move(id, entry.key, -1) } }
                MenuItem(R.string.move_down, close, index < playlist.entries.lastIndex) {
                    actions.edit { move(id, entry.key, 1) }
                }
                MenuItem(R.string.remove, close) { actions.edit { remove(id, entry.key) } }
            }
        }
    }
    if (renaming) {
        NameDialog(R.string.rename, playlist.name, R.string.save, { renaming = false }) { name ->
            renaming = false
            actions.edit { rename(id, name) }
        }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            text = { Text(stringResource(R.string.delete_question, playlist.name)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    actions.back()
                    actions.edit { delete(id) }
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
