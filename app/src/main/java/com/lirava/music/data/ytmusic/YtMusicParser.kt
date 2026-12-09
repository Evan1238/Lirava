package com.lirava.music.data.ytmusic

import com.lirava.music.model.Track
import com.lirava.music.model.TrackSource
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Pure Kotlin JSON parser for YouTube Music WEB_REMIX InnerTube responses.
 */
object YtMusicParser {

    fun upsizeArtworkUrl(url: String?, targetPx: Int = 544): String? {
        if (url.isNullOrBlank()) return null
        val cleaned = url.trim()
        // Googleusercontent / ggpht sizing patterns: =w120-h120-l90-rj or =s120-c-k-c0x00ffffff-no-rj
        val wMatch = Regex("""=w\d+-h\d+[^&\s]*""").find(cleaned)
        if (wMatch != null) {
            return cleaned.replaceRange(wMatch.range, "=w$targetPx-h$targetPx-l90-rj")
        }
        val sMatch = Regex("""=s\d+[^&\s]*""").find(cleaned)
        if (sMatch != null) {
            return cleaned.replaceRange(sMatch.range, "=w$targetPx-h$targetPx-l90-rj")
        }
        return cleaned
    }

    fun parseDurationText(text: String?): Long {
        if (text.isNullOrBlank()) return 0L
        val parts = text.trim().split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60L + parts[1]) * 1000L
            3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
            else -> 0L
        }
    }

    fun parseHomeOrExploreShelves(root: JsonObject): List<YtShelf> {
        val tabs = root.obj("contents")
            ?.obj("singleColumnBrowseResultsRenderer")
            ?.arr("tabs") ?: return emptyList()
        val firstTab = tabs.firstOrNull()?.asObj() ?: return emptyList()
        val sectionContents = firstTab.obj("tabRenderer")
            ?.obj("content")
            ?.obj("sectionListRenderer")
            ?.arr("contents") ?: return emptyList()
        return parseSectionList(sectionContents)
    }

    fun parseSearchShelves(root: JsonObject): List<YtShelf> {
        val tabs = root.obj("contents")
            ?.obj("tabbedSearchResultsRenderer")
            ?.arr("tabs") ?: return emptyList()
        val selectedTab = tabs.firstOrNull { tab ->
            tab.asObj()?.obj("tabRenderer")?.bool("selected") == true
        }?.asObj() ?: tabs.firstOrNull()?.asObj() ?: return emptyList()

        val sectionContents = selectedTab.obj("tabRenderer")
            ?.obj("content")
            ?.obj("sectionListRenderer")
            ?.arr("contents") ?: return emptyList()
        return parseSectionList(sectionContents)
    }

    fun parseSearchSuggestions(root: JsonObject): List<String> {
        val results = mutableListOf<String>()
        val contents = root.arr("contents") ?: return results
        for (section in contents) {
            val sectionObj = section.asObj()?.obj("searchSuggestionsSectionRenderer") ?: continue
            val items = sectionObj.arr("contents") ?: continue
            for (entry in items) {
                val renderer = entry.asObj()?.obj("searchSuggestionRenderer") ?: continue
                val queryText = renderer.obj("navigationEndpoint")
                    ?.obj("searchEndpoint")
                    ?.str("query")
                    ?: runsText(renderer.obj("suggestion"))
                if (!queryText.isNullOrBlank() && queryText !in results) {
                    results += queryText
                }
            }
        }
        return results
    }

    fun parseCollectionDetail(browseId: String, root: JsonObject): YtCollectionDetail {
        val kind = inferKindFromBrowseId(browseId)
        val twoCol = root.obj("contents")?.obj("twoColumnBrowseResultsRenderer")
        if (twoCol != null) {
            val headerObj = twoCol.arr("tabs")
                ?.firstOrNull()?.asObj()
                ?.obj("tabRenderer")?.obj("content")
                ?.obj("sectionListRenderer")?.arr("contents")
                ?.firstOrNull()?.asObj()

            val respHeader = headerObj?.obj("musicResponsiveHeaderRenderer")
                ?: headerObj?.obj("musicEditablePlaylistDetailHeaderRenderer")
                    ?.obj("header")?.obj("musicResponsiveHeaderRenderer")

            val title = runsText(respHeader?.obj("title")) ?: "Collection"
            val strapline = runsText(respHeader?.obj("straplineTextOne"))
            val subtitle = listOfNotNull(
                strapline,
                runsText(respHeader?.obj("subtitle")),
                runsText(respHeader?.obj("secondSubtitle")),
            ).filter { it.isNotBlank() }.distinct().joinToString(" · ")
            val description = runsText(respHeader?.obj("description")?.obj("musicDescriptionShelfRenderer")?.obj("description"))
            val artwork = extractBestThumbnail(respHeader?.obj("thumbnail")?.obj("musicThumbnailRenderer")?.obj("thumbnail"))

            val secContents = twoCol.obj("secondaryContents")
                ?.obj("sectionListRenderer")
                ?.arr("contents") ?: JsonArray(emptyList())

            val shelves = parseSectionList(
                contents = secContents,
                fallbackArtist = strapline,
                fallbackAlbum = if (kind == YtItemKind.ALBUM) title else null,
                fallbackArtwork = artwork,
            )

            val primaryTracks = shelves.firstOrNull()?.items?.mapNotNull { it.toTrack() }.orEmpty()
            val related = if (shelves.size > 1) shelves.drop(1) else emptyList()

            return YtCollectionDetail(
                id = browseId,
                kind = kind,
                title = title,
                subtitle = subtitle,
                description = description,
                artworkUri = artwork,
                tracks = primaryTracks,
                relatedShelves = related,
            )
        }

        // Single-column layout (Artist pages, some playlists)
        val header = root.obj("header")
        val immersive = header?.obj("musicImmersiveHeaderRenderer")
        val detailHeader = header?.obj("musicDetailHeaderRenderer")
        val title = runsText(immersive?.obj("title"))
            ?: runsText(detailHeader?.obj("title"))
            ?: "Artist"
        val subtitle = runsText(immersive?.obj("subscriptionButton")?.obj("subscribeButtonRenderer")?.obj("subscriberCountText"))
            ?: runsText(detailHeader?.obj("subtitle"))
            ?: "YouTube Music"
        val description = runsText(immersive?.obj("description"))
            ?: runsText(detailHeader?.obj("description"))
        val artwork = extractBestThumbnail(
            immersive?.obj("thumbnail")?.obj("musicThumbnailRenderer")?.obj("thumbnail")
                ?: detailHeader?.obj("thumbnail")?.obj("musicThumbnailRenderer")?.obj("thumbnail"),
        )

        val shelves = parseHomeOrExploreShelves(root)
        val songShelf = shelves.firstOrNull { shelf ->
            shelf.items.any { it.kind == YtItemKind.SONG && !it.videoId.isNullOrBlank() }
        }
        val tracks = songShelf?.items?.mapNotNull { it.toTrack() }.orEmpty()
        val related = shelves.filter { it !== songShelf }

        return YtCollectionDetail(
            id = browseId,
            kind = kind,
            title = title,
            subtitle = subtitle,
            description = description,
            artworkUri = artwork,
            tracks = tracks,
            relatedShelves = related,
        )
    }

    data class YtRadioCandidate(
        val track: Track,
        val isVideo: Boolean = false,
    )

    data class YtRadioResponse(
        val tracks: List<Track>,
        val candidates: List<YtRadioCandidate> = tracks.map { YtRadioCandidate(it, isVideo = false) },
        val automixPlaylistId: String? = null,
        val automixParams: String? = null,
        val continuation: String? = null,
    )

    fun parseRadioTracks(root: JsonObject): List<Track> = parseRadioResponse(root).tracks

    fun parseRadioResponse(root: JsonObject): YtRadioResponse {
        val panel = root.obj("contents")
            ?.obj("singleColumnMusicWatchNextResultsRenderer")
            ?.obj("tabbedRenderer")
            ?.obj("watchNextTabbedResultsRenderer")
            ?.arr("tabs")
            ?.firstOrNull()
            ?.asObj()
            ?.obj("tabRenderer")
            ?.obj("content")
            ?.obj("musicQueueRenderer")
            ?.obj("content")
            ?.obj("playlistPanelRenderer")
            ?: root.obj("continuationContents")?.obj("playlistPanelContinuation")
            ?: return YtRadioResponse(emptyList())

        val contents = panel.arr("contents")
        val candidates = mutableListOf<YtRadioCandidate>()
        var automixPlaylistId: String? = null
        var automixParams: String? = null

        if (contents != null) {
            for (entry in contents) {
                val entryObj = entry.asObj() ?: continue
                val automixEndpoint = entryObj.obj("automixPreviewVideoRenderer")
                    ?.obj("content")
                    ?.obj("automixPlaylistVideoRenderer")
                    ?.obj("navigationEndpoint")
                val watchPlaylist = automixEndpoint?.obj("watchPlaylistEndpoint")
                    ?: automixEndpoint?.obj("watchEndpoint")
                if (watchPlaylist != null && automixPlaylistId == null) {
                    automixPlaylistId = watchPlaylist.str("playlistId")?.takeIf { it.isNotBlank() }
                    automixParams = watchPlaylist.str("params")?.takeIf { it.isNotBlank() }
                }

                val renderer = entryObj.obj("playlistPanelVideoRenderer")
                    ?: pickWrapperRenderer(entryObj.obj("playlistPanelVideoWrapperRenderer"))
                    ?: continue
                val videoId = renderer.str("videoId")?.takeIf { it.isNotBlank() } ?: continue
                val title = runsText(renderer.obj("title")) ?: continue
                val longByline = renderer.obj("longBylineText")?.arr("runs")
                val bylineArtist = longByline
                    ?.mapNotNull { it.asObj()?.str("text") }
                    ?.takeWhile { !it.contains("•") }
                    ?.joinToString("")
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                val artist = bylineArtist
                    ?: runsText(renderer.obj("shortBylineText"))
                    ?: longByline?.firstOrNull()?.asObj()?.str("text")
                    ?: "YouTube Music"
                val album = longByline?.firstOrNull { run ->
                    val bid = run.asObj()?.obj("navigationEndpoint")?.obj("browseEndpoint")?.str("browseId")
                    bid?.startsWith("MPREb_") == true
                }?.asObj()?.str("text") ?: "YouTube Music"
                val durationMs = parseDurationText(runsText(renderer.obj("lengthText")))
                val artwork = extractBestThumbnail(renderer.obj("thumbnail"))
                val isVideo = !isStudioAudioRenderer(renderer)

                candidates += YtRadioCandidate(
                    track = Track(
                        id = "yt:$videoId",
                        title = title,
                        artist = artist,
                        album = album,
                        durationMs = durationMs,
                        contentUri = "ytmusic://$videoId",
                        artworkUri = artwork,
                        mimeType = "audio/webm",
                        bitrateKbps = 128,
                        source = TrackSource.YOUTUBE_MUSIC,
                    ),
                    isVideo = isVideo,
                )
            }
        }

        val continuation = panel.arr("continuations")
            ?.firstOrNull()
            ?.asObj()
            ?.let { cont ->
                cont.obj("nextRadioContinuationData")?.str("continuation")
                    ?: cont.obj("nextContinuationData")?.str("continuation")
            }
            ?.takeIf { it.isNotBlank() }

        return YtRadioResponse(
            tracks = candidates.map { it.track },
            candidates = candidates,
            automixPlaylistId = automixPlaylistId,
            automixParams = automixParams,
            continuation = continuation,
        )
    }

    private fun pickWrapperRenderer(wrapper: JsonObject?): JsonObject? {
        if (wrapper == null) return null
        val halves = mutableListOf<JsonObject>()
        wrapper.obj("primaryRenderer")?.obj("playlistPanelVideoRenderer")?.let(halves::add)
        wrapper.arr("counterpart")?.forEach { el ->
            el.asObj()?.obj("counterpartRenderer")?.obj("playlistPanelVideoRenderer")?.let(halves::add)
        }
        if (halves.isEmpty()) return null
        return halves.firstOrNull(::isStudioAudioRenderer) ?: halves.firstOrNull()
    }

    private fun isStudioAudioRenderer(renderer: JsonObject): Boolean {
        val mvType = renderer.obj("navigationEndpoint")
            ?.obj("watchEndpoint")
            ?.obj("watchEndpointMusicSupportedConfigs")
            ?.obj("watchEndpointMusicConfig")
            ?.str("musicVideoType")
        if (!mvType.isNullOrBlank()) {
            return mvType == "MUSIC_VIDEO_TYPE_ATV"
        }
        val runs = renderer.obj("longBylineText")?.arr("runs") ?: return true
        return runs.none { el ->
            el.asObj()?.str("text")?.contains("views", ignoreCase = true) == true
        }
    }

    private fun parseSectionList(
        contents: JsonArray,
        fallbackArtist: String? = null,
        fallbackAlbum: String? = null,
        fallbackArtwork: String? = null,
    ): List<YtShelf> {
        val shelves = mutableListOf<YtShelf>()
        for (entry in contents) {
            val obj = entry.asObj() ?: continue

            obj.obj("musicCarouselShelfRenderer")?.let { carousel ->
                val header = carousel.obj("header")?.obj("musicCarouselShelfBasicHeaderRenderer")
                val title = runsText(header?.obj("title")) ?: "Featured"
                val strap = runsText(header?.obj("strapline"))
                val items = carousel.arr("contents")?.mapNotNull { itemEl ->
                    parseItem(itemEl.asObj(), fallbackArtist, fallbackAlbum, fallbackArtwork)
                }.orEmpty()
                if (items.isNotEmpty()) shelves += YtShelf(title = title, subtitle = strap, items = items)
            }

            obj.obj("musicShelfRenderer")?.let { shelf ->
                val title = runsText(shelf.obj("title")) ?: "Tracks"
                val items = shelf.arr("contents")?.mapNotNull { itemEl ->
                    parseItem(itemEl.asObj(), fallbackArtist, fallbackAlbum, fallbackArtwork)
                }.orEmpty()
                if (items.isNotEmpty()) shelves += YtShelf(title = title, items = items)
            }

            obj.obj("musicPlaylistShelfRenderer")?.let { shelf ->
                val items = shelf.arr("contents")?.mapNotNull { itemEl ->
                    parseItem(itemEl.asObj(), fallbackArtist, fallbackAlbum, fallbackArtwork)
                }.orEmpty()
                if (items.isNotEmpty()) shelves += YtShelf(title = "Tracks", items = items)
            }

            obj.obj("musicGridRenderer")?.let { grid ->
                val header = grid.obj("header")?.obj("gridHeaderRenderer")
                val title = runsText(header?.obj("title")) ?: "Browse"
                val items = grid.arr("items")?.mapNotNull { itemEl ->
                    parseItem(itemEl.asObj(), fallbackArtist, fallbackAlbum, fallbackArtwork)
                }.orEmpty()
                if (items.isNotEmpty()) shelves += YtShelf(title = title, items = items)
            }
        }
        return shelves
    }

    private fun parseItem(
        obj: JsonObject?,
        fallbackArtist: String?,
        fallbackAlbum: String?,
        fallbackArtwork: String?,
    ): YtItem? {
        obj ?: return null
        obj.obj("musicTwoRowItemRenderer")?.let {
            return parseTwoRowItem(it)
        }
        obj.obj("musicResponsiveListItemRenderer")?.let {
            return parseResponsiveListItem(it, fallbackArtist, fallbackAlbum, fallbackArtwork)
        }
        return null
    }

    private fun parseTwoRowItem(r: JsonObject): YtItem? {
        val title = runsText(r.obj("title")) ?: return null
        val subtitleRuns = r.obj("subtitle")?.arr("runs")
        val subtitle = runsText(r.obj("subtitle")) ?: ""
        val nav = r.obj("navigationEndpoint")
        val videoId = nav?.obj("watchEndpoint")?.str("videoId")
        val browseId = nav?.obj("browseEndpoint")?.str("browseId")
            ?: nav?.obj("watchPlaylistEndpoint")?.str("playlistId")?.let { "VL$it" }
        val pageType = nav?.obj("browseEndpoint")
            ?.obj("browseEndpointContextSupportedConfigs")
            ?.obj("browseEndpointContextMusicConfig")
            ?.str("pageType")

        val kind = when {
            !videoId.isNullOrBlank() -> YtItemKind.SONG
            pageType == "MUSIC_PAGE_TYPE_ALBUM" || browseId?.startsWith("MPREb_") == true -> YtItemKind.ALBUM
            pageType == "MUSIC_PAGE_TYPE_ARTIST" || browseId?.startsWith("UC") == true -> YtItemKind.ARTIST
            pageType == "MUSIC_PAGE_TYPE_PLAYLIST" || browseId?.startsWith("VL") == true || browseId?.startsWith("PL") == true -> YtItemKind.PLAYLIST
            else -> if (browseId != null) YtItemKind.PLAYLIST else return null
        }

        val artwork = extractBestThumbnail(
            r.obj("thumbnailRenderer")?.obj("musicThumbnailRenderer")?.obj("thumbnail"),
        )
        val artist = extractArtistFromRuns(subtitleRuns)
            ?: subtitle.substringAfter(" · ", subtitle).substringBefore(" · ")

        return YtItem(
            id = videoId ?: browseId ?: title,
            kind = kind,
            title = title,
            subtitle = subtitle,
            artworkUri = artwork,
            videoId = videoId,
            browseId = browseId,
            artist = artist,
        )
    }

    private fun parseResponsiveListItem(
        r: JsonObject,
        fallbackArtist: String?,
        fallbackAlbum: String?,
        fallbackArtwork: String?,
    ): YtItem? {
        val flexCols = r.arr("flexColumns") ?: return null
        val col0Runs = flexCols.getOrNull(0)?.asObj()
            ?.obj("musicResponsiveListItemFlexColumnRenderer")
            ?.obj("text")?.arr("runs")
        val title = col0Runs?.joinToString("") { it.asObj()?.str("text").orEmpty() }
            ?.takeIf { it.isNotBlank() } ?: return null

        val col1Runs = flexCols.getOrNull(1)?.asObj()
            ?.obj("musicResponsiveListItemFlexColumnRenderer")
            ?.obj("text")?.arr("runs")
        val col2Runs = flexCols.getOrNull(2)?.asObj()
            ?.obj("musicResponsiveListItemFlexColumnRenderer")
            ?.obj("text")?.arr("runs")

        val fixedDuration = r.arr("fixedColumns")?.firstOrNull()?.asObj()
            ?.obj("musicResponsiveListItemFixedColumnRenderer")
            ?.obj("text")?.let(::runsText)

        val videoId = r.obj("playlistItemData")?.str("videoId")
            ?: col0Runs.firstOrNull()?.asObj()?.obj("navigationEndpoint")?.obj("watchEndpoint")?.str("videoId")
            ?: r.obj("overlay")?.obj("musicItemThumbnailOverlayRenderer")
                ?.obj("content")?.obj("musicPlayButtonRenderer")
                ?.obj("playNavigationEndpoint")?.obj("watchEndpoint")?.str("videoId")
            ?: r.obj("navigationEndpoint")?.obj("watchEndpoint")?.str("videoId")

        val navBrowseId = r.obj("navigationEndpoint")?.obj("browseEndpoint")?.str("browseId")
            ?: col0Runs.firstOrNull()?.asObj()?.obj("navigationEndpoint")?.obj("browseEndpoint")?.str("browseId")
        val pageType = r.obj("navigationEndpoint")?.obj("browseEndpoint")
            ?.obj("browseEndpointContextSupportedConfigs")
            ?.obj("browseEndpointContextMusicConfig")
            ?.str("pageType")

        val kind = when {
            !videoId.isNullOrBlank() -> YtItemKind.SONG
            pageType == "MUSIC_PAGE_TYPE_ALBUM" || navBrowseId?.startsWith("MPREb_") == true -> YtItemKind.ALBUM
            pageType == "MUSIC_PAGE_TYPE_ARTIST" || navBrowseId?.startsWith("UC") == true -> YtItemKind.ARTIST
            pageType == "MUSIC_PAGE_TYPE_PLAYLIST" || navBrowseId?.startsWith("VL") == true || navBrowseId?.startsWith("PL") == true -> YtItemKind.PLAYLIST
            else -> return null
        }

        val subtitleParts = buildList {
            col1Runs?.let(::runsFromArray)?.takeIf { it.isNotBlank() }?.let(::add)
            col2Runs?.let(::runsFromArray)?.takeIf { it.isNotBlank() }?.let(::add)
        }
        val subtitle = subtitleParts.joinToString(" · ").ifBlank { fallbackArtist.orEmpty() }

        val durationMs = parseDurationText(fixedDuration)
            .takeIf { it > 0L }
            ?: extractDurationFromRuns(col1Runs)
            ?: extractDurationFromRuns(col2Runs)
            ?: 0L

        val artist = extractArtistFromRuns(col1Runs)
            ?: col1Runs?.firstOrNull()?.asObj()?.str("text")
                ?.takeUnless { it in TYPE_PREFIXES || parseDurationText(it) > 0L }
            ?: fallbackArtist.orEmpty()

        val album = extractAlbumFromRuns(col1Runs)
            ?: extractAlbumFromRuns(col2Runs)
            ?: fallbackAlbum.orEmpty()

        val artwork = extractBestThumbnail(
            r.obj("thumbnail")?.obj("musicThumbnailRenderer")?.obj("thumbnail"),
        ) ?: fallbackArtwork

        return YtItem(
            id = videoId ?: navBrowseId ?: title,
            kind = kind,
            title = title,
            subtitle = subtitle,
            artworkUri = artwork,
            videoId = videoId,
            browseId = navBrowseId,
            durationMs = durationMs,
            artist = artist,
            album = album,
        )
    }

    private fun inferKindFromBrowseId(browseId: String): YtItemKind = when {
        browseId.startsWith("MPREb_") -> YtItemKind.ALBUM
        browseId.startsWith("UC") -> YtItemKind.ARTIST
        else -> YtItemKind.PLAYLIST
    }

    private fun extractArtistFromRuns(runs: JsonArray?): String? {
        runs ?: return null
        val artists = runs.mapNotNull { el ->
            val obj = el.asObj() ?: return@mapNotNull null
            val bid = obj.obj("navigationEndpoint")?.obj("browseEndpoint")?.str("browseId")
            if (bid?.startsWith("UC") == true) obj.str("text") else null
        }
        return artists.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }

    private fun extractAlbumFromRuns(runs: JsonArray?): String? {
        runs ?: return null
        return runs.firstNotNullOfOrNull { el ->
            val obj = el.asObj() ?: return@firstNotNullOfOrNull null
            val bid = obj.obj("navigationEndpoint")?.obj("browseEndpoint")?.str("browseId")
            if (bid?.startsWith("MPREb_") == true) obj.str("text") else null
        }
    }

    private fun extractDurationFromRuns(runs: JsonArray?): Long? {
        runs ?: return null
        for (el in runs) {
            val ms = parseDurationText(el.asObj()?.str("text"))
            if (ms > 0L) return ms
        }
        return null
    }

    private fun extractBestThumbnail(thumbnailObj: JsonObject?): String? {
        val list = thumbnailObj?.arr("thumbnails") ?: return null
        val raw = list.lastOrNull()?.asObj()?.str("url") ?: return null
        return upsizeArtworkUrl(raw)
    }

    private fun runsText(obj: JsonObject?): String? = obj?.arr("runs")?.let(::runsFromArray)

    private fun runsFromArray(runs: JsonArray): String? =
        runs.joinToString("") { it.asObj()?.str("text").orEmpty() }.takeIf { it.isNotBlank() }

    private fun JsonElement.asObj(): JsonObject? = this as? JsonObject
    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.bool(key: String): Boolean =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() == true

    private val TYPE_PREFIXES = setOf("Song", "Video", "Album", "Single", "EP", "Artist", "Playlist")
}
