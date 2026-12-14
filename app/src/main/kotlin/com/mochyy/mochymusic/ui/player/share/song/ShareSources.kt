// ShareSources.kt

package com.mochyy.mochymusic.ui.player.share.song

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.transformations
import coil3.toBitmap
import com.mochyy.mochymusic.db.MusicDatabase
import com.mochyy.mochymusic.db.entities.LyricsEntity
import com.mochyy.mochymusic.lyrics.LyricsHelper
import com.mochyy.mochymusic.lyrics.LyricsUtils
import com.mochyy.mochymusic.playback.DownloadedMediaAssetStore
import com.mochyy.mochymusic.playback.MusicService
import com.mochyy.mochymusic.ui.player.CanvasArtworkPlaybackCache
import com.mochyy.mochymusic.ui.player.findCanvas
import com.mochyy.mochymusic.ui.player.lookUpVideo
import com.mochyy.mochymusic.ui.player.normalizeCanvasArtistName
import com.mochyy.mochymusic.ui.player.normalizeCanvasSongTitle
import com.mochyy.mochymusic.ui.player.share.coverPalette
import com.mochyy.mochymusic.ui.utils.SoftBlurTransformation
import com.mochyy.mochymusic.ui.utils.resize
import com.mochyy.mochymusic.backend.CatalogBackend
import com.mochyy.mochymusic.utils.toVideoStreams
import com.mochyy.mochymusic.utils.OfflineMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// matching the song to its video by listening to both can take a while; the video still plays lined up as-is until then
private const val VideoMatchTimeoutMs = 20_000L

// the cover's colours, the cover itself sharp for the card and blurred for the clouds
internal suspend fun loadShareArt(context: Context, session: SongShareSession) {
    val url = session.song.thumbnailUrl
    session.palette = coverPalette(context, url)
    val cover = loadBitmap(context, url?.resize(1080, 1080), size = 1080)
    val coverBlur = loadBitmap(context, url?.resize(544, 544), size = 192, blur = SoftBlurTransformation())
    session.art = session.art.copy(cover = cover, coverBlur = coverBlur)
}

// your own picture, big enough for a 4k export, and a soft blurred copy
internal suspend fun loadPictureArt(context: Context, session: SongShareSession, uri: Uri) {
    if (session.art.pictureUri == uri && session.art.picture != null) return
    val sharp = loadBitmap(context, uri, size = 2160)
    val blurred = loadBitmap(context, uri, size = 220, blur = SoftBlurTransformation(width = 160, radius = 3))
    session.art = session.art.copy(pictureUri = uri, picture = sharp, pictureBlur = blurred)
}

private suspend fun loadBitmap(context: Context, data: Any?, size: Int, blur: SoftBlurTransformation? = null): ImageBitmap? {
    if (data == null) return null
    return withContext(Dispatchers.IO) {
        runCatching {
            // kept in memory rather than on the gpu, so the software frames on old phones can draw it too
            val request = ImageRequest.Builder(context)
                .data(data)
                .size(size)
                .allowHardware(false)
                .apply { if (blur != null) transformations(blur) }
                .build()
            context.imageLoader.execute(request).image?.toBitmap()?.asImageBitmap()
        }.getOrNull()
    }
}

// the song's lyrics from the library, or fetched and kept there the same way the lyrics page does
internal suspend fun loadShareLyrics(session: SongShareSession, database: MusicDatabase, lyricsHelper: LyricsHelper?) {
    val id = session.song.id
    val stored = withContext(Dispatchers.IO) { database.lyrics(id).first() }?.takeIf { it.stillStands() }
    val raw = stored?.lyrics ?: lyricsHelper?.let { helper ->
        val fetched = runCatching { helper.getLyrics(session.song) }.getOrNull()
        if (fetched != null && fetched.provider != LyricsHelper.NoConnectionProvider) {
            withContext(Dispatchers.IO) {
                database.query { upsert(LyricsEntity.fromLookup(id, fetched.lyrics, fetched.provider)) }
            }
        }
        fetched?.lyrics
    }
    loadLyricsOffset(session, database)
    if (raw.isNullOrBlank() || raw == LyricsEntity.LYRICS_NOT_FOUND) {
        session.lyrics = Fetched.Missing
        return
    }
    val lines = withContext(Dispatchers.Default) { runCatching { LyricsUtils.parseLyricsCached(raw) }.getOrNull() }
        ?.filter { it.text.isNotBlank() }
    session.lyrics = if (lines.isNullOrEmpty()) Fetched.Missing else Fetched.Found(lines)
}

// how far this song's lyrics were nudged on the lyrics page, so the share lines them up the same way
internal suspend fun loadLyricsOffset(session: SongShareSession, database: MusicDatabase) {
    session.lyricsOffsetMs = withContext(Dispatchers.IO) { database.song(session.song.id).first()?.song?.lyricsOffset?.toLong() ?: 0L }
}

// Online mode refreshes provider links first; offline mode uses the durable download/cache.
internal suspend fun loadAnimatedCover(context: Context, session: SongShareSession) {
    val song = session.song
    val downloaded = runCatching { DownloadedMediaAssetStore.canvas(context, song.id) }.getOrNull()
    val cached = downloaded ?: CanvasArtworkPlaybackCache.get(song.id)
    val title = normalizeCanvasSongTitle(song.title)
    val artist = normalizeCanvasArtistName(session.share.artist)
    val duration = song.duration.takeIf { it > 0 }

    if (!OfflineMode.isOn && title.length >= 2 && artist.length >= 2) {
        val online = runCatching {
            findCanvas(context, title, artist, durationSec = duration, skipCache = true)
        }.getOrNull()
        val onlineUrl = online?.preferredAnimationUrl?.takeIf(String::isNotBlank)
        if (online != null) CanvasArtworkPlaybackCache.put(song.id, online)
        if (onlineUrl != null) {
            session.animatedCover = Fetched.Found(onlineUrl)
            return
        }
    }

    cached?.preferredAnimationUrl?.takeIf(String::isNotBlank)?.let {
        CanvasArtworkPlaybackCache.put(song.id, cached)
        session.animatedCover = Fetched.Found(it)
        return
    }
    session.animatedCover = Fetched.Missing
}

// Online mode resolves fresh provider streams; offline or failed lookups fall back to the downloaded video.
internal suspend fun findMusicVideo(context: Context, session: SongShareSession) {
    val song = session.song
    val downloaded = runCatching { DownloadedMediaAssetStore.musicVideo(context, song.id) }.getOrNull()
    if (!OfflineMode.isOn) {
        // Reuse the exact fresh stream the player is already using; a second forced lookup can return a 403 link.
        val online = runCatching {
            lookUpVideo(song.id, song.title, session.share.artist, song.isVideoSong)
        }.getOrNull()
        if (online != null) {
            session.musicVideo = Fetched.Found(ShareMusicVideo(online.videoId, online.streams) { it })
            return
        }
    }
    if (downloaded != null) {
        val savedSync = DownloadedMediaAssetStore.loadSync(context, song.id, downloaded.videoId)?.first
        session.musicVideo = Fetched.Found(
            ShareMusicVideo(downloaded.videoId, downloaded.streams) { songMs -> savedSync?.videoMsAt(songMs) ?: songMs },
        )
    } else {
        session.musicVideo = Fetched.Missing
    }
}

// lines the music video up with the song by listening to both; heavy, so it only runs once the music video is picked
internal suspend fun matchMusicVideo(session: SongShareSession, service: MusicService?) {
    val found = snapshotFlow { session.musicVideo }.first { it !is Fetched.Looking }.found ?: return
    if (found.videoId == session.song.id || service == null) return
    val map = withTimeoutOrNull(VideoMatchTimeoutMs) { runCatching { service.matchSongToVideo(session.song.id, found.videoId) }.getOrNull() }
        ?: return
    session.musicVideo = Fetched.Found(ShareMusicVideo(found.videoId, found.streams) { songMs -> map.videoMsAt(songMs) })
}

// resolves streams for a YouTube video picked from search inside Song Share; returns false if no playable video stream was found
internal suspend fun loadPickedYouTubeVideo(session: SongShareSession, videoId: String, title: String): Boolean {
    val streams = CatalogBackend.resolveVideoStreams(videoId).getOrNull()?.toVideoStreams() ?: return false
    if (streams.tracks.isEmpty()) return false
    session.pickedYouTubeTitle = title
    session.pickedYouTubeVideo = Fetched.Found(ShareMusicVideo(videoId, streams) { it })
    return true
}

// aligns a picked YouTube video with the song if its audio matches; unrelated videos stay on their fallback position
internal suspend fun matchPickedYouTubeVideo(session: SongShareSession, videoId: String, service: MusicService?) {
    if (videoId == session.song.id || service == null) return
    val map = withTimeoutOrNull(VideoMatchTimeoutMs) { runCatching { service.matchSongToVideo(session.song.id, videoId) }.getOrNull() }
        ?: return
    val current = session.pickedYouTubeVideo.found?.takeIf { it.videoId == videoId } ?: return
    session.pickedYouTubeVideo = Fetched.Found(ShareMusicVideo(current.videoId, current.streams) { songMs -> map.videoMsAt(songMs) })
}

// keeps a YouTube clip window inside the video's real duration so short loops and arbitrary videos never clip past EOF
internal fun youtubeClipWindow(video: ShareMusicVideo, songStartMs: Long, windowLengthMs: Long): Pair<Long, Long> {
    val safeWindow = windowLengthMs.coerceAtLeast(1L)
    val rawStart = video.videoMsAt(songStartMs).coerceAtLeast(0L)
    val duration = video.streams.durationMs
    if (duration <= 0L) return rawStart to safeWindow
    val clipLength = safeWindow.coerceAtMost(duration).coerceAtLeast(1L)
    val maxStart = (duration - clipLength).coerceAtLeast(0L)
    val start = when {
        rawStart <= maxStart -> rawStart
        maxStart == 0L -> 0L
        else -> rawStart % maxStart
    }
    return start to clipLength
}

// links run out after a few hours; an export fetches fresh ones first if they have
internal suspend fun freshMusicVideo(video: ShareMusicVideo): ShareMusicVideo {
    if (!video.streams.isExpired) return video
    return refreshMusicVideo(video) ?: video
}

// Retry once after a preview stream is rejected (for example HTTP 403) and preserve the song/video timing map.
internal suspend fun refreshMusicVideo(video: ShareMusicVideo): ShareMusicVideo? {
    if (OfflineMode.isOn) return null
    val streams = CatalogBackend.resolveVideoStreams(video.videoId).getOrNull()?.toVideoStreams() ?: return null
    return ShareMusicVideo(video.videoId, streams, video.videoMsAt)
}
