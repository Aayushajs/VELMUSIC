package com.sanayu.music.partner

import androidx.annotation.StringRes
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import com.sanayu.music.R
import com.sanayu.music.ui.liquid.ActivityIndicator
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidBackButton
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.PageMargin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

private const val LongSide = 1440
/** Under the server's 700 kB, with room to spare. */
private const val MaxBytes = 640_000

/** The picture at [uri], upright and small enough to send, without where or when it was taken. */
internal suspend fun shrinkPhoto(context: Context, uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
    runCatching {
        val open = { context.contentResolver.openInputStream(uri) ?: error("The picture can't be opened") }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= LongSide) sample *= 2
        val raw = open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: error("Not a picture")
        // A file that says nothing about how it was held is upright.
        val held = runCatching { open().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) } }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val turn = when (held) {
            ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSVERSE -> 90
            ExifInterface.ORIENTATION_ROTATE_180, ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180
            ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSPOSE -> 270
            else -> 0
        }
        // Front cameras of some phones save the picture as in a mirror.
        val mirrored = held in setOf(ExifInterface.ORIENTATION_FLIP_HORIZONTAL, ExifInterface.ORIENTATION_FLIP_VERTICAL, ExifInterface.ORIENTATION_TRANSPOSE, ExifInterface.ORIENTATION_TRANSVERSE)
        val scale = minOf(1f, LongSide.toFloat() / maxOf(raw.width, raw.height))
        val turned = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postScale(if (mirrored) -scale else scale, scale); postRotate(turn.toFloat()) }, true)
        // JPEG has no see-through: what was would come out black.
        val ready = if (!turned.hasAlpha()) turned else Bitmap.createBitmap(turned.width, turned.height, Bitmap.Config.ARGB_8888).also { flat ->
            android.graphics.Canvas(flat).run { drawColor(android.graphics.Color.WHITE); drawBitmap(turned, 0f, 0f, null) }
        }
        var quality = 86
        var bytes: ByteArray
        do {
            bytes = ByteArrayOutputStream().also { ready.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
            quality -= 12
        } while (bytes.size > MaxBytes && quality > 20)
        bytes.takeIf { it.size <= MaxBytes }
    }.getOrNull()
}

/** A sticker or GIF the keyboard put in, as it is; one too big to send that way goes as a picture. */
internal suspend fun readSticker(context: Context, uri: Uri): ByteArray? {
    val bytes = withContext(Dispatchers.IO) {
        runCatching { context.contentResolver.openInputStream(uri)?.use { it.readNBytesCompat(MaxBytes + 1) } }.getOrNull()
    }
    return bytes?.takeIf { it.size in 1..MaxBytes } ?: shrinkPhoto(context, uri)
}

private fun java.io.InputStream.readNBytesCompat(most: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val part = ByteArray(16 * 1024)
    while (out.size() < most) {
        val read = read(part, 0, minOf(part.size, most - out.size()))
        if (read < 0) break
        out.write(part, 0, read)
    }
    return out.toByteArray()
}

/** One of the pair's pictures. It opens only with the pair's own credential. */
@Composable
internal fun PairPhoto(source: PhotoSource?, id: Long, modifier: Modifier, scale: ContentScale = ContentScale.Crop, ground: Color = Color.White.copy(alpha = 0.10f), @StringRes label: Int = R.string.partner_photo) {
    val context = LocalContext.current
    val request = remember(source, id) {
        source?.let {
            ImageRequest.Builder(context)
                .data(it.base + id)
                // By its address alone, a new partner's first photo would be shown as the last one's.
                .memoryCacheKey(it.cacheKey(id))
                .diskCacheKey(it.cacheKey(id))
                .httpHeaders(NetworkHeaders.Builder().set("Authorization", it.authorization).build())
                .build()
        }
    }
    AsyncImage(request, stringResource(label), modifier.background(ground), contentScale = scale)
}

@Composable
internal fun rememberPhotoSource(viewModel: PartnerViewModel, pair: String): PhotoSource? =
    produceState<PhotoSource?>(null, pair) { value = viewModel.photoSource(pair) }.value

@Composable
internal fun FullPhoto(source: PhotoSource?, id: Long, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).clickable(interactionSource = null, indication = null, onClick = onClose), contentAlignment = Alignment.Center) {
            PairPhoto(source, id, Modifier.fillMaxWidth(), ContentScale.Fit)
        }
    }
}

/** Every photo the two of [pair] have sent each other. */
@Composable
fun PartnerAlbumScreen(navController: NavController, pair: String, viewModel: PartnerViewModel = hiltViewModel()) {
    val colors = Liquid.colors
    val context = LocalContext.current
    val source = rememberPhotoSource(viewModel, pair)
    // Null while loading; a failure is told apart from an album with nothing in it.
    val album by produceState<Result<List<AlbumPhoto>>?>(null) {
        value = viewModel.album(pair)?.let { Result.success(it) } ?: Result.failure(IllegalStateException())
    }
    var shown by remember { mutableStateOf<Long?>(null) }
    shown?.let { FullPhoto(source, it) { shown = null } }

    Column(Modifier.fillMaxSize().background(colors.background).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            LiquidBackButton(onClick = { navController.navigateUp() })
            Text(stringResource(R.string.partner_album), style = LiquidTypography.headline, color = colors.label, modifier = Modifier.padding(start = 14.dp))
        }
        val photos = album?.getOrNull()
        when {
            album == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ActivityIndicator() }
            photos.isNullOrEmpty() -> Box(Modifier.fillMaxSize().padding(40.dp), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(if (photos == null) R.string.partner_unreachable else R.string.partner_album_empty),
                    style = LiquidTypography.body, color = colors.secondaryLabel, textAlign = TextAlign.Center,
                )
            }
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                contentPadding = PaddingValues(horizontal = PageMargin, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(photos, key = { it.id }) { photo ->
                    Column {
                        PairPhoto(source, photo.id, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp)).clickable { shown = photo.id })
                        Text(
                            DateUtils.formatDateTime(context, photo.at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH),
                            style = LiquidTypography.caption1, color = colors.secondaryLabel, modifier = Modifier.padding(top = 5.dp, start = 4.dp),
                        )
                    }
                }
            }
        }
    }
}
