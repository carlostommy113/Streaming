package com.mochyy.mochymusic.ui.screens.gesture

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.constants.AppBackgroundImagesKey
import com.mochyy.mochymusic.constants.AppBackgroundIntervalKey
import com.mochyy.mochymusic.constants.AppBackgroundKey
import com.mochyy.mochymusic.utils.rememberPreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun AppBackgroundSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (selected, setSelected) = rememberPreference(AppBackgroundKey, "black")
    val (imagesValue, setImagesValue) = rememberPreference(AppBackgroundImagesKey, "")
    val (intervalMinutes, setIntervalMinutes) = rememberPreference(AppBackgroundIntervalKey, 2)
    val images = (imagesValue.split('|').filter(String::isNotBlank) + selected.takeIf { it.startsWith("file:") }.orEmpty())
        .distinct()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            val saved = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    runCatching {
                        val extension = when (context.contentResolver.getType(uri)?.lowercase()) {
                            "image/gif" -> "gif"
                            "image/png" -> "png"
                            "image/webp" -> "webp"
                            else -> "jpg"
                        }
                        val target = File(context.filesDir, "custom_app_background_${System.currentTimeMillis()}_${uri.hashCode()}.$extension")
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            target.outputStream().use { output -> input.copyTo(output) }
                        } ?: return@runCatching null
                        Uri.fromFile(target).toString()
                    }.getOrNull()
                }
            }
            if (saved.isNotEmpty()) {
                val combined = (images + saved).distinct()
                setImagesValue(combined.joinToString("|"))
                setSelected("carousel")
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.streaming_background_title), color = Color.White)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            listOf("black" to Color.Black, "pink" to Color(0xFFB73176), "blue" to Color(0xFF40BBD8), "purple" to Color(0xFF8C61C7)).forEach { (key, swatch) ->
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(swatch)
                        .border(if (selected == key) 3.dp else 1.dp, Color.White, CircleShape)
                        .clickable { setSelected(key) }
                )
            }
        }
        Text(
            stringResource(R.string.streaming_background_photo) + " (fotos y GIF; puedes elegir varias)",
            color = Color.White,
            modifier = Modifier.fillMaxWidth().clickable { picker.launch("image/*") }.padding(vertical = 8.dp),
        )
        if (images.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                images.forEach { image ->
                    Box {
                        AsyncImage(
                            model = image,
                            contentDescription = "Imagen de fondo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(76.dp).clip(RoundedCornerShape(12.dp))
                                .clickable { setSelected("carousel") },
                        )
                        Text(
                            "×",
                            color = Color.White,
                            modifier = Modifier.padding(4.dp).clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.75f))
                                .clickable {
                                    val remaining = images.filterNot { it == image }
                                    setImagesValue(remaining.joinToString("|"))
                                    if (selected == image) setSelected(if (remaining.isEmpty()) "black" else "carousel")
                                    else if (remaining.isEmpty() && selected == "carousel") setSelected("black")
                                    runCatching { File(Uri.parse(image).path.orEmpty()).delete() }
                                }.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Text("Cambiar imagen automáticamente cada:", color = Color.White)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 2, 5, 10).forEach { minutes ->
                    Text(
                        "$minutes min",
                        color = Color.White,
                        modifier = Modifier.clip(RoundedCornerShape(18.dp))
                            .background(if (intervalMinutes == minutes) Color(0xFFB73176) else Color(0xFF292929))
                            .clickable { setIntervalMinutes(minutes) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
            Text(
                stringResource(R.string.streaming_background_remove),
                color = Color.White,
                modifier = Modifier.clickable {
                    images.forEach { runCatching { File(Uri.parse(it).path.orEmpty()).delete() } }
                    setImagesValue("")
                    setSelected("black")
                }.padding(vertical = 6.dp),
            )
        } else if (selected.startsWith("file:")) {
            Text(
                stringResource(R.string.streaming_background_remove),
                color = Color.White,
                modifier = Modifier.clickable { setSelected("black") }.padding(vertical = 8.dp),
            )
        }
    }
}
