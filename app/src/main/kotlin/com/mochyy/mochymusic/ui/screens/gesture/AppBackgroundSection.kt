package com.mochyy.mochymusic.ui.screens.gesture

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mochyy.mochymusic.R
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
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val target = File(context.filesDir, "custom_app_background_${System.currentTimeMillis()}.jpg")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        target.outputStream().use { output -> input.copyTo(output) }
                    } ?: return@runCatching null
                    Uri.fromFile(target).toString()
                }.getOrNull()
            }
            if (saved != null) {
                val previous = selected.takeIf { it.startsWith("file:") }
                setSelected(saved)
                previous?.let { runCatching { File(Uri.parse(it).path.orEmpty()).delete() } }
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.streaming_background_title), color = Color.White)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            listOf("black" to Color.Black, "pink" to Color(0xFFB73176), "blue" to Color(0xFF40BBD8), "purple" to Color(0xFF8C61C7)).forEach { (key, swatch) ->
                androidx.compose.foundation.layout.Box(
                    Modifier.size(48.dp).clip(CircleShape).background(swatch)
                        .border(if (selected == key) 3.dp else 1.dp, Color.White, CircleShape)
                        .clickable { setSelected(key) }
                )
            }
        }
        Text(
            stringResource(R.string.streaming_background_photo),
            color = Color.White,
            modifier = Modifier.fillMaxWidth().clickable { picker.launch("image/*") }.padding(vertical = 10.dp),
        )
        if (selected.startsWith("file:")) Text(
            stringResource(R.string.streaming_background_remove),
            color = Color.White,
            modifier = Modifier.clickable { setSelected("black") }.padding(vertical = 8.dp),
        )
    }
}
