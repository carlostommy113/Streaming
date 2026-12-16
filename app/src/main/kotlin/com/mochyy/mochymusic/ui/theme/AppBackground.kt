package com.mochyy.mochymusic.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import com.mochyy.mochymusic.constants.AppBackgroundImagesKey
import com.mochyy.mochymusic.constants.AppBackgroundIntervalKey
import com.mochyy.mochymusic.constants.AppBackgroundKey
import com.mochyy.mochymusic.utils.rememberPreference
import kotlinx.coroutines.delay

@Composable
fun AppBackground() {
    val (choice) = rememberPreference(AppBackgroundKey, "black")
    val (imagesValue) = rememberPreference(AppBackgroundImagesKey, "")
    val (intervalMinutes) = rememberPreference(AppBackgroundIntervalKey, 2)
    val images = remember(imagesValue) { imagesValue.split('|').filter(String::isNotBlank) }
    val color = when (choice) {
        "pink" -> Color(0xFF351327)
        "blue" -> Color(0xFF102D3A)
        "purple" -> Color(0xFF261838)
        else -> Color.Black
    }
    var currentIndex by remember(imagesValue) { mutableIntStateOf(0) }
    LaunchedEffect(imagesValue, intervalMinutes, choice) {
        if (choice == "carousel" && images.size > 1) {
            while (true) {
                delay(intervalMinutes.coerceAtLeast(1) * 60_000L)
                currentIndex = (currentIndex + 1) % images.size
            }
        }
    }
    val image = when {
        choice == "carousel" && images.isNotEmpty() -> images[currentIndex.coerceIn(images.indices)]
        choice.startsWith("file:") -> choice // Existing single-photo setting from earlier versions.
        else -> null
    }
    Box(Modifier.fillMaxSize().background(color)) {
        image?.let {
            AsyncImage(
                model = it,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
        }
    }
}
