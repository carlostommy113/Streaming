package com.mochyy.mochymusic.ui.screens

import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.mochyy.mochymusic.LocalDatabase
import com.mochyy.mochymusic.LocalDownloadUtil
import com.mochyy.mochymusic.LocalPlayerAwareWindowInsets
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.db.entities.Song
import com.mochyy.mochymusic.extensions.toMediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private object SongGuessSession {
    var lastSongId: String? = null
}

@Composable
fun SongGuessGameScreen(onBack: () -> Unit) {
    val database = LocalDatabase.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val downloadUtil = LocalDownloadUtil.current
    val player = remember(context, downloadUtil) {
        val cacheSource = CacheDataSource.Factory()
            .setCache(downloadUtil.downloadCache)
            .setUpstreamDataSourceFactory(DefaultDataSource.Factory(context.applicationContext))
        val mediaSourceFactory = DefaultMediaSourceFactory(context.applicationContext)
            .setDataSourceFactory(cacheSource)
        ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(mediaSourceFactory)
            .build().apply {
            setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            repeatMode = Player.REPEAT_MODE_OFF
        }
    }
    var songs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var answer by remember { mutableStateOf<Song?>(null) }
    var choices by remember { mutableStateOf<List<Song>>(emptyList()) }
    var selected by remember { mutableStateOf<Song?>(null) }
    var score by remember { mutableIntStateOf(0) }
    var rounds by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var hasPlayedClip by remember { mutableStateOf(false) }
    val gameScope = rememberCoroutineScope()

    fun nextRound() {
        if (songs.size < 4) return
        val candidates = songs.filterNot { it.id == SongGuessSession.lastSongId }
        val target = (candidates.ifEmpty { songs }).random()
        SongGuessSession.lastSongId = target.id
        answer = target
        choices = (songs.filterNot { it.id == target.id }.shuffled().take(3) + target).shuffled()
        selected = null
        hasPlayedClip = false
        rounds++
        player.pause()
        player.clearMediaItems()
    }

    fun playClip() {
        val song = answer ?: return
        val clip = song.toMediaItem().buildUpon().setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(0).setEndPositionMs(10_000).build(),
        ).build()
        player.setMediaItem(clip)
        player.prepare()
        player.play()
        hasPlayedClip = true
    }

    LaunchedEffect(database, downloadUtil) {
        songs = withContext(Dispatchers.IO) {
            val downloadedIds = downloadUtil.downloads.value.values
                .asSequence()
                .filter { it.state == Download.STATE_COMPLETED }
                .map { it.request.id }
                .toSet()
            database.allSongs().first()
                .filter { song ->
                    song.song.title.isNotBlank() && song.id in downloadedIds
                }
                .distinctBy { it.id }
        }
        loading = false
        if (songs.size >= 4) nextRound()
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }

    val bottomPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues().calculateBottomPadding()
    Column(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 22.dp).padding(bottom = bottomPadding + 20.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("‹", color = MaterialTheme.colorScheme.onBackground, fontSize = 34.sp,
                modifier = Modifier.clickable(onClick = onBack).padding(horizontal = 10.dp))
            Text("Adivina la canción", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("★ $score", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }

        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Cargando tu música…")
            }
            songs.size < 4 -> Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("Necesitas al menos cuatro canciones descargadas en Mochy para jugar.",
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Text("El juego usa solo descargas completas y mostrará cuatro opciones. Descarga más canciones y vuelve aquí.",
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(18.dp))
            }
            else -> {
                Text("RONDA $rounds", color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Escucha la pista y luego elige el título correcto. Cada acierto suma 1 punto.",
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(8.dp))
                Card(
                    modifier = Modifier.fillMaxWidth().height(132.dp),
                    shape = RoundedCornerShape(28.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    if (selected?.id == answer?.id && answer != null) {
                        Box(Modifier.fillMaxSize()) {
                            AsyncImage(
                                model = answer?.thumbnailUrl,
                                contentDescription = "Portada de ${answer?.song?.title}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.48f)))
                            Column(
                                modifier = Modifier.align(Alignment.BottomStart).padding(18.dp),
                                verticalArrangement = Arrangement.Bottom,
                            ) {
                                Text("¡CORRECTO!", color = Color.White, fontWeight = FontWeight.Bold)
                                Text(answer?.song?.title.orEmpty(), color = Color.White,
                                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                                    maxLines = 1)
                                Text(answer?.artists?.firstOrNull()?.name.orEmpty(), color = Color.White)
                            }
                        }
                    } else {
                        Column(Modifier.fillMaxSize().padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center) {
                            Icon(painterResource(R.drawable.graphic_eq), null, Modifier.size(62.dp),
                                tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.height(14.dp))
                            Text("Escucha el fragmento", style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Button(onClick = ::playClip) { Text("▶  Escuchar pista (10 segundos)") }
                Spacer(Modifier.height(10.dp))
                Text("¿Qué canción es?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                if (!hasPlayedClip) {
                    Text("Primero escucha la pista para desbloquear las respuestas.",
                        color = MaterialTheme.colorScheme.secondary,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center)
                    Spacer(Modifier.height(6.dp))
                }
                choices.forEach { song ->
                    val correct = selected?.id == answer?.id && song.id == answer?.id
                    val wrong = selected?.id == song.id && song.id != answer?.id
                    val surface = when {
                        correct -> Color(0xFF2E7D55)
                        wrong -> MaterialTheme.colorScheme.errorContainer
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    }
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            .clickable(enabled = selected == null && hasPlayedClip) {
                                selected = song
                                player.pause()
                                if (song.id == answer?.id) {
                                    score++
                                    gameScope.launch {
                                        delay(1_600)
                                        nextRound()
                                    }
                                } else {
                                    gameScope.launch {
                                        delay(900)
                                        if (selected?.id == song.id) selected = null
                                    }
                                }
                            },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = surface),
                    ) {
                        Text("${song.song.title} · ${song.artists.firstOrNull()?.name.orEmpty()}",
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            maxLines = 1, fontWeight = FontWeight.Medium)
                    }
                }
                if (selected != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        if (selected?.id == answer?.id) "¡Correcto! Sigue la siguiente ronda…" else "No es esa. Prueba otra opción.",
                        color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}
