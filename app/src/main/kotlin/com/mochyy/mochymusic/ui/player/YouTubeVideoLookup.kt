// video lookup and timeline alignment backed solely by whichever catalog .mochypck is installed

package com.mochyy.mochymusic.ui.player

import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.mochyy.mochymusic.LocalPlayerConnection
import com.mochyy.mochymusic.backend.CatalogBackend
import com.mochyy.mochymusic.constants.YtVideoBackgroundLyricsSyncKey
import com.mochyy.mochymusic.db.entities.LyricsEntity.Companion.LYRICS_NOT_FOUND
import com.mochyy.mochymusic.module.catalog.SearchFilter
import com.mochyy.mochymusic.module.catalog.SongItem
import com.mochyy.mochymusic.module.catalog.WatchEndpoint
import com.mochyy.mochymusic.songedit.SongEdits
import com.mochyy.mochymusic.utils.VideoStreams
import com.mochyy.mochymusic.utils.rememberPreference
import com.mochyy.mochymusic.utils.toVideoStreams
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class OfficialMusicVideo(
    val videoId: String,
    val streams: VideoStreams,
)

@Immutable
class SongVideo(
    val videoId: String,
    val streams: VideoStreams,
    val positionAt: ((songPositionMs: Long) -> Long)?,
)

object YouTubeVideoUrlCache {
    private const val maxSize = 64
    private val map = LinkedHashMap<String, OfficialMusicVideo>(maxSize, 0.75f, true)

    @Synchronized
    fun contains(mediaId: String): Boolean = map[mediaId]?.streams?.isExpired == false

    @Synchronized
    fun get(mediaId: String): OfficialMusicVideo? = map[mediaId]

    @Synchronized
    fun put(mediaId: String, video: OfficialMusicVideo) {
        if (mediaId.isBlank()) return
        map[mediaId] = video
        while (map.size > maxSize) {
            val it = map.entries.iterator()
            if (it.hasNext()) {
                it.next()
                it.remove()
            } else break
        }
    }
}

suspend fun findOfficialMusicVideo(title: String, artist: String): OfficialMusicVideo? {
    val videoId = findOfficialMusicVideoId(title, artist) ?: return null
    val streams = CatalogBackend.resolveVideoStreams(videoId).getOrNull()?.toVideoStreams() ?: return null
    return OfficialMusicVideo(videoId = videoId, streams = streams)
}

private val ArtistNameSeparators = Regex("""\s*(?:,|&|×|\bx\b|\bfeat\.?|\bft\.?|\bfeaturing\b|\bwith\b)\s*""", RegexOption.IGNORE_CASE)

private fun normalizedArtistNames(raw: String): List<String> =
    raw.split(ArtistNameSeparators).map(::normalizeCanvasArtistName).filter { it.isNotBlank() }

suspend fun ownMusicVideo(mediaId: String): OfficialMusicVideo? =
    CatalogBackend.resolveVideoStreams(mediaId).getOrNull()?.toVideoStreams()?.let { OfficialMusicVideo(mediaId, it) }

suspend fun findOfficialMusicVideoId(title: String, artist: String): String? {
    if (title.isBlank() || artist.isBlank() || !CatalogBackend.isAvailable.value) return null
    val key = "$title|$artist"
    if (OfficialVideoIdCache.contains(key)) return OfficialVideoIdCache.get(key)

    val results = CatalogBackend.search(query = "$title $artist", filter = SearchFilter.FILTER_VIDEO)
        .getOrElse { return null }.items

    val normalizedTitle = normalizeCanvasSongTitle(title)
    val normalizedArtists = normalizedArtistNames(artist)

    val match = results
        .filterIsInstance<SongItem>()
        .filter { it.musicVideoType == WatchEndpoint.MUSIC_VIDEO_TYPE_OMV }
        .firstOrNull { candidate ->
            val candidateTitle = normalizeCanvasSongTitle(candidate.title)
            val candidateArtists = candidate.artists.flatMap { normalizedArtistNames(it.name) }
            (candidateTitle.contains(normalizedTitle, ignoreCase = true) || normalizedTitle.contains(candidateTitle, ignoreCase = true)) &&
                normalizedArtists.any { normalizedArtist ->
                    candidateArtists.any { candidateArtist ->
                        candidateArtist.contains(normalizedArtist, ignoreCase = true) || normalizedArtist.contains(candidateArtist, ignoreCase = true)
                    }
                }
        }
    OfficialVideoIdCache.put(key, match?.id)
    return match?.id
}

private object OfficialVideoIdCache {
    private const val maxSize = 64
    private val map = LinkedHashMap<String, String?>(maxSize, 0.75f, true)

    @Synchronized
    fun contains(key: String): Boolean = map.containsKey(key)

    @Synchronized
    fun get(key: String): String? = map[key]

    @Synchronized
    fun put(key: String, videoId: String?) {
        map[key] = videoId
        if (map.size > maxSize) map.remove(map.keys.first())
    }
}

@Immutable
class SongVideoLookup(val video: SongVideo?, val searching: Boolean)

@Composable
fun rememberSongVideo(
    mediaId: String,
    title: String,
    artist: String,
    isVideoSong: Boolean,
    enabled: Boolean,
): SongVideo? = rememberSongVideoLookup(mediaId, title, artist, isVideoSong, enabled).video

@Composable
fun rememberSongVideoLookup(
    mediaId: String,
    title: String,
    artist: String,
    isVideoSong: Boolean,
    enabled: Boolean,
): SongVideoLookup {
    val context = LocalContext.current
    val edits by SongEdits.all.collectAsState()
    val catalogAvailable by CatalogBackend.isAvailable.collectAsState()
    val pick = edits[mediaId]?.let { if (it.noVideo) NoVideoPick else it.videoId }
    val firstId = remember { mediaId }
    var found by remember(mediaId, pick) {
        mutableStateOf<OfficialMusicVideo?>(null)
    }
    var searching by remember(mediaId, pick) { mutableStateOf(enabled && found == null) }
    LaunchedEffect(mediaId, title, artist, enabled, isVideoSong, pick, catalogAvailable) {
        if (!enabled || mediaId.isBlank() || pick == NoVideoPick) {
            found = null
            searching = false
            return@LaunchedEffect
        }
        if (!catalogAvailable) {
            searching = false
            return@LaunchedEffect
        }
        if (found != null) {
            searching = false
            return@LaunchedEffect
        }
        searching = true
        delay(LookupSettleMs)
        val local = com.mochyy.mochymusic.playback.DownloadedMediaAssetStore.musicVideo(context, mediaId)
        val resolved = local ?: lookUpVideo(mediaId, title, artist, isVideoSong)
        found = resolved
        resolved?.let { video ->
            YouTubeVideoUrlCache.put(videoCacheKey(mediaId, isVideoSong), video)
        }
        searching = false
    }
    val video = found
    val positionAt = if (video != null) rememberVideoTimeline(mediaId, video.videoId) else null
    val songVideo = remember(video, positionAt) { video?.let { SongVideo(it.videoId, it.streams, positionAt) } }
    return remember(songVideo, searching) { SongVideoLookup(songVideo, searching) }
}

private const val LookupSettleMs = 500L
private const val NoVideoPick = "none"

private fun videoCacheKey(mediaId: String, isVideoSong: Boolean): String {
    val picked = SongEdits.of(mediaId)?.videoId
    return when {
        picked != null -> "pick:$picked"
        isVideoSong -> "self:$mediaId"
        else -> mediaId
    }
}

private fun cachedVideo(mediaId: String, isVideoSong: Boolean): OfficialMusicVideo? {
    if (SongEdits.of(mediaId)?.noVideo == true) return null
    val key = videoCacheKey(mediaId, isVideoSong)
    return if (YouTubeVideoUrlCache.contains(key)) YouTubeVideoUrlCache.get(key) else null
}

fun hasFoundVideo(mediaId: String, isVideoSong: Boolean): Boolean = cachedVideo(mediaId, isVideoSong) != null

private val lookupLock = Mutex()

internal suspend fun lookUpVideo(
    mediaId: String,
    title: String,
    artist: String,
    isVideoSong: Boolean,
    forceRefresh: Boolean = false,
): OfficialMusicVideo? = lookupLock.withLock {
        if (!CatalogBackend.isAvailable.value) return@withLock null
        val edit = SongEdits.of(mediaId)
        if (edit?.noVideo == true) return@withLock null
        val key = videoCacheKey(mediaId, isVideoSong)
        if (!forceRefresh && YouTubeVideoUrlCache.contains(key)) return@withLock YouTubeVideoUrlCache.get(key)
        val picked = edit?.videoId
        if (picked == null && !isVideoSong && (title.isBlank() || artist.isBlank())) return@withLock null
        val resolved = when {
            picked != null -> ownMusicVideo(picked)
            isVideoSong -> ownMusicVideo(mediaId)
            else -> findOfficialMusicVideo(title, artist)
        }
        resolved?.let { YouTubeVideoUrlCache.put(key, it) }
        resolved
    }

@Composable
private fun rememberVideoTimeline(mediaId: String, videoId: String): ((Long) -> Long)? {
    val playerConnection = LocalPlayerConnection.current ?: return null
    val context = LocalContext.current
    if (videoId == mediaId) return null
    val lyricsSyncEnabled by rememberPreference(YtVideoBackgroundLyricsSyncKey, defaultValue = true)
    val currentLyrics by playerConnection.currentLyrics.collectAsState(initial = null)

    var savedSync by remember(mediaId, videoId) { mutableStateOf<Pair<com.mochyy.mochymusic.lyrics.SongVideoMap, Boolean>?>(null) }
    var lyricTimeline by remember(mediaId) { mutableStateOf<LyricVideoTimeline?>(null) }
    var audioMap by remember(mediaId) { mutableStateOf<com.mochyy.mochymusic.lyrics.SongVideoMap?>(null) }
    LaunchedEffect(mediaId, videoId, currentLyrics?.lyrics, lyricsSyncEnabled) {
        val lyricsRaw = currentLyrics?.lyrics?.takeIf { it.isNotBlank() && it != LYRICS_NOT_FOUND }
        if (!lyricsSyncEnabled) {
            lyricTimeline = null
            audioMap = null
            return@LaunchedEffect
        }
        savedSync = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.mochyy.mochymusic.playback.DownloadedMediaAssetStore.loadSync(context, mediaId, videoId)
        }
        if (savedSync != null) return@LaunchedEffect
        val timeline = if (lyricsRaw == null) {
            null
        } else {
            val key = "$mediaId|$videoId|${lyricsRaw.hashCode()}"
            if (LyricVideoTimelineCache.contains(key)) {
                LyricVideoTimelineCache.get(key)
            } else {
                val built = try {
                    buildLyricVideoTimeline(videoId, lyricsRaw)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                LyricVideoTimelineCache.put(key, built)
                built
            }
        }
        lyricTimeline = timeline
        audioMap = if (timeline == null) playerConnection.service.matchSongToVideo(mediaId, videoId) else null
        (timeline?.map ?: audioMap)?.let { map ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.mochyy.mochymusic.playback.DownloadedMediaAssetStore.saveSync(context, mediaId, videoId, map, timeline != null)
            }
        }
    }

    return remember(lyricTimeline, audioMap, savedSync, lyricsSyncEnabled) {
        if (!lyricsSyncEnabled) return@remember null
        savedSync?.let { (map, lyrics) ->
            return@remember { songMs: Long -> map.videoMsAt(songMs + (if (lyrics) playerConnection.lyricsOffsetMs.value.toLong() else 0L)) }
        }
        audioMap?.let { map -> { songMs: Long -> map.videoMsAt(songMs) } }
            ?: lyricTimeline?.let { timeline ->
                { songMs: Long -> timeline.videoMsAt(songMs + playerConnection.lyricsOffsetMs.value) }
            }
    }
}
