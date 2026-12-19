package com.alexgu.alexphotos

import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The longest side of the picture as it is drawn here; a camera photo is far bigger than any screen. */
private const val LONGEST_SIDE_PIXELS = 2048

private sealed interface Loaded {
    data object Loading : Loaded
    data object Failed : Loaded
    data class Ready(val bitmap: ImageBitmap) : Loaded
}

/**
 * One picture that another app (for example the camera) asked Alex Photos to open. A picture hidden in Locked is not
 * drawn; the screen says so instead. [onOpenLibrary] goes on to the normal library.
 */
@Composable
fun SinglePictureScreen(picture: OpenedPicture, onOpenLibrary: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
        if (picture.decision == OpenedPictureDecision.HIDDEN_IN_LOCKED) {
            Message("This picture is hidden in Locked. Open the library and unlock it there to see it.")
        } else {
            PictureOrMessage(picture.uri)
        }
        TextButton(onClick = onOpenLibrary, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
            Text("Library", color = Color.White, fontSize = 17.sp)
        }
    }
}

@Composable
private fun PictureOrMessage(uri: Uri) {
    val context = LocalContext.current
    val loaded by produceState<Loaded>(Loaded.Loading, uri) {
        value = withContext(Dispatchers.IO) {
            try {
                val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                    val longest = maxOf(info.size.width, info.size.height)
                    decoder.setTargetSampleSize((longest / LONGEST_SIDE_PIXELS).coerceAtLeast(1))
                }
                Loaded.Ready(bitmap.asImageBitmap())
            } catch (error: Exception) {
                Loaded.Failed
            }
        }
    }
    when (val state = loaded) {
        Loaded.Loading -> Message("Opening the picture…")
        Loaded.Failed -> Message("This picture could not be opened.")
        is Loaded.Ready -> Image(
            bitmap = state.bitmap,
            contentDescription = "Picture",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun Message(text: String) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, color = Color.White, fontSize = 17.sp, textAlign = TextAlign.Center)
    }
}
