package com.mochyy.mochymusic.playback

import android.content.Context
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.mochyy.mochymusic.module.catalog.CanvasArtwork
import com.mochyy.mochymusic.ui.player.OfficialMusicVideo
import com.mochyy.mochymusic.utils.VideoStreams
import com.mochyy.mochymusic.utils.VideoTrack
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Durable, best-effort companions for an audio download. All files live in app-private filesDir so
 * Android's cache cleanup cannot silently remove offline artwork and videos.
 */
data class DownloadedMusicVideoUsage(val count: Int, val bytes: Long)

object DownloadedMediaAssetStore {
    private const val Root = "song_assets"
    private const val MaxArtworkBytes = 16L * 1024 * 1024
    private const val MaxCanvasBytes = 80L * 1024 * 1024
    private const val MaxMusicVideoBytes = 1024L * 1024 * 1024
    private const val VideoChunkBytes = 1024L * 1024
    private const val VideoNotificationChannel = "offline_video_downloads"

    fun setVideoQuality(context: Context, mediaId: String, quality: Int) {
        require(quality == 720 || quality == 1080)
        File(directory(context, mediaId), "video_disabled").delete()
        context.getSharedPreferences("offline_video_choices", Context.MODE_PRIVATE)
            .edit().putInt(mediaId, quality).apply()
    }

    fun videoQuality(context: Context, mediaId: String): Int =
        context.getSharedPreferences("offline_video_choices", Context.MODE_PRIVATE).getInt(mediaId, 720)

    fun musicVideoUsage(context: Context): DownloadedMusicVideoUsage {
        val assets = File(context.applicationContext.filesDir, Root)
        val videos = assets.walkTopDown()
            .filter { it.isFile && it.name == "youtube_video.mp4" && it.length() > 0L }
            .toList()
        return DownloadedMusicVideoUsage(
            count = videos.size,
            bytes = videos.sumOf(File::length),
        )
    }

    fun saveSync(context: Context, mediaId: String, videoId: String,
        map: com.mochyy.mochymusic.lyrics.SongVideoMap, lyrics: Boolean) {
        val runs = org.json.JSONArray()
        map.runs.forEach { run ->
            val points = org.json.JSONArray()
            run.points.forEach { points.put(org.json.JSONArray().put(it.songMs).put(it.deltaMs)) }
            runs.put(JSONObject().put("from", run.fromSongMs).put("to", run.toSongMs)
                .put("delta", run.deltaMs).put("points", points))
        }
        File(directory(context, mediaId), "sync.json").writeText(
            JSONObject().put("videoId", videoId).put("lyrics", lyrics).put("runs", runs).toString())
    }

    fun loadSync(context: Context, mediaId: String, videoId: String):
        Pair<com.mochyy.mochymusic.lyrics.SongVideoMap, Boolean>? = runCatching {
        val json = JSONObject(File(directory(context, mediaId), "sync.json").readText())
        if (json.getString("videoId") != videoId) return@runCatching null
        val runs = json.getJSONArray("runs")
        val map = com.mochyy.mochymusic.lyrics.SongVideoMap((0 until runs.length()).map { i ->
            val run = runs.getJSONObject(i)
            val points = run.getJSONArray("points")
            com.mochyy.mochymusic.lyrics.SongVideoMap.Run(run.getLong("from"), run.getLong("to"), run.getLong("delta"),
                (0 until points.length()).map { j ->
                    val point = points.getJSONArray(j)
                    com.mochyy.mochymusic.lyrics.SongVideoMap.Point(point.getLong(0), point.getLong(1))
                })
        })
        if (map.runs.isEmpty()) null else map to json.getBoolean("lyrics")
    }.getOrNull()

    data class SavedVideo(val folder: File, val title: String, val bytes: Long)

    fun savedVideos(context: Context): List<SavedVideo> =
        File(context.filesDir, Root).listFiles().orEmpty().mapNotNull { dir ->
            val video = File(dir, "youtube_video.mp4")
            if (!video.isFile || video.length() == 0L) return@mapNotNull null
            val metadata = runCatching { JSONObject(File(dir, "youtube_video.json").readText()) }.getOrNull()
            SavedVideo(dir, metadata?.optString("mediaId")?.takeIf { it.isNotBlank() }
                ?: metadata?.optString("videoId") ?: dir.name, video.length())
        }

    fun removeVideo(video: SavedVideo) {
        File(video.folder, "video_disabled").writeText("true")
        File(video.folder, "youtube_video.mp4").delete()
        File(video.folder, "youtube_video.json").delete()
    }

    fun removeSongAssets(context: Context, mediaId: String) {
        val dir = directory(context, mediaId)
        dir.deleteRecursively()
        dir.mkdirs()
    }

    private fun directory(context: Context, mediaId: String): File {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(mediaId.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(context.applicationContext.filesDir, "$Root/$hash").apply { mkdirs() }
    }

    fun coverFile(context: Context, mediaId: String): File? =
        File(directory(context, mediaId), "cover.img").takeIf { it.isFile && it.length() > 0L }

    fun canvas(context: Context, mediaId: String): CanvasArtwork? {
        val dir = directory(context, mediaId)
        val metadata = File(dir, "canvas.json")
        if (!metadata.isFile) return null
        return runCatching {
            val json = JSONObject(metadata.readText())
            val still = File(dir, "canvas_static.img").takeIf { it.isFile && it.length() > 0L }?.let(Uri::fromFile)?.toString()
            val motion = localCanvasMotionFile(dir)?.takeIf { it.isFile && it.length() > 0L }
                ?.takeUnless { it.extension == "m3u8" }
                ?.let(Uri::fromFile)?.toString()
            val remoteAnimation = json.optString("animationUrl").takeIf(String::isNotBlank)
            if (still == null && motion == null && remoteAnimation == null) null else CanvasArtwork(
                name = json.optString("name").takeIf(String::isNotBlank),
                artist = json.optString("artist").takeIf(String::isNotBlank),
                albumName = json.optString("album").takeIf(String::isNotBlank),
                static = still,
                animated = motion ?: remoteAnimation,
            )
        }.getOrNull()
    }

    fun musicVideo(context: Context, mediaId: String): OfficialMusicVideo? {
        val dir = directory(context, mediaId)
        val file = File(dir, "youtube_video.mp4").takeIf { it.isFile && it.length() > 0L } ?: return null
        return runCatching {
            val json = JSONObject(File(dir, "youtube_video.json").readText())
            val videoId = json.getString("videoId")
            val width = json.optInt("width", 640).coerceAtLeast(1)
            val height = json.optInt("height", 360).coerceAtLeast(1)
            val lines = json.optInt("lines", minOf(width, height)).coerceAtLeast(1)
            val track = VideoTrack(
                itag = -1,
                url = Uri.fromFile(file).toString(),
                mimeType = json.optString("mimeType", "video/mp4"),
                codecs = "",
                width = width,
                height = height,
                fps = 30,
                bitrate = 0,
                initRange = null,
                indexRange = null,
                contentLength = file.length(),
                lines = lines,
            )
            OfficialMusicVideo(
                videoId,
                VideoStreams(videoId, listOf(track), emptyMap(), Long.MAX_VALUE, json.optLong("durationMs", 0L)),
            )
        }.getOrNull()
    }

    suspend fun saveCover(context: Context, mediaId: String, url: String): File? {
        coverFile(context, mediaId)?.let { return it }
        return download(context, url, File(directory(context, mediaId), "cover.img"), MaxArtworkBytes)
    }

    suspend fun saveCanvas(context: Context, mediaId: String, artwork: CanvasArtwork) {
        val dir = directory(context, mediaId)
        val stillExists = File(dir, "canvas_static.img").isFile
        val animationUrl = artwork.preferredAnimationUrl?.takeIf(String::isNotBlank)
        val isHls = animationUrl?.let(::isHlsUrl) == true
        val motionExists = localCanvasMotionFile(dir)?.let { it.isFile && it.length() > 0L } == true
        if (!stillExists) {
            artwork.static?.takeIf(String::isNotBlank)?.let { url ->
                download(context, url, File(dir, "canvas_static.img"), MaxArtworkBytes)
            }
        }
        // HLS URLs are manifests, not videos. Keep the URL and let Media3 cache its individual
        // segments in the durable CanvasVideoCache instead of saving a tiny, unusable .m3u8 file.
        if (!motionExists && !isHls) {
            animationUrl?.let { url ->
                download(context, url, File(dir, canvasMotionFileName(url)), MaxCanvasBytes)
            }
        }
        val still = File(dir, "canvas_static.img").let { it.isFile && it.length() > 0L }
        val motion = localCanvasMotionFile(dir)?.let { it.isFile && it.length() > 0L } == true
        if (still || motion || animationUrl != null) {
            val json = JSONObject()
                .put("name", artwork.name.orEmpty())
                .put("artist", artwork.artist.orEmpty())
                .put("album", artwork.albumName.orEmpty())
            animationUrl?.let { json.put("animationUrl", it) }
            File(dir, "canvas.json").writeText(json
                .toString())
        }
    }

    private fun isHlsUrl(url: String): Boolean {
        val path = runCatching { Uri.parse(url).path.orEmpty() }.getOrDefault(url.substringBefore('?'))
        return path.endsWith(".m3u8", ignoreCase = true)
    }

    private fun canvasMotionFileName(url: String): String = when {
        url.contains(".webm", ignoreCase = true) -> "canvas_motion.webm"
        else -> "canvas_motion.mp4"
    }

    private fun localCanvasMotionFile(directory: File): File? {
        val mp4 = File(directory, "canvas_motion.mp4")
        if (mp4.isFile) return mp4
        val webm = File(directory, "canvas_motion.webm")
        if (webm.isFile) return webm

        // Older builds mislabeled downloaded MP4s as .bin. Fix the extension so CanvasArtworkPlayer
        // selects video/mp4 instead of treating the local file as an HLS playlist.
        val legacy = File(directory, "canvas_motion.bin")
        if (!legacy.isFile || legacy.length() < 12L) return null
        val header = runCatching {
            legacy.inputStream().use { input -> ByteArray(12).also { bytes -> input.read(bytes) } }
        }.getOrNull() ?: return legacy
        val signature = header.copyOfRange(4, 8).toString(Charsets.US_ASCII)
        val destination = when {
            signature == "ftyp" -> mp4
            header.take(4).toByteArray().contentEquals(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte())) -> webm
            else -> legacy
        }
        if (destination != legacy && legacy.renameTo(destination)) return destination
        return destination.takeIf { it.isFile } ?: legacy
    }

    suspend fun saveMusicVideo(context: Context, mediaId: String, video: OfficialMusicVideo) {
        val dir = directory(context, mediaId)
        if (File(dir, "video_disabled").exists()) return
        val output = File(dir, "youtube_video.mp4")
        if (output.isFile && output.length() > 0L) return
        val requestedQuality = videoQuality(context, mediaId)
        val candidates = (video.streams.tracksFor(requestedQuality) + video.streams.tracks)
            .asSequence()
            // YouTube commonly exposes video-only fragmented MP4 through DASH. The URL points
            // to the complete MP4 resource, so fetching it whole is playable as a local file.
            .filter { it.mimeType.equals("video/mp4", true) }
            .filter { it.contentLength == null || it.contentLength in 1L..MaxMusicVideoBytes }
            .distinctBy { it.url }
            .sortedBy { kotlin.math.abs(it.lines - requestedQuality) }
            .toList()
        if (candidates.isEmpty()) {
            android.util.Log.w("MochyDownload", "No MP4 track for ${video.videoId} at $requestedQuality")
            return
        }
        var candidate: VideoTrack? = null
        var saved: File? = null
        for (track in candidates) {
            val file = downloadVideo(context, track.url, output, MaxMusicVideoBytes, track.contentLength, video.streams.headers)
            if (file != null) {
                candidate = track
                saved = file
                break
            }
        }
        val selected = candidate
            ?: run {
                android.util.Log.w("MochyDownload", "All MP4 tracks failed for ${video.videoId} at $requestedQuality")
                return
            }
        val savedFile = saved ?: return
        if (File(dir, "video_disabled").exists()) { output.delete(); return }
        File(dir, "youtube_video.json").writeText(JSONObject()
            .put("mediaId", mediaId)
            .put("videoId", video.videoId)
            .put("mimeType", selected.mimeType)
            .put("width", selected.width)
            .put("height", selected.height)
            .put("lines", selected.lines)
            .put("durationMs", video.streams.durationMs)
            .put("bytes", savedFile.length())
            .toString())
    }

    private suspend fun download(
        context: Context,
        url: String,
        destination: File,
        maxBytes: Long,
        headers: Map<String, String> = emptyMap(),
    ): File? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return@withContext null
        if (destination.isFile && destination.length() > 0L) return@withContext destination
        val temp = File(destination.parentFile, "${destination.name}.part")
        runCatching {
            val builder = Request.Builder().url(url).get()
            headers.forEach { (name, value) -> builder.header(name, value) }
            com.mochyy.mochymusic.utils.AppProxy.sharedClient.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    android.util.Log.w("MochyDownload", "Asset request failed: HTTP ${response.code} (${url.substringBefore('?')})")
                    return@withContext null
                }
                val body = response.body ?: return@withContext null
                if (body.contentLength() > maxBytes) return@withContext null
                temp.outputStream().use { output ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var total = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > maxBytes) throw IllegalStateException("Media asset exceeds size limit")
                            output.write(buffer, 0, read)
                        }
                    }
                }
                if (temp.length() == 0L) return@withContext null
                if (!temp.renameTo(destination)) {
                    temp.copyTo(destination, overwrite = true)
                    temp.delete()
                }
                destination
            }
        }.onFailure { error ->
            android.util.Log.w("MochyDownload", "Asset request exception (${url.substringBefore('?')})", error)
        }.getOrNull().also { if (it == null) temp.delete() }
    }

    /** Googlevideo often rejects an un-ranged GET. Download the video-only track in byte ranges. */
    private suspend fun downloadVideo(
        context: Context,
        url: String,
        destination: File,
        maxBytes: Long,
        knownLength: Long?,
        headers: Map<String, String>,
    ): File? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return@withContext null
        if (destination.isFile && destination.length() > 0L) return@withContext destination
        val temp = File(destination.parentFile, "${destination.name}.part")
        var activeNotificationId: Int? = null
        runCatching {
            var totalLength = knownLength?.takeIf { it > 0L }
            if (totalLength == null) {
                val probe = Request.Builder().url(url).get().apply {
                    headers.forEach { (name, value) -> header(name, value) }
                    header("Range", "bytes=0-0")
                }.build()
                com.mochyy.mochymusic.utils.AppProxy.sharedClient.newCall(probe).execute().use { response ->
                    val range = response.header("Content-Range")
                    totalLength = range?.substringAfter('/')?.toLongOrNull()
                        ?: response.body?.contentLength()?.takeIf { response.code == 200 && it > 0L }
                }
            }
            val length = totalLength ?: return@withContext null
            if (length <= 0L || length > maxBytes) return@withContext null
            val notificationId = 2_100_000 + (destination.parentFile?.name?.hashCode()?.and(0x7fffffff) ?: 0)
            activeNotificationId = notificationId
            val notifications = NotificationManagerCompat.from(context)
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                manager.createNotificationChannel(
                    android.app.NotificationChannel(
                        VideoNotificationChannel,
                        "Descargas de videos",
                        android.app.NotificationManager.IMPORTANCE_LOW,
                    ),
                )
            }
            fun showProgress(done: Long) {
                val percent = ((done * 100L) / length).toInt().coerceIn(0, 100)
                runCatching {
                    notifications.notify(
                        notificationId,
                        NotificationCompat.Builder(context, VideoNotificationChannel)
                            .setSmallIcon(android.R.drawable.stat_sys_download)
                            .setContentTitle("Descargando video para reproducción offline")
                            .setContentText("$percent% · ${formatBytes(done)} de ${formatBytes(length)}")
                            .setProgress(100, percent, false)
                            .setOngoing(true)
                            .setOnlyAlertOnce(true)
                            .build(),
                    )
                }
            }
            showProgress(0L)
            temp.outputStream().use { output ->
                var offset = 0L
                while (offset < length) {
                    val end = (offset + VideoChunkBytes - 1L).coerceAtMost(length - 1L)
                    val request = Request.Builder().url(url).get().apply {
                        headers.forEach { (name, value) -> header(name, value) }
                        header("Range", "bytes=$offset-$end")
                    }.build()
                    com.mochyy.mochymusic.utils.AppProxy.sharedClient.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            android.util.Log.w("MochyDownload", "Video range failed: HTTP ${response.code} at $offset")
                            return@withContext null
                        }
                        if (offset > 0L && response.code == 200) return@withContext null
                        val body = response.body ?: return@withContext null
                        val bytes = body.byteStream().use { input -> input.copyTo(output) }
                        if (bytes <= 0L || bytes > end - offset + 1L) return@withContext null
                        offset += bytes
                        showProgress(offset.coerceAtMost(length))
                    }
                }
            }
            if (temp.length() != length) return@withContext null
            if (!temp.renameTo(destination)) {
                temp.copyTo(destination, overwrite = true)
                temp.delete()
            }
            runCatching { notifications.cancel(notificationId) }
            destination
        }.onFailure { error ->
            android.util.Log.w("MochyDownload", "Video range exception (${url.substringBefore('?')})", error)
        }.getOrNull().also {
            if (it == null) temp.delete()
            activeNotificationId?.let { id -> runCatching { NotificationManagerCompat.from(context).cancel(id) } }
        }
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> "%.1f MB".format(java.util.Locale.ROOT, bytes / 1024f / 1024f)
        bytes >= 1024L -> "%.0f KB".format(java.util.Locale.ROOT, bytes / 1024f)
        else -> "$bytes B"
    }
}
