// MI-jeloles [AI4] (OE MI-szabalyzat, 1. sz. melleklet III.): a fajlban
// Anthropic Claude (Claude Code, Opus 5.5) segitsegevel keszult:
//   - a felhasznaloi felulet atdolgozasa (2026.11.28.)
//   - a kommentek rendezese (2026.12.13.)
// Sajat atnezessel es a tesztek futtatasaval ellenorizve. Reszletek: README.md, "AI usage".

package com.d2xcp0.sfm_vc_ocv.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.transform.Transformation
import android.graphics.Bitmap
import android.graphics.Matrix

// Display-only rotation - does not affect SfM pipeline
class RotateTransformation(private val degrees: Float) : Transformation {
    override val cacheKey = "rotate_$degrees"
    override suspend fun transform(input: Bitmap, size: coil.size.Size): Bitmap {
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(input, 0, 0, input.width, input.height, matrix, true)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GalleryScreen(
    onBack: () -> Unit,
    images: List<Uri>
) {
    val context = LocalContext.current
    var selectedImage by remember { mutableStateOf<Uri?>(null) }

    // Rendszer vissza: teljes kepernyos kepbol a racsra, a racsbol a fokepernyore
    BackHandler {
        if (selectedImage != null) selectedImage = null else onBack()
    }

    if (selectedImage != null) {
        FullscreenImage(
            uri = selectedImage!!,
            onClose = { selectedImage = null }
        )
    } else {
        Scaffold(
            topBar = { AppTopBar(title = "Gallery", onBack = onBack) }
        ) { paddingValues ->
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentPadding = PaddingValues(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(images) { uri ->
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(uri)
                            .transformations(RotateTransformation(90f))
                            .build(),
                        contentDescription = null,
                        modifier = Modifier
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { selectedImage = uri },
                        contentScale = ContentScale.Crop
                    )
                }
            }
        }
    }
}
