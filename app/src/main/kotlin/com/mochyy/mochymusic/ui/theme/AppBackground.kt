package com.mochyy.mochymusic.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import com.mochyy.mochymusic.constants.AppBackgroundKey
import com.mochyy.mochymusic.utils.rememberPreference

@Composable
fun AppBackground() {
    val (choice) = rememberPreference(AppBackgroundKey, "black")
    val color = when (choice) {
        "pink" -> Color(0xFF351327)
        "blue" -> Color(0xFF102D3A)
        "purple" -> Color(0xFF261838)
        else -> Color.Black
    }
    Box(Modifier.fillMaxSize().background(color)) {
        if (choice.startsWith("file:")) {
            AsyncImage(
                model = choice,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
        }
    }
}
