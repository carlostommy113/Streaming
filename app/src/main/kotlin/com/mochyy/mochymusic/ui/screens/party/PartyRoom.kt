package com.mochyy.mochymusic.ui.screens.party

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import androidx.navigation.NavHostController
import com.mochyy.mochymusic.LocalPlayerConnection
import com.mochyy.mochymusic.models.MediaMetadata
import com.mochyy.mochymusic.playback.queues.YouTubeQueue
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import androidx.media3.common.Player
import android.os.SystemClock

data class PartyTrack(val videoId: String, val title: String, val artist: String, val thumbnailUrl: String? = null, val durationMs: Long? = null)
data class PartyMember(val id: String, val name: String, val isHost: Boolean)
data class PartyPlayback(val track: PartyTrack? = null, val positionMs: Long = 0, val anchorMs: Long = 0, val isPlaying: Boolean = false, val seq: Long = 0)
data class PartyState(val code: String, val members: List<PartyMember> = emptyList(), val queue: List<PartyTrack> = emptyList(), val playback: PartyPlayback = PartyPlayback())

/** BitChord-compatible transport: REST creates/joins, WebSocket synchronizes state. */
object PartyRoomStore {
    var serverUrl: String = "https://bitchord-listen-together.onrender.com"
    private val _state = mutableStateOf<PartyState?>(null)
    val state: State<PartyState?> get() = _state
    private var token: String? = null
    private var localName = "My Music"
    private var pollJob: Job? = null
    private var socket: WebSocket? = null
    private var reconnectJob: Job? = null
    @Volatile private var pendingControl: String? = null
    @Volatile private var applyingRemote = false
    @Volatile private var suppressPlayerEventsUntilMs = 0L
    @Volatile private var serverOffsetMs = 0L
    @Volatile private var bestRttMs = Long.MAX_VALUE
    private val pendingPings = java.util.concurrent.ConcurrentHashMap<Long, Long>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    fun create(initialTrack: PartyTrack? = null, positionMs: Long = 0L, isPlaying: Boolean = false) {
        localName = "My Music"
        scope.launch {
            request(
                "POST",
                "/api/parties",
                JSONObject()
                    .put("userId", "mymusic-${UUID.randomUUID()}")
                    .put("deviceId", UUID.randomUUID().toString())
                    .put("displayName", localName),
                initialTrack,
                positionMs,
                isPlaying,
            )
        }
    }
    fun join(code: String) { localName = "Invitado"; scope.launch { request("POST", "/api/parties/${code.trim().uppercase()}/join", JSONObject().put("userId", "mymusic-${UUID.randomUUID()}").put("deviceId", UUID.randomUUID().toString()).put("displayName", localName)) } }
    fun setLocalPlayback(track: PartyTrack?, playing: Boolean) { val old = _state.value ?: return; if (track == null) return; _state.value = old.copy(playback = old.playback.copy(track = track, isPlaying = playing)) }
    fun sendLocalTrack(track: PartyTrack, playing: Boolean, positionMs: Long) {
        if (applyingRemote) return
        sendControl(JSONObject().put("type", "control").put("action", "setTrack").put("track", track.toJson()).put("positionMs", positionMs).put("isPlaying", playing).toString())
        updateLocalTrack(track, playing, positionMs)
    }
    fun sendPlaybackControl(action: String, positionMs: Long? = null) {
        if (applyingRemote) return
        val payload = JSONObject().put("type", "control").put("action", action)
        positionMs?.let { payload.put("positionMs", it) }
        sendControl(payload.toString())
        val old = _state.value ?: return
        val shouldPlay = when (action) { "play" -> true; "pause" -> false; else -> old.playback.isPlaying }
        _state.value = old.copy(playback = old.playback.copy(isPlaying = shouldPlay, positionMs = positionMs ?: old.playback.positionMs, anchorMs = serverNowMs()))
    }
    private fun updateLocalTrack(track: PartyTrack, playing: Boolean, positionMs: Long) {
        val old = _state.value ?: return
        _state.value = old.copy(playback = old.playback.copy(track = track, isPlaying = playing, positionMs = positionMs, anchorMs = serverNowMs()))
    }
    private fun sendControl(frame: String) {
        if (socket?.send(frame) != true) pendingControl = frame
    }
    private fun scheduleReconnect(code: String) {
        if (reconnectJob?.isActive == true) return
        reconnectJob = scope.launch {
            delay(1_000L)
            if (_state.value?.code == code && token != null && socket == null) {
                openSocket(code, null, 0L, false)
            }
        }
    }
    fun serverNowMs(): Long = System.currentTimeMillis() + serverOffsetMs
    fun msUntilServerTime(serverTimeMs: Long): Long = (serverTimeMs - serverNowMs()).coerceAtLeast(0L)
    fun setRemoteApplying(value: Boolean) {
        applyingRemote = value
        if (!value) suppressPlayerEventsUntilMs = SystemClock.elapsedRealtime() + 400L
    }
    fun isRemoteApplying(): Boolean =
        applyingRemote || SystemClock.elapsedRealtime() < suppressPlayerEventsUntilMs
    fun leave() {
        val code = _state.value?.code
        val authToken = token
        reconnectJob?.cancel()
        reconnectJob = null
        pendingControl = null
        socket?.close(1000, "left")
        socket = null
        pollJob?.cancel()
        pollJob = null
        if (code != null) {
            scope.launch {
                request(
                    method = "POST",
                    path = "/api/parties/$code/leave",
                    authorizationToken = authToken,
                )
            }
        }
        token = null
        _state.value = null
    }
    private suspend fun request(
        method: String,
        path: String,
        body: JSONObject? = null,
        initialTrack: PartyTrack? = null,
        initialPositionMs: Long = 0L,
        initialIsPlaying: Boolean = false,
        authorizationToken: String? = token,
    ) {
        val response = runCatching {
            val c = URL(serverUrl.trimEnd('/') + path).openConnection() as HttpURLConnection
            c.requestMethod = method; c.connectTimeout = 8000; c.readTimeout = 8000; c.setRequestProperty("Content-Type", "application/json")
            authorizationToken?.let { c.setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body.toString().toByteArray()) } }
            val text = (if (c.responseCode in 200..299) c.inputStream else c.errorStream).bufferedReader().use { it.readText() }
            c.disconnect(); text
        }.getOrNull() ?: return
        runCatching {
            val json = JSONObject(response)
            token = json.optString("token").ifBlank { token }
            val party = json.optJSONObject("party") ?: json
            val code = json.optString("code").ifBlank { party.optString("code") }
            if (code.isBlank()) return@runCatching
            val parsed = parseState(code, party, initialTrack)
            if (_state.value?.code != code || method != "GET") _state.value = parsed
            if (method != "GET") openSocket(code, initialTrack, initialPositionMs, initialIsPlaying)
        }
    }
    private fun openSocket(
        code: String,
        initialTrack: PartyTrack?,
        initialPositionMs: Long,
        initialIsPlaying: Boolean,
    ) {
        val auth = token ?: return
        val wsUrl = serverUrl.trimEnd('/').replaceFirst("https://", "wss://").replaceFirst("http://", "ws://") + "/ws/parties/$code"
        socket = OkHttpClient().newWebSocket(Request.Builder().url(wsUrl).header("Authorization", "Bearer $auth").build(), object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val frame = JSONObject(text); when (frame.optString("type")) {
                        "pong" -> { val sentAt = frame.optLong("clientMs", -1); val serverAt = frame.optLong("serverMs", -1); val received = System.currentTimeMillis(); val rtt = received - sentAt; if (sentAt >= 0 && serverAt >= 0 && rtt in 0..5000 && rtt < bestRttMs) { bestRttMs = rtt; serverOffsetMs = serverAt - (sentAt + received) / 2 } }
                        "welcome" -> {
                            frame.optJSONObject("party")?.let { wireParty ->
                                val current = _state.value
                                if (current != null) {
                                    val parsed = parseState(current.code, wireParty, initialTrack)
                                    val knownTrack = current.playback.track ?: initialTrack
                                    val incomingTrack = parsed.playback.track
                                    val mergedTrack = if (knownTrack != null && incomingTrack != null) {
                                        incomingTrack.preserveKnownArtwork(knownTrack)
                                    } else incomingTrack
                                    _state.value = parsed.copy(
                                        playback = parsed.playback.copy(track = mergedTrack)
                                    )
                                }
                            }
                            sendPing(webSocket)
                        }
                        "state" -> {
                            val playback = frame.optJSONObject("playback") ?: return
                            val old = _state.value ?: return
                            val incoming = playback.optJSONObject("track")?.toPartyTrack()
                            val previous = old.playback.track
                            val track = when {
                                incoming == null -> previous ?: initialTrack
                                incoming.videoId == previous?.videoId -> incoming.preserveKnownArtwork(previous)
                                else -> incoming
                            }
                            val seq = playback.optLong("seq")
                            if (seq >= old.playback.seq) {
                                _state.value = old.copy(
                                    playback = PartyPlayback(
                                        track = track,
                                        positionMs = playback.optLong("positionMs"),
                                        anchorMs = playback.optLong("anchorMs"),
                                        isPlaying = playback.optBoolean("isPlaying"),
                                        seq = seq,
                                    )
                                )
                            }
                        }
                        "members" -> { val a = frame.optJSONArray("members") ?: return; val m = (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { x -> PartyMember(x.optString("memberId"), x.optString("displayName").ifBlank { "Participante" }, x.optBoolean("isHost")) } }; _state.value = _state.value?.copy(members = m) }
                        "queue" -> { val a = frame.optJSONObject("queue")?.optJSONArray("items") ?: return; val q = (0 until a.length()).mapNotNull { a.optJSONObject(it)?.toPartyTrack() }; _state.value = _state.value?.copy(queue = q) }
                    }
                }
            }
            override fun onOpen(webSocket: WebSocket, response: Response) {
                reconnectJob?.cancel()
                reconnectJob = null
                pendingControl?.let { queued ->
                    if (webSocket.send(queued)) pendingControl = null
                }
                webSocket.send(JSONObject().put("type", "sync").toString())
                repeat(4) { attempt -> scope.launch { delay(attempt * 300L); sendPing(webSocket) } }
                scope.launch {
                    while (isActive && socket === webSocket) {
                        delay(5_000L)
                        sendPing(webSocket)
                        webSocket.send(JSONObject().put("type", "sync").toString())
                    }
                }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (socket === webSocket) {
                    socket = null
                    scheduleReconnect(code)
                }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (socket === webSocket) {
                    socket = null
                    val roomCode = _state.value?.code
                    if (roomCode != null) scheduleReconnect(roomCode)
                }
            }
        })
        initialTrack?.let { track ->
            scope.launch {
                delay(350)
                sendControl(
                    JSONObject()
                        .put("type", "control")
                        .put("action", "setTrack")
                        .put("track", track.toJson())
                        .put("positionMs", initialPositionMs.coerceAtLeast(0))
                        .put("isPlaying", initialIsPlaying)
                        .toString()
                )
            }
        }
    }
    private fun sendPing(ws: WebSocket) { val now = System.currentTimeMillis(); pendingPings[now] = now; ws.send(JSONObject().put("type", "ping").put("clientMs", now).toString()) }
    private fun parseState(code: String, p: JSONObject, initialTrack: PartyTrack? = null): PartyState {
        val members = mutableListOf<PartyMember>(); p.optJSONArray("members")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { members += PartyMember(it.optString("memberId"), it.optString("displayName").ifBlank { "Participante" }, it.optBoolean("isHost")) } }
        if (members.isEmpty()) members += PartyMember("local", localName, true)
        val playback = p.optJSONObject("playback") ?: JSONObject(); val trackJson = playback.optJSONObject("track")
        val track = trackJson?.toPartyTrack()
        val knownTrack = initialTrack ?: _state.value?.playback?.track
        val visibleTrack = when {
            track == null -> knownTrack
            knownTrack != null && knownTrack.videoId == track.videoId ->
                track.preserveKnownArtwork(knownTrack)
            else -> track
        }
        val queue = mutableListOf<PartyTrack>()
        val queueJson = p.optJSONObject("queue")?.optJSONArray("items") ?: p.optJSONArray("queue")
        queueJson?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { queue += PartyTrack(it.optString("videoId"), it.optString("title"), it.optString("artist"), it.optString("thumbnailUrl").takeIf(String::isNotBlank), it.optLong("durationMs").takeIf { d -> d > 0 }) } }
        return PartyState(code, members, queue, PartyPlayback(visibleTrack, playback.optLong("positionMs"), playback.optLong("anchorMs"), playback.optBoolean("isPlaying", initialTrack != null), playback.optLong("seq")))
    }
    private fun PartyTrack.preserveKnownArtwork(known: PartyTrack): PartyTrack {
        if (videoId != known.videoId) return this
        val genericThumbnail = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        val image = thumbnailUrl?.takeUnless { it == genericThumbnail } ?: known.thumbnailUrl ?: thumbnailUrl
        return copy(
            title = title.ifBlank { known.title },
            artist = artist.ifBlank { known.artist },
            thumbnailUrl = image,
            durationMs = durationMs ?: known.durationMs,
        )
    }

    private fun JSONObject.toPartyTrack(): PartyTrack? {
        val id = optString("videoId").takeIf { it.isNotBlank() && it != "null" } ?: return null
        return PartyTrack(
            videoId = id,
            title = optString("title").takeIf { it != "null" }.orEmpty(),
            artist = optString("artist").takeIf { it != "null" }.orEmpty(),
            thumbnailUrl = optString("thumbnailUrl").takeIf { it.isNotBlank() && it != "null" }
                ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg",
            durationMs = optLong("durationMs").takeIf { it > 0 },
        )
    }

    private fun PartyTrack.toJson() = JSONObject()
        .put("videoId", videoId)
        .put("title", title)
        .put("artist", artist)
        .put("thumbnailUrl", thumbnailUrl ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg")
        .put("durationMs", durationMs)
}

@Composable
fun PartyPlaybackSynchronizer() {
    val party = PartyRoomStore.state.value
    val connection = LocalPlayerConnection.current
    val activePlayer = connection?.service?.playerFlow?.collectAsState()?.value
        ?: connection?.player
    val scope = rememberCoroutineScope()
    var appliedSeq by remember(party?.code, activePlayer) { mutableLongStateOf(-1L) }

    // The service can replace its ExoPlayer instance during playback. Key every
    // synchronizer to playerFlow so listeners follow the currently audible player.
    LaunchedEffect(activePlayer, party?.code, party?.playback?.seq, party?.playback?.track?.videoId) {
        val remote = party?.playback ?: return@LaunchedEffect
        val track = remote.track ?: return@LaunchedEffect
        val exo = activePlayer ?: return@LaunchedEffect
        if (remote.seq <= appliedSeq) return@LaunchedEffect

        if (exo.currentMediaItem?.mediaId != track.videoId) {
            val metadata = MediaMetadata(
                id = track.videoId,
                title = track.title.ifBlank { track.videoId },
                artists = listOf(MediaMetadata.Artist(null, track.artist)),
                duration = track.durationMs?.div(1000)?.toInt() ?: 0,
                thumbnailUrl = track.thumbnailUrl
                    ?: "https://i.ytimg.com/vi/${track.videoId}/hqdefault.jpg",
            )
            connection?.playQueue(YouTubeQueue.forSong(null, metadata))
        }

        // Never start this client's decoder until its selected stream is ready.
        val prepared = withTimeoutOrNull(45_000) {
            while (
                exo.currentMediaItem?.mediaId != track.videoId ||
                exo.playbackState != Player.STATE_READY
            ) delay(100)
            true
        } == true
        if (!prepared) return@LaunchedEffect

        // Use the server anchor for a common start time; if the stream resolved
        // after that instant, catch up to the server's current playhead.
        if (remote.isPlaying && remote.anchorMs > 0L) {
            val wait = PartyRoomStore.msUntilServerTime(remote.anchorMs)
            if (wait > 0L) delay(wait)
        }
        val targetPosition = remote.positionMs + if (remote.isPlaying && remote.anchorMs > 0L) {
            (PartyRoomStore.serverNowMs() - remote.anchorMs).coerceAtLeast(0L)
        } else 0L
        exo.seekTo(targetPosition.coerceAtLeast(0L))
        if (remote.isPlaying) exo.play() else exo.pause()
        appliedSeq = remote.seq
    }

    // Reconcile while any destination is visible and rebind automatically when
    // MusicService swaps its active ExoPlayer.
    LaunchedEffect(activePlayer, party?.code) {
        val code = party?.code ?: return@LaunchedEffect
        val exo = activePlayer ?: return@LaunchedEffect
        var mismatchTrackId: String? = null
        var mismatchSinceMs = 0L
        while (isActive && PartyRoomStore.state.value?.code == code) {
            delay(500)
            val playback = PartyRoomStore.state.value?.playback ?: continue
            val track = playback.track ?: continue
            val trackId = track.videoId
            val actualPlayer = connection?.service?.playerFlow?.value ?: exo
            if (actualPlayer.currentMediaItem?.mediaId != trackId) {
                // A transition can be missed while the service swaps ExoPlayer or
                // the socket reconnects. Let the local intent publish first; if
                // the server state stays unchanged, restore its authoritative track.
                val now = SystemClock.elapsedRealtime()
                if (mismatchTrackId != trackId) {
                    mismatchTrackId = trackId
                    mismatchSinceMs = now
                } else if (now - mismatchSinceMs >= 1_800L) {
                    val latest = PartyRoomStore.state.value?.playback
                    if (latest?.seq == playback.seq && latest.track?.videoId == trackId) {
                        val metadata = MediaMetadata(
                            id = track.videoId,
                            title = track.title.ifBlank { track.videoId },
                            artists = listOf(MediaMetadata.Artist(null, track.artist)),
                            duration = track.durationMs?.div(1000)?.toInt() ?: 0,
                            thumbnailUrl = track.thumbnailUrl
                                ?: "https://i.ytimg.com/vi/${track.videoId}/hqdefault.jpg",
                        )
                        connection?.playQueue(YouTubeQueue.forSong(null, metadata))
                        val prepared = withTimeoutOrNull(45_000L) {
                            while (isActive) {
                                val fresh = connection?.service?.playerFlow?.value ?: connection?.player
                                if (
                                    fresh?.currentMediaItem?.mediaId == trackId &&
                                    fresh.playbackState == Player.STATE_READY
                                ) return@withTimeoutOrNull fresh
                                delay(100)
                            }
                            null
                        }
                        val stillCurrent = PartyRoomStore.state.value?.playback
                        if (
                            prepared != null &&
                            stillCurrent?.seq == playback.seq &&
                            stillCurrent.track?.videoId == trackId
                        ) {
                            val targetPosition = stillCurrent.positionMs +
                                if (stillCurrent.isPlaying && stillCurrent.anchorMs > 0L) {
                                    (PartyRoomStore.serverNowMs() - stillCurrent.anchorMs).coerceAtLeast(0L)
                                } else 0L
                            prepared.seekTo(targetPosition.coerceAtLeast(0L))
                            if (stillCurrent.isPlaying) prepared.play() else prepared.pause()
                        }
                    }
                    mismatchSinceMs = SystemClock.elapsedRealtime()
                }
                continue
            }
            mismatchTrackId = null
            mismatchSinceMs = 0L
            if (actualPlayer.playbackState != Player.STATE_READY) continue

            val target = playback.positionMs + if (playback.isPlaying && playback.anchorMs > 0L) {
                (PartyRoomStore.serverNowMs() - playback.anchorMs).coerceAtLeast(0L)
            } else 0L
            if (playback.isPlaying && !exo.playWhenReady) {
                val wait = PartyRoomStore.msUntilServerTime(playback.anchorMs)
                if (wait > 0L) delay(wait)
                val aligned = playback.positionMs +
                    (PartyRoomStore.serverNowMs() - playback.anchorMs).coerceAtLeast(0L)
                exo.seekTo(aligned.coerceAtLeast(0L))
                exo.play()
            } else if (!playback.isPlaying && exo.playWhenReady) {
                exo.pause()
                exo.seekTo(playback.positionMs.coerceAtLeast(0L))
            } else if (kotlin.math.abs(exo.currentPosition - target) > 1_500L) {
                exo.seekTo(target.coerceAtLeast(0L))
            }
        }
    }

    DisposableEffect(activePlayer, party?.code) {
        val exo = activePlayer ?: return@DisposableEffect onDispose { }
        var pendingSeekJob: Job? = null
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                scope.launch {
                    delay(180)
                    val expectedId = mediaItem?.mediaId
                    val metadata = connection?.mediaMetadata?.value
                        ?.takeIf { expectedId == null || it.id == expectedId }
                        ?: connection?.service?.currentMediaMetadata?.value
                            ?.takeIf { expectedId == null || it.id == expectedId }
                        ?: return@launch
                    // Remote transitions already exist in the room. Local choices
                    // differ from its state and become the new shared track.
                    if (PartyRoomStore.state.value?.playback?.track?.videoId == metadata.id) return@launch
                    PartyRoomStore.sendLocalTrack(
                        PartyTrack(
                            metadata.id,
                            metadata.title,
                            metadata.artists.joinToString { it.name },
                            metadata.thumbnailUrl
                                ?: "https://i.ytimg.com/vi/${metadata.id}/hqdefault.jpg",
                            metadata.duration.toLong(),
                        ),
                        exo.playWhenReady,
                        exo.currentPosition,
                    )
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (reason != Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) return
                if (PartyRoomStore.state.value?.playback?.isPlaying != playWhenReady) {
                    PartyRoomStore.sendPlaybackControl(
                        if (playWhenReady) "play" else "pause",
                        exo.currentPosition,
                    )
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason != Player.DISCONTINUITY_REASON_SEEK) return
                pendingSeekJob?.cancel()
                pendingSeekJob = scope.launch {
                    delay(300)
                    val playback = PartyRoomStore.state.value?.playback ?: return@launch
                    val roomPosition = playback.positionMs + if (playback.isPlaying && playback.anchorMs > 0L) {
                        (PartyRoomStore.serverNowMs() - playback.anchorMs).coerceAtLeast(0L)
                    } else 0L
                    val sameTrack = playback.track?.videoId == exo.currentMediaItem?.mediaId
                    if (!sameTrack || kotlin.math.abs(exo.currentPosition - roomPosition) > 1_500L) {
                        PartyRoomStore.sendPlaybackControl("seek", exo.currentPosition)
                    }
                }
            }
        }
        exo.addListener(listener)
        onDispose {
            pendingSeekJob?.cancel()
            exo.removeListener(listener)
        }
    }
}

@Composable
fun PartyRoomScreen(navController: NavHostController) {
    val party = PartyRoomStore.state.value
    val player = LocalPlayerConnection.current
    var code by remember { mutableStateOf("") }
    var confirmLeave by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Modo fiesta",
                color = Color.White,
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { navController.popBackStack() }) {
                Text("Cerrar", color = Color.LightGray)
            }
        }

        if (party != null) {
            Spacer(Modifier.height(4.dp))
            OutlinedButton(
                onClick = { confirmLeave = true },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF7777)),
                border = BorderStroke(1.dp, Color(0xFF713838)),
                shape = RoundedCornerShape(18.dp),
            ) {
                Text("Salir de la sala", fontWeight = FontWeight.SemiBold)
            }
        }

        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            if (party == null) {
                Spacer(Modifier.height(18.dp))
                Surface(
                    color = Color(0xFF151517),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(20.dp)) {
                        Text("ESCUCHA CON AMIGOS", color = Color.Gray, style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Comparte una sala y escucha la misma música en todos los dispositivos.",
                            color = Color.White,
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Spacer(Modifier.height(20.dp))
                        Button(
                            onClick = {
                                val meta = player?.mediaMetadata?.value
                                    ?: player?.service?.currentMediaMetadata?.value
                                    ?: player?.localMetadata
                                val title = meta?.title.orEmpty()
                                val artist = meta?.artists?.joinToString { it.name }.orEmpty()
                                val activePlayer = player?.service?.playerFlow?.value ?: player?.player
                                PartyRoomStore.create(
                                    initialTrack = if (title.isBlank() || meta == null) null
                                    else PartyTrack(
                                        meta.id,
                                        title,
                                        artist,
                                        meta.thumbnailUrl ?: "https://i.ytimg.com/vi/${meta.id}/hqdefault.jpg",
                                        meta.duration.toLong(),
                                    ),
                                    positionMs = activePlayer?.currentPosition ?: 0L,
                                    isPlaying = activePlayer?.isPlaying == true,
                                )
                            },
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Text("Crear sala", fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                Text("¿Tienes un código?", color = Color.White, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.uppercase().take(8) },
                    label = { Text("Código de sala") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { PartyRoomStore.join(code) },
                    enabled = code.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Text("Unirse a una sala", fontWeight = FontWeight.SemiBold)
                }
            } else {
                Spacer(Modifier.height(12.dp))
                Surface(
                    color = Color(0xFF151517),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("CÓDIGO DE LA SALA", color = Color.Gray, style = MaterialTheme.typography.labelMedium)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    party.code,
                                    color = Color.White,
                                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                                )
                            }
                            Icon(
                                Icons.Default.QrCode2,
                                contentDescription = "Código QR",
                                tint = Color.White,
                                modifier = Modifier.size(52.dp),
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        OutlinedButton(
                            onClick = { clipboard.setText(AnnotatedString(party.code)) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Copiar código")
                        }
                    }
                }

                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Participantes",
                        color = Color.White,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.weight(1f),
                    )
                    Surface(color = Color(0xFF242427), shape = RoundedCornerShape(50)) {
                        Text(
                            party.members.size.toString(),
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Surface(
                    color = Color(0xFF151517),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        party.members.forEachIndexed { index, member ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Surface(color = Color(0xFF303034), shape = RoundedCornerShape(50)) {
                                    Text(
                                        member.name.take(1).uppercase(),
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    member.name,
                                    color = Color.White,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f),
                                )
                                if (member.isHost) {
                                    Text("ANFITRIÓN", color = Color(0xFFB6B6BE), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            if (index < party.members.lastIndex) {
                                HorizontalDivider(color = Color(0xFF303034))
                            }
                        }
                    }
                }

                Spacer(Modifier.height(20.dp))
                Text("REPRODUCIENDO", color = Color.Gray, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(8.dp))
                Surface(
                    color = Color(0xFF1B1B1E),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val nowPlaying = party.playback.track
                        val coverUrl = nowPlaying?.thumbnailUrl
                            ?: nowPlaying?.videoId?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
                        if (coverUrl != null) {
                            AsyncImage(
                                model = coverUrl,
                                contentDescription = "Carátula de ${nowPlaying?.title.orEmpty()}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(72.dp).clip(RoundedCornerShape(16.dp)),
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                nowPlaying?.title ?: "Nada está sonando",
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                            )
                            Text(
                                nowPlaying?.artist ?: "La música de la sala aparecerá aquí",
                                color = Color.LightGray,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(
                                if (party.playback.isPlaying) "●  Reproduciendo" else "En pausa",
                                color = if (party.playback.isPlaying) Color(0xFF9DDBA8) else Color.Gray,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(20.dp))
                Text(
                    "Cola (${party.queue.size})",
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                )
                if (party.queue.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Aún no hay canciones en la cola", color = Color.Gray, style = MaterialTheme.typography.bodyMedium)
                } else {
                    Spacer(Modifier.height(8.dp))
                    party.queue.forEachIndexed { index, track ->
                        Surface(
                            color = Color(0xFF151517),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text((index + 1).toString(), color = Color.Gray, modifier = Modifier.width(28.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(track.title, color = Color.White, maxLines = 1)
                                    Text(track.artist, color = Color.Gray, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (confirmLeave && party != null) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Salir de la sala") },
            text = { Text("Dejarás de participar en la sala. La música seguirá para los demás.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLeave = false
                        PartyRoomStore.leave()
                        navController.popBackStack()
                    },
                ) {
                    Text("Salir", color = Color(0xFFFF7777))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmLeave = false }) { Text("Cancelar") }
            },
            containerColor = Color(0xFF1B1B1E),
            titleContentColor = Color.White,
            textContentColor = Color.LightGray,
        )
    }
}
