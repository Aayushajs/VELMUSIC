package com.sanayu.music.ui.liquid.share

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.sanayu.music.ui.component.LocalMenuState
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.sanayu.music.R
import com.sanayu.music.models.MediaMetadata
import com.sanayu.music.partner.seasonFor
import com.sanayu.music.partner.tones
import com.sanayu.music.reels.ReelsChip
import com.sanayu.music.ui.liquid.ButtonTone
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidBackButton
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.ui.liquid.rememberArtworkTones
import com.sanayu.music.ui.utils.resize
import com.sanayu.music.utils.reportException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import kotlin.math.roundToInt

private const val PageWidthPx = 1080
private const val PageHeightPx = 1920

/** The song a card is being made for: too much to pass through a navigation route. */
object SongCardRequest {
    var song: MediaMetadata? = null
        private set

    fun open(navController: NavController, song: MediaMetadata) {
        this.song = song
        navController.navigate("card") { launchSingleTop = true }
    }
}

/** Makes a full-screen picture of a song, to put on a WhatsApp status or send anywhere. */
@Composable
fun SongCardScreen(navController: NavController, inApp: InAppShareViewModel = hiltViewModel()) {
    val song = remember { SongCardRequest.song }
    if (song == null) {
        // Restored after the process ended: there is no song to make a card of any more.
        LaunchedEffect(Unit) { navController.navigateUp() }
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = Liquid.colors
    val season = remember(song.id) { seasonFor(song.title, LocalDate.now().monthValue) }
    val tones = rememberArtworkTones(song.thumbnailUrl?.resize(120, 120), season.tones())
    var design by rememberSaveable { mutableStateOf(CardDesign.Birds) }
    var words by rememberSaveable { mutableStateOf("") }
    var photoUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var photo by remember { mutableStateOf<ImageBitmap?>(null) }
    var cover by remember { mutableStateOf<ImageBitmap?>(null) }
    var working by remember { mutableStateOf(false) }
    val page = rememberGraphicsLayer()

    LaunchedEffect(song.thumbnailUrl) {
        cover = song.thumbnailUrl?.let { readCover(context, it.resize(1000, 1000)) }
    }
    LaunchedEffect(photoUri) { photo = photoUri?.let { readPhoto(context, it) } }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            photoUri = uri
            if (!design.takesPhoto) design = CardDesign.Photo
        }
    }

    val sheet = LocalMenuState.current
    /** [place] null keeps it in the app. */
    fun share(place: CardPlace?) {
        if (working) return
        working = true
        scope.launch {
            try {
                val file = saveCard(context, page.toImageBitmap())
                if (place == null) sheet.show { InAppShareSheet(inApp, navController, file, words, song, onDismiss = sheet::dismiss) }
                else sendCard(context, file, "${song.title} · ${song.artists.joinToString { it.name }}\n${songLink(song.id)}", place)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportException(e)
                Toast.makeText(context, R.string.card_failed, Toast.LENGTH_LONG).show()
            } finally {
                working = false
            }
        }
    }

    Column(Modifier.fillMaxSize().background(colors.background).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            LiquidBackButton(onClick = { navController.navigateUp() })
            Text(stringResource(R.string.card_title), style = LiquidTypography.headline, color = colors.label, modifier = Modifier.padding(start = 14.dp))
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            // Laid out at the size it is sent, whatever the phone, and shown smaller.
            val fit = with(LocalDensity.current) { minOf(maxWidth.toPx() * 0.86f / PageWidthPx, maxHeight.toPx() / PageHeightPx) }
            Box(
                Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .layout { measurable, _ ->
                        val placeable = measurable.measure(Constraints.fixed(PageWidthPx, PageHeightPx))
                        layout((PageWidthPx * fit).roundToInt(), (PageHeightPx * fit).roundToInt()) {
                            placeable.placeWithLayer(0, 0) {
                                scaleX = fit
                                scaleY = fit
                                transformOrigin = TransformOrigin(0f, 0f)
                            }
                        }
                    },
            ) {
                CompositionLocalProvider(LocalDensity provides Density(PageWidthPx / CardWidth.value, 1f)) {
                    SongCard(
                        design,
                        CardContent(song.title, song.artists.joinToString { it.name }, cover, photo, words, season, tones),
                        Modifier.drawWithContent {
                            page.record(size = IntSize(PageWidthPx, PageHeightPx)) { this@drawWithContent.drawContent() }
                            drawLayer(page)
                        },
                    )
                }
            }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(CardDesign.entries, key = { it.name }) { option ->
                ReelsChip(stringResource(option.label), selected = option == design) { design = option }
            }
        }
        BasicTextField(
            value = words,
            onValueChange = { words = it.take(120) },
            maxLines = 2,
            textStyle = LiquidTypography.body.copy(color = colors.label),
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            decorationBox = { inner ->
                Box(
                    Modifier.fillMaxWidth().background(colors.tertiaryBackground, RoundedCornerShape(24.dp)).padding(horizontal = 18.dp, vertical = 13.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (words.isEmpty()) Text(stringResource(R.string.card_words), style = LiquidTypography.body, color = colors.secondaryLabel)
                    inner()
                }
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 12.dp),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LiquidButton(
                text = stringResource(R.string.card_whatsapp),
                tone = ButtonTone.Filled,
                containerColor = Color(0xFF1FA855),
                contentColor = Color.White,
                enabled = !working,
                onClick = { share(CardPlace.WhatsApp) },
                modifier = Modifier.weight(1f),
            )
            LiquidButton(
                text = stringResource(R.string.card_instagram),
                tone = ButtonTone.Filled,
                containerColor = Color(0xFFC13584),
                contentColor = Color.White,
                enabled = !working,
                onClick = { share(CardPlace.Instagram) },
                modifier = Modifier.weight(1f),
            )
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 8.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LiquidButton(text = stringResource(R.string.card_add_photo), onClick = {
                pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }, modifier = Modifier.weight(1f))
            LiquidButton(text = stringResource(R.string.share_in_app), enabled = !working, onClick = { share(null) }, modifier = Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(bottom = 12.dp)) {
            LiquidButton(text = stringResource(R.string.card_more), enabled = !working, onClick = { share(CardPlace.Anywhere) }, modifier = Modifier.weight(1f))
        }
    }
}

/** A cover as a picture that can be drawn into another one. */
internal suspend fun readCover(context: Context, url: String): ImageBitmap? {
    val request = ImageRequest.Builder(context).data(url).allowHardware(false).build()
    return (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()?.asImageBitmap()
}

/** No larger than a card needs: a camera's full picture would be hundreds of megabytes in memory. */
internal suspend fun readPhoto(context: Context, uri: Uri, most: Int = 1920): ImageBitmap? = withContext(Dispatchers.IO) {
    runCatching {
        val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val scale = maxOf(info.size.width, info.size.height) / most.toFloat()
                if (scale > 1f) decoder.setTargetSize((info.size.width / scale).roundToInt(), (info.size.height / scale).roundToInt())
            }
        } else {
            @Suppress("DEPRECATION")
            MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
        }
        bitmap.asImageBitmap()
    }.onFailure(::reportException).getOrNull()
}

/** A new file to send. Only the last few are of any use; the app they went to has its own copy. */
internal fun freshCard(context: Context, ending: String): File {
    val folder = File(context.cacheDir, "cards").apply { mkdirs() }
    folder.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(3).forEach { it.delete() }
    return File(folder, "sanayu-${System.currentTimeMillis()}.$ending")
}

internal suspend fun saveCard(context: Context, image: ImageBitmap): File = withContext(Dispatchers.IO) {
    val source = image.asAndroidBitmap()
    val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && source.config == Bitmap.Config.HARDWARE) source.copy(Bitmap.Config.ARGB_8888, false) else source
    freshCard(context, "jpg").also { file ->
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 94, it)) { "The card could not be saved" } }
    }
}

internal enum class CardPlace { WhatsApp, Instagram, Anywhere }

internal fun sendCard(context: Context, file: File, text: String?, place: CardPlace) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.FileProvider", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType(if (file.extension == "mp4") "video/mp4" else "image/jpeg")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    if (text != null) send.putExtra(Intent.EXTRA_TEXT, text)
    send.clipData = ClipData.newRawUri(null, uri)
    val direct = when (place) {
        CardPlace.WhatsApp -> listOf(Intent(send).setPackage("com.whatsapp"), Intent(send).setPackage("com.whatsapp.w4b"))
        // Its own story screen first; if a version of Instagram has moved that, its usual choice of story, post or chat.
        CardPlace.Instagram -> listOf(
            Intent(send).setClassName("com.instagram.android", "com.instagram.share.handleractivity.StoryShareHandlerActivity"),
            Intent(send).setPackage("com.instagram.android"),
        )
        CardPlace.Anywhere -> emptyList()
    }
    for (intent in direct) {
        try {
            return context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }
    if (direct.isNotEmpty()) {
        Toast.makeText(context, if (place == CardPlace.WhatsApp) R.string.card_no_whatsapp else R.string.card_no_instagram, Toast.LENGTH_SHORT).show()
    }
    context.startActivity(Intent.createChooser(send, null))
}
