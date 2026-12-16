package com.mochyy.mochymusic.ui.screens.audiolab

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.mochyy.mochymusic.LocalPlayerConnection
import com.mochyy.mochymusic.playback.audio.AudioOutputs
import com.mochyy.mochymusic.playback.audio.BluetoothCodecWatcher
import com.mochyy.mochymusic.ui.theme.InterFontFamily
import kotlinx.coroutines.flow.MutableStateFlow

@Composable
fun MyAudioScreen(navController: NavController) {
    val service = LocalPlayerConnection.current?.service
    val outputs = service?.audioOutputs
    val devices by remember(outputs) { outputs?.devices ?: MutableStateFlow(emptyList()) }.collectAsState()
    val bluetooth = rememberBluetoothCodecForMyAudio()
    val codecState by bluetooth.state.collectAsState()
    val active = devices.firstOrNull { it.isActive }

    val title = when (active?.kind) {
        AudioOutputs.Kind.BLUETOOTH -> active.name.ifBlank { "Bluetooth" }
        AudioOutputs.Kind.WIRED -> "Audífonos con cable"
        AudioOutputs.Kind.PHONE -> "Altavoz del teléfono"
        AudioOutputs.Kind.USB -> "Otra salida"
        AudioOutputs.Kind.HDMI -> "Otra salida"
        null -> "Sin audífonos conectados"
    }

    AudioLabPage(
        title = LabTitle("MI", "AUDIO", firstSize = 54.sp, secondSize = 62.sp),
        onBack = { navController.navigateUp() },
        subtitle = title,
    ) {
        LabSheetTitle("Salida actual")
        LabGroup {
            Text(
                title,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 23.sp,
                color = Color.White,
            )
            Spacer(Modifier.height(8.dp))
            when (active?.kind) {
                AudioOutputs.Kind.BLUETOOTH -> BluetoothOutputDetails(codecState, bluetooth::refresh)
                AudioOutputs.Kind.WIRED -> WiredOutputDetails(active)
                AudioOutputs.Kind.PHONE, AudioOutputs.Kind.USB, AudioOutputs.Kind.HDMI, null ->
                    Text(
                        if (active == null) "Conecta tus audífonos Bluetooth o con cable para ver los detalles de audio."
                        else "La salida actual no es Bluetooth ni audífonos con cable.",
                        fontFamily = InterFontFamily,
                        fontSize = 14.sp,
                        color = Color(0xFFB8B8BD),
                    )
            }
        }

        Spacer(Modifier.height(24.dp))
        LabSheetTitle("Qué significa")
        LabGroup {
            Text(
                "Bluetooth",
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                color = Color.White,
            )
            Text(
                "Muestra el códec que Android está usando con los audífonos y los datos que el sistema permite consultar.",
                fontFamily = InterFontFamily,
                fontSize = 13.sp,
                color = Color(0xFFB8B8BD),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Cable",
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                color = Color.White,
            )
            Text(
                "Muestra la salida reconocida por Android. La frecuencia y profundidad indicadas son capacidades reportadas por el dispositivo, no una medición de la canción.",
                fontFamily = InterFontFamily,
                fontSize = 13.sp,
                color = Color(0xFFB8B8BD),
            )
        }
    }
}

@Composable
private fun rememberBluetoothCodecForMyAudio(): BluetoothCodecWatcher {
    val context = LocalContext.current
    val watcher = remember { BluetoothCodecWatcher(context) }
    DisposableEffect(watcher) {
        watcher.start()
        onDispose { watcher.stop() }
    }
    return watcher
}

@Composable
private fun BluetoothOutputDetails(state: BluetoothCodecWatcher.State, refresh: () -> Unit) {
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        refresh()
    }
    when (state) {
        is BluetoothCodecWatcher.State.Known -> {
            InfoRowMyAudio("Códec", state.codec.name)
            state.codec.sampleRate?.let { InfoRowMyAudio("Frecuencia del códec", formatRate(it)) }
            state.codec.bits?.let { InfoRowMyAudio("Profundidad reportada", "${it} bits") }
            state.codec.ldac?.let { quality ->
                InfoRowMyAudio("Calidad LDAC", quality.kbps?.let { "$it kb/s" } ?: "Adaptativa")
            }
            if (state.codec.alternatives.isNotEmpty()) {
                InfoRowMyAudio("También compatibles", state.codec.alternatives.joinToString(", "))
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "El códec Bluetooth comprime el audio para enviarlo a los audífonos.",
                fontFamily = InterFontFamily,
                fontSize = 12.sp,
                color = Color(0xFFB8B8BD),
            )
        }
        is BluetoothCodecWatcher.State.NeedsPermission -> {
            InfoRowMyAudio("Audífonos", state.device)
            Text(
                "Permite acceso a dispositivos cercanos para consultar el códec Bluetooth.",
                fontFamily = InterFontFamily,
                fontSize = 13.sp,
                color = Color(0xFFB8B8BD),
                modifier = Modifier.padding(top = 8.dp, bottom = 10.dp),
            )
            Text(
                "Permitir",
                color = Color.White,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        permissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                    }
                }.padding(vertical = 8.dp),
            )
        }
        is BluetoothCodecWatcher.State.LeAudio -> {
            InfoRowMyAudio("Códec", "Bluetooth LE Audio")
            if (state.device.isNotBlank()) InfoRowMyAudio("Audífonos", state.device)
        }
        is BluetoothCodecWatcher.State.Unknown -> {
            InfoRowMyAudio("Audífonos", state.device)
            InfoRowMyAudio("Códec", "Android no lo informó")
            Text(
                "El teléfono no expone el códec para esta conexión.",
                fontFamily = InterFontFamily,
                fontSize = 12.sp,
                color = Color(0xFFB8B8BD),
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        BluetoothCodecWatcher.State.None -> Text(
            "No se detectó un códec Bluetooth activo.",
            fontFamily = InterFontFamily,
            fontSize = 14.sp,
            color = Color(0xFFB8B8BD),
        )
    }
}

@Composable
private fun WiredOutputDetails(device: AudioOutputs.Device) {
    InfoRowMyAudio("Salida", "Audífonos con cable")
    device.maxSampleRate?.let { InfoRowMyAudio("Frecuencia máxima reportada", formatRate(it)) }
    device.bitDepths.takeIf { it.isNotEmpty() }?.let {
        InfoRowMyAudio("Profundidades reportadas", it.joinToString("/") { bits -> "$bits bits" })
    }
    if (device.maxSampleRate == null && device.bitDepths.isEmpty()) {
        Text(
            "Android reconoce los audífonos, pero no informa sus capacidades de audio.",
            fontFamily = InterFontFamily,
            fontSize = 12.sp,
            color = Color(0xFFB8B8BD),
            modifier = Modifier.padding(top = 8.dp),
        )
    } else {
        Text(
            "Estos valores son capacidades reportadas por Android; no representan necesariamente el formato de la canción actual.",
            fontFamily = InterFontFamily,
            fontSize = 12.sp,
            color = Color(0xFFB8B8BD),
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun InfoRowMyAudio(label: String, value: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label.uppercase(), fontFamily = InterFontFamily, fontSize = 10.sp, color = Color(0xFF8E8E93))
        Text(value, fontFamily = InterFontFamily, fontSize = 14.sp, color = Color.White)
    }
}

private fun formatRate(rate: Int): String = "%.1f kHz".format(rate / 1000f)
