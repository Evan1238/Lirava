package com.lirava.music.ui.search

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirava.music.data.addons.AddonManager
import com.lirava.music.data.ytmusic.YtItem
import com.lirava.music.data.ytmusic.YtItemKind
import com.lirava.music.data.ytmusic.YtMusicClient
import com.lirava.music.data.ytmusic.YtSearchFilter
import com.lirava.music.data.ytmusic.YtShelf
import com.lirava.music.designsystem.components.TrackArtwork
import com.lirava.music.designsystem.components.bouncableClick
import com.lirava.music.designsystem.theme.tr
import com.lirava.music.designsystem.theme.LocalLiravaTokens
import com.lirava.music.model.Track
import com.lirava.music.ui.library.TrackListRow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray

private fun loadSearchHistory(context: Context): List<String> = runCatching {
    val raw = context.getSharedPreferences("lirava_search_history", Context.MODE_PRIVATE)
        .getString("queries", null) ?: return@runCatching emptyList()
    val arr = JSONArray(raw)
    List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }.take(10)
}.getOrDefault(emptyList())

private fun saveSearchHistory(context: Context, items: List<String>) {
    val arr = JSONArray().apply { items.take(10).forEach { put(it) } }
    context.getSharedPreferences("lirava_search_history", Context.MODE_PRIVATE)
        .edit()
        .putString("queries", arr.toString())
        .apply()
}

private data class QuickSearchGenre(
    val title: String,
    val query: String,
    val colors: List<Color>,
)

private val BROWSE_CATEGORIES = listOf(
    QuickSearchGenre("Indonesian Hits", "Popular Indonesian Songs", listOf(Color(0xFF471B2A), Color(0xFF210D15))),
    QuickSearchGenre("Lo-Fi & Chill", "Lofi Chill Beats", listOf(Color(0xFF12382F), Color(0xFF0A1D19))),
    QuickSearchGenre("Late Night R&B", "Late Night R&B", listOf(Color(0xFF211C40), Color(0xFF100E22))),
    QuickSearchGenre("City Pop", "Japanese City Pop", listOf(Color(0xFF162B3D), Color(0xFF0B1620))),
)

private enum class SearchMode(val label: String, val ytFilter: YtSearchFilter?) {
    ALL("All", YtSearchFilter.ALL),
    SONGS("Songs", YtSearchFilter.SONGS),
    ALBUMS("Albums", YtSearchFilter.ALBUMS),
    ARTISTS("Artists", YtSearchFilter.ARTISTS),
    PLAYLISTS("Playlists", YtSearchFilter.PLAYLISTS),
    HIRES("Hi-Res", null),
    ON_DEVICE("On Device", null),
}

@Composable
fun SearchScreen(
    listState: LazyListState,
    ytMusicClient: YtMusicClient,
    addonManager: AddonManager,
    localTracks: List<Track>,
    currentTrackId: String?,
    favoriteIds: Set<String>,
    downloadedIds: Set<String>,
    downloadProgress: Map<String, Float>,
    bottomContentPadding: Dp,
    onPlayTracks: (List<Track>, Int) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onDownloadTrack: (Track) -> Unit,
    onRemoveDownload: (Track) -> Unit,
    onShareTrack: (Track) -> Unit,
    onOpenYtItem: (YtItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val tokens = LocalLiravaTokens.current
    val scope = rememberCoroutineScope()

    var query by rememberSaveable { mutableStateOf("") }
    var submittedQuery by rememberSaveable { mutableStateOf("") }
    var activeMode by rememberSaveable { mutableStateOf(SearchMode.ALL) }

    var searchHistory by remember { mutableStateOf(loadSearchHistory(context)) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var ytShelves by remember { mutableStateOf<List<YtShelf>>(emptyList()) }
    var hiResResults by remember { mutableStateOf<List<Track>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }

    // Debounced suggestions while typing
    LaunchedEffect(query, activeMode) {
        if (query.isBlank() || activeMode == SearchMode.ON_DEVICE || activeMode == SearchMode.HIRES) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(240L)
        if (query != submittedQuery) {
            suggestions = ytMusicClient.searchSuggestions(query.trim()).getOrDefault(emptyList())
        }
    }

    fun recordHistory(term: String) {
        val updated = (listOf(term) + searchHistory.filterNot { it.equals(term, ignoreCase = true) }).take(10)
        searchHistory = updated
        saveSearchHistory(context, updated)
    }

    fun executeSearch(term: String, mode: SearchMode = activeMode) {
        val clean = term.trim()
        if (clean.isEmpty()) return
        query = clean
        submittedQuery = clean
        suggestions = emptyList()
        recordHistory(clean)

        if (mode == SearchMode.ON_DEVICE) return
        scope.launch {
            isSearching = true
            searchError = null
            if (mode == SearchMode.HIRES || mode == SearchMode.ALL) {
                hiResResults = addonManager.searchHiResOnline(clean)
            }
            val filter = mode.ytFilter
            if (filter != null) {
                ytMusicClient.search(clean, filter)
                    .onSuccess { ytShelves = it }
                    .onFailure { searchError = it.message ?: "Search failed" }
            }
            isSearching = false
        }
    }

    val filteredLocal = remember(localTracks, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) emptyList()
        else localTracks.filter {
            it.title.lowercase().contains(q) ||
                it.artist.lowercase().contains(q) ||
                it.album.lowercase().contains(q)
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(bottom = bottomContentPadding),
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            ) {
                Text(
                    text = tr("Search", "Cari"),
                    style = MaterialTheme.typography.displayLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(end = 56.dp),
                )
                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(tokens.cardColor)
                        .border(0.6.dp, tokens.dividerColor, RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = tokens.secondaryText,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                text = tr("YouTube Music & On Device...", "YouTube Music & Perangkat..."),
                                style = MaterialTheme.typography.bodyLarge,
                                color = tokens.secondaryText,
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { executeSearch(query) }),
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                            cursorBrush = SolidColor(tokens.accentColor),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (query.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                query = ""
                                submittedQuery = ""
                                ytShelves = emptyList()
                                suggestions = emptyList()
                            },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear",
                                tint = tokens.secondaryText,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Filter Pills
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SearchMode.entries.forEach { mode ->
                        val selected = activeMode == mode
                        Box(
                            modifier = Modifier
                                .bouncableClick(pressedScale = 0.95f) {
                                    activeMode = mode
                                    if (query.isNotBlank() && mode != SearchMode.ON_DEVICE) {
                                        executeSearch(query, mode)
                                    } else if (mode == SearchMode.HIRES && query.isBlank()) {
                                        scope.launch { hiResResults = addonManager.searchHiResOnline("") }
                                    }
                                }
                                .clip(CircleShape)
                                .background(if (selected) tokens.accentColor else tokens.cardColor)
                                .border(0.5.dp, tokens.dividerColor, CircleShape)
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) tokens.onAccentColor else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }

        // Suggestions list while typing before pressing search
        if (suggestions.isNotEmpty() && query != submittedQuery && activeMode != SearchMode.ON_DEVICE) {
            items(suggestions) { suggestion ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { executeSearch(suggestion) }
                        .padding(horizontal = 22.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = tokens.secondaryText,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = suggestion,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else if (query.isBlank()) {
            if (searchHistory.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Recent Searches",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "Clear",
                            style = MaterialTheme.typography.labelMedium,
                            color = tokens.secondaryText,
                            modifier = Modifier
                                .bouncableClick {
                                    searchHistory = emptyList()
                                    saveSearchHistory(context, emptyList())
                                }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        searchHistory.forEach { past ->
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(tokens.cardColor)
                                    .border(0.6.dp, tokens.dividerColor, CircleShape)
                                    .clickable { executeSearch(past) }
                                    .padding(start = 10.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = tokens.secondaryText,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = past,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Remove search history",
                                    tint = tokens.secondaryText,
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clickable {
                                            val updated = searchHistory.filterNot { it == past }
                                            searchHistory = updated
                                            saveSearchHistory(context, updated)
                                        },
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }
            }
            item {
                Text(
                    text = "Browse Categories",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    BROWSE_CATEGORIES.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            pair.forEach { cat ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(92.dp)
                                        .bouncableClick(pressedScale = 0.96f) {
                                            executeSearch(cat.query)
                                        }
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(Brush.linearGradient(cat.colors))
                                        .border(0.6.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                                        .padding(14.dp),
                                ) {
                                    Text(
                                        text = cat.title,
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = Color.White,
                                        modifier = Modifier.align(Alignment.BottomStart),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else if (activeMode == SearchMode.ON_DEVICE) {
            if (filteredLocal.isEmpty()) {
                item { EmptySearchNotice("No local tracks match \"$query\"") }
            } else {
                itemsIndexed(filteredLocal, key = { _, t -> "local_search_${t.id}" }) { index, track ->
                    TrackListRow(
                        track = track,
                        isCurrent = track.id == currentTrackId,
                        isFavorite = track.id in favoriteIds,
                        onClick = { onPlayTracks(listOf(track), 0) },
                        onPlayNext = { onPlayNext(track) },
                        onAddToQueue = { onAddToQueue(track) },
                        onToggleFavorite = { onToggleFavorite(track) },
                        onAddToPlaylist = { onAddToPlaylist(track) },
                        onShareTrack = { onShareTrack(track) },
                    )
                }
            }
        } else if (activeMode == SearchMode.HIRES) {
            if (isSearching) {
                item {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 42.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = tokens.accentColor)
                    }
                }
            } else if (hiResResults.isEmpty()) {
                item { EmptySearchNotice("No Hi-Res Online tracks found. Configure OpenSubsonic or Radio in Add-ons.") }
            } else {
                itemsIndexed(hiResResults, key = { idx, t -> "hires_search_${t.id}_$idx" }) { index, track ->
                    TrackListRow(
                        track = track,
                        isCurrent = track.id == currentTrackId,
                        isFavorite = track.id in favoriteIds,
                        onClick = { onPlayTracks(listOf(track), 0) },
                        onPlayNext = { onPlayNext(track) },
                        onAddToQueue = { onAddToQueue(track) },
                        onToggleFavorite = { onToggleFavorite(track) },
                        onAddToPlaylist = { onAddToPlaylist(track) },
                        onShareTrack = { onShareTrack(track) },
                    )
                }
            }
        } else {
            if (isSearching) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 42.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = tokens.accentColor)
                    }
                }
            } else if (!searchError.isNullOrBlank()) {
                item { EmptySearchNotice("Search error: $searchError") }
            } else if (ytShelves.isEmpty() && hiResResults.isEmpty() && submittedQuery.isNotBlank()) {
                item { EmptySearchNotice("No results for \"$submittedQuery\"") }
            } else {
                if (activeMode == SearchMode.ALL && hiResResults.isNotEmpty()) {
                    item(key = "hdr_hires_online") {
                        Text(
                            text = "Hi-Res Online",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp),
                        )
                    }
                    itemsIndexed(hiResResults.take(8), key = { idx, t -> "all_hires_${t.id}_$idx" }) { index, track ->
                        TrackListRow(
                            track = track,
                            isCurrent = track.id == currentTrackId,
                            isFavorite = track.id in favoriteIds,
                            onClick = { onPlayTracks(listOf(track), 0) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToQueue = { onAddToQueue(track) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onAddToPlaylist = { onAddToPlaylist(track) },
                            onShareTrack = { onShareTrack(track) },
                        )
                    }
                }
                ytShelves.forEach { shelf ->
                    item(key = "hdr_${shelf.title}") {
                        Text(
                            text = shelf.title,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp),
                        )
                    }
                    itemsIndexed(shelf.items, key = { idx, item -> "res_${shelf.title}_${item.id}_$idx" }) { _, item ->
                        val track = if (item.kind == YtItemKind.SONG) item.toTrack() else null
                        if (track != null) {
                            TrackListRow(
                                track = track,
                                isCurrent = track.id == currentTrackId,
                                isFavorite = track.id in favoriteIds,
                                isDownloaded = track.id in downloadedIds,
                                downloadProgress = downloadProgress[track.id],
                                onClick = {
                                    onPlayTracks(listOf(track), 0)
                                },
                                onPlayNext = { onPlayNext(track) },
                                onAddToQueue = { onAddToQueue(track) },
                                onToggleFavorite = { onToggleFavorite(track) },
                                onAddToPlaylist = { onAddToPlaylist(track) },
                                onDownloadTrack = { onDownloadTrack(track) },
                                onRemoveDownload = { onRemoveDownload(track) },
                                onShareTrack = { onShareTrack(track) },
                            )
                        } else {
                            YtCollectionResultRow(
                                item = item,
                                onClick = { onOpenYtItem(item) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun YtCollectionResultRow(
    item: YtItem,
    onClick: () -> Unit,
) {
    val tokens = LocalLiravaTokens.current
    val radius = if (item.kind == YtItemKind.ARTIST) 27.dp else 12.dp
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrackArtwork(
                artworkUri = item.artworkUri,
                contentDescription = item.title,
                modifier = Modifier.size(54.dp),
                cornerRadius = radius,
                iconSize = 24.dp,
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.subtitle.ifBlank { item.kind.name },
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 17.sp),
                    color = tokens.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = tokens.secondaryText,
            )
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 88.dp, end = 20.dp),
            thickness = 0.45.dp,
            color = tokens.dividerColor,
        )
    }
}

@Composable
private fun EmptySearchNotice(message: String) {
    val tokens = LocalLiravaTokens.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = tokens.secondaryText,
        )
    }
}
