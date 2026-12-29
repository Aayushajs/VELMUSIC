package com.sanayu.music.studio

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.sanayu.music.R
import com.sanayu.music.reels.ReelsChip
import com.sanayu.music.ui.liquid.ButtonTone
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidBackButton
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidSegmentedControl
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.ui.liquid.share.CardPlace
import com.sanayu.music.ui.liquid.share.InAppShareSheet
import com.sanayu.music.ui.liquid.share.InAppShareViewModel
import com.sanayu.music.ui.liquid.share.readCover
import com.sanayu.music.ui.liquid.share.readPhoto
import com.sanayu.music.ui.liquid.share.saveCard
import com.sanayu.music.ui.liquid.share.sendCard
import com.sanayu.music.ui.liquid.share.songLink
import com.sanayu.music.ui.liquid.together.LocalTogether
import com.sanayu.music.ui.liquid.together.TogetherAddSongs
import com.sanayu.music.ui.component.LocalMenuState
import com.sanayu.music.together.TogetherJson
import com.sanayu.music.together.TogetherTrack
import com.sanayu.music.together.toMediaMetadata
import com.sanayu.music.together.toTogetherTrack
import com.sanayu.music.ui.utils.resize
import com.sanayu.music.utils.rememberPreference
import com.sanayu.music.utils.reportException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalTime
import kotlin.math.roundToInt

private const val PageWidthPx = 1080
private val StudioSignKey = stringPreferencesKey("studioSign")
private val StudioLanguageKey = stringPreferencesKey("studioLanguage")

private enum class Panel(@param:StringRes val label: Int) {
    Design(R.string.studio_tab_design), Words(R.string.studio_tab_words), Style(R.string.studio_tab_style), Photo(R.string.studio_tab_photo),
    Song(R.string.studio_tab_song)
}

/** Makes a picture to post: a wish, a thought, a couplet or a trip. Anyone can, with or without a partner. */
@Composable
fun StudioScreen(navController: NavController, inApp: InAppShareViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val colors = Liquid.colors

    var topic by rememberSaveable { mutableStateOf(topicAt(LocalTime.now().hour)) }
    var languageId by rememberPreference(StudioLanguageKey, LineLanguage.Hindi.id)
    val language = LineLanguage.entries.firstOrNull { it.id == languageId } ?: LineLanguage.Hindi
    var design by rememberSaveable { mutableStateOf(designsFor(topic).first()) }
    var shape by rememberSaveable { mutableStateOf(StudioShape.Status) }
    var panel by rememberSaveable { mutableStateOf(Panel.Design) }
    var words by rememberSaveable { mutableStateOf("") }
    /** Once they have written something themselves, picking a design or topic must not wipe it. */
    var own by rememberSaveable { mutableStateOf(false) }
    var savedSign by rememberPreference(StudioSignKey, "")
    // What is typed can't wait for the disk, or letters land in the wrong place.
    var typedSign by rememberSaveable { mutableStateOf<String?>(null) }
    val sign = typedSign ?: savedSign
    var font by rememberSaveable { mutableStateOf<StudioFont?>(null) }
    var ink by rememberSaveable { mutableIntStateOf(-1) }
    var scale by rememberSaveable { mutableFloatStateOf(1f) }
    var movedX by rememberSaveable { mutableFloatStateOf(0f) }
    var movedY by rememberSaveable { mutableFloatStateOf(0f) }
    var photoUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var photo by remember { mutableStateOf<ImageBitmap?>(null) }
    var look by rememberSaveable { mutableStateOf(PhotoLook.Original) }
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var panX by rememberSaveable { mutableFloatStateOf(0f) }
    var panY by rememberSaveable { mutableFloatStateOf(0f) }
    var working by remember { mutableStateOf(false) }
    val session = LocalTogether.current
    val sheet = LocalMenuState.current
    // Kept as the little that is needed to name and play it again.
    var songJson by rememberSaveable { mutableStateOf<String?>(null) }
    val song = remember(songJson) { songJson?.let { TogetherJson.decodeFromString(TogetherTrack.serializer(), it).toMediaMetadata() } }
    var songX by rememberSaveable { mutableFloatStateOf(0f) }
    var songY by rememberSaveable { mutableFloatStateOf(0f) }
    var cover by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(song?.thumbnailUrl) {
        cover = null
        cover = song?.thumbnailUrl?.let { readCover(context, it.resize(300, 300)) }
    }
    fun askForSong() {
        focus.clearFocus()
        if (session != null) sheet.show {
            TogetherAddSongs(
                session = session,
                onDismiss = sheet::dismiss,
                sendInChat = { songJson = TogetherJson.encodeToString(TogetherTrack.serializer(), it.toTogetherTrack()) },
                startWithChat = true,
                onlyChat = true,
                chatHint = R.string.studio_pick_song_hint,
                chatAction = R.string.pick_use,
            )
        }
    }

    var book by remember { mutableStateOf<LineBook>(emptyMap()) }
    var lines by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(Unit) { book = StudioLines.builtIn(context) }
    LaunchedEffect(book, topic, language) {
        if (book.isEmpty()) return@LaunchedEffect
        lines = book.lines(topic, language)
        if (!own && words !in lines) words = lines.firstOrNull().orEmpty()
        // New ones come after those already here, so what is on the page doesn't change by itself.
        lines = (lines + StudioLines.fresh(context, topic, language)).distinct()
    }
    LaunchedEffect(photoUri) { photo = photoUri?.let { readPhoto(context, it) } }

    fun pick(next: StudioDesign) {
        design = next
        // The words go back to where this design wants them, in its own colour.
        movedX = 0f; movedY = 0f; songX = 0f; songY = 0f; ink = -1; font = null; scale = 1f
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            photoUri = uri
            zoom = 1f; panX = 0f; panY = 0f
            if (!design.takesPhoto) pick(StudioDesign.Photo)
        }
    }
    fun askForPhoto() = pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    val page = rememberGraphicsLayer()
    val pageHeightPx = (PageWidthPx * shape.height.value / StudioWidth.value).roundToInt()
    fun make(then: suspend (File) -> Unit) {
        if (working) return
        working = true
        focus.clearFocus()
        scope.launch {
            try {
                then(saveCard(context, page.toImageBitmap()))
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

    val content = StudioContent(
        words, sign, font, StudioInks.getOrNull(ink), scale, Offset(movedX, movedY), photo, look, zoom, Offset(panX, panY),
        song?.let { StudioSong(it.title, it.artists.joinToString { a -> a.name }, cover) }, Offset(songX, songY),
    )
    val touch = remember {
        StudioTouch(
            moveWords = { by ->
                movedX = (movedX + by.x).coerceIn(-150f, 150f)
                movedY = (movedY + by.y).coerceIn(-shape.height.value * 0.45f, shape.height.value * 0.45f)
            },
            tapWords = { panel = Panel.Words },
            moveSong = { by ->
                songX = (songX + by.x).coerceIn(-150f, 150f)
                songY = (songY + by.y).coerceIn(-shape.height.value * 0.7f, shape.height.value * 0.7f)
            },
            tapSong = { panel = Panel.Song },
            tapPhoto = { askForPhoto() },
            movePhoto = { by, times ->
                zoom = (zoom * times).coerceIn(1f, 5f)
                val at = keepInFrame(Offset(panX, panY) + by, zoom)
                panX = at.x
                panY = at.y
            },
        )
    }

    Column(Modifier.fillMaxSize().background(colors.background).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            LiquidBackButton(onClick = { navController.navigateUp() })
            Text(stringResource(R.string.studio_title), style = LiquidTypography.headline, color = colors.label, maxLines = 1, modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
            LiquidSegmentedControl(
                StudioShape.entries.map { stringResource(it.label) }, shape.ordinal,
                { shape = StudioShape.entries[it]; movedX = 0f; movedY = 0f; songX = 0f; songY = 0f }, Modifier.width(132.dp),
            )
        }
        val along = song?.let { "♪ ${it.title} · ${it.artists.joinToString { a -> a.name }}\n${songLink(it.id)}" }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            val fit = with(LocalDensity.current) { minOf((maxWidth - 128.dp).toPx() / PageWidthPx, maxHeight.toPx() / pageHeightPx) }
            Page(fit, pageHeightPx, Modifier.clip(RoundedCornerShape(18.dp))) {
                StudioCard(
                    design, shape, content,
                    Modifier.drawWithContent {
                        page.record(size = IntSize(PageWidthPx, pageHeightPx)) { this@drawWithContent.drawContent() }
                        drawLayer(page)
                    },
                    touch,
                )
            }
            if (design.takesPhoto && photo == null) {
                // Over the page, not on it: it never ends up in the picture.
                LiquidButton(
                    stringResource(R.string.studio_add_photo), onClick = ::askForPhoto, icon = Icons.Rounded.Add, height = 42.dp,
                    tone = ButtonTone.Filled, containerColor = Color.White, contentColor = Color(0xFF231A1E),
                )
            }
            Column(Modifier.align(Alignment.BottomEnd).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                RoundAction(Icons.Rounded.Download, R.string.studio_save, !working) {
                    make { file ->
                        if (keepInGallery(context, file)) Toast.makeText(context, R.string.studio_saved, Toast.LENGTH_SHORT).show()
                        else sendCard(context, file, null, CardPlace.Anywhere)
                    }
                }
                RoundAction(Icons.Rounded.Share, R.string.card_more, !working) { make { sendCard(context, it, along, CardPlace.Anywhere) } }
            }
        }
        LiquidSegmentedControl(
            Panel.entries.map { stringResource(it.label) }, panel.ordinal,
            { focus.clearFocus(); panel = Panel.entries[it] }, Modifier.fillMaxWidth().padding(horizontal = PageMargin),
        )
        Column(Modifier.fillMaxWidth().height(176.dp).padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (panel) {
                Panel.Design -> {
                    TopicChips(topic) { topic = it; own = false; pick(designsFor(it).first()) }
                    DesignRow(topic, design, shape, content) { pick(it) }
                }
                Panel.Words -> {
                    Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        LiquidSegmentedControl(
                            LineLanguage.entries.map { stringResource(it.label) }, language.ordinal,
                            { languageId = LineLanguage.entries[it].id; own = false }, Modifier.weight(1f),
                        )
                        LiquidButton(stringResource(R.string.studio_another), onClick = { words = nextLine(lines, words); own = false }, icon = Icons.Rounded.Refresh, height = 36.dp)
                    }
                    Field(words, { words = it.take(240); own = true }, R.string.studio_write, lines = 2)
                    Field(sign, { typedSign = it.take(28); savedSign = it.take(28) }, R.string.studio_sign, lines = 1)
                }
                Panel.Style -> {
                    LazyRow(contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(StudioFont.entries, key = { it.name }) { option ->
                            ReelsChip(stringResource(option.label), selected = option == (font ?: design.font)) { font = option }
                        }
                    }
                    Inks(ink) { ink = it }
                    Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin), verticalAlignment = Alignment.CenterVertically) {
                        Text("A", style = LiquidTypography.footnote, color = colors.secondaryLabel)
                        val size = stringResource(R.string.studio_size)
                        Slider(
                            scale, { scale = it }, valueRange = 0.6f..1.7f,
                            colors = SliderDefaults.colors(thumbColor = colors.accent, activeTrackColor = colors.accent, inactiveTrackColor = colors.tertiaryBackground),
                            modifier = Modifier.weight(1f).height(36.dp).padding(horizontal = 12.dp).semantics { contentDescription = size },
                        )
                        Text("A", style = LiquidTypography.title2, color = colors.secondaryLabel)
                    }
                }
                Panel.Photo -> {
                    LiquidButton(
                        stringResource(if (photo == null) R.string.studio_add_photo else R.string.studio_other_photo), onClick = ::askForPhoto,
                        icon = Icons.Rounded.Add, height = 42.dp, modifier = Modifier.padding(horizontal = PageMargin).fillMaxWidth(),
                    )
                    LazyRow(contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(PhotoLook.entries, key = { it.name }) { option -> ReelsChip(stringResource(option.label), selected = option == look) { look = option } }
                    }
                    Text(stringResource(R.string.studio_photo_hint), style = LiquidTypography.footnote, color = colors.secondaryLabel, modifier = Modifier.padding(horizontal = PageMargin))
                }
                Panel.Song -> {
                    LiquidButton(
                        stringResource(if (song == null) R.string.studio_add_song else R.string.studio_other_song), onClick = ::askForSong,
                        icon = Icons.Rounded.MusicNote, height = 42.dp, modifier = Modifier.padding(horizontal = PageMargin).fillMaxWidth(),
                    )
                    if (song != null) LiquidButton(
                        stringResource(R.string.studio_remove_song), onClick = { songJson = null },
                        icon = Icons.Rounded.Close, height = 42.dp, modifier = Modifier.padding(horizontal = PageMargin).fillMaxWidth(),
                    )
                    Text(stringResource(R.string.studio_song_hint), style = LiquidTypography.footnote, color = colors.secondaryLabel, modifier = Modifier.padding(horizontal = PageMargin))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 10.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SendButton(R.string.card_whatsapp, Color(0xFF1FA855), !working) { make { sendCard(context, it, along, CardPlace.WhatsApp) } }
            SendButton(R.string.card_instagram, Color(0xFFC13584), !working) { make { sendCard(context, it, along, CardPlace.Instagram) } }
            SendButton(R.string.share_in_app, Color(0xFFD81B4A), !working) {
                make { file -> sheet.show { InAppShareSheet(inApp, navController, file, words, song, onDismiss = sheet::dismiss) } }
            }
        }
    }
}

/** Lays [content] out at the size it is sent, whatever the phone, and shows it [fit] times as large. */
@Composable
private fun Page(fit: Float, heightPx: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier.layout { measurable, _ ->
            val placeable = measurable.measure(Constraints.fixed(PageWidthPx, heightPx))
            layout((PageWidthPx * fit).roundToInt(), (heightPx * fit).roundToInt()) {
                placeable.placeWithLayer(0, 0) {
                    scaleX = fit
                    scaleY = fit
                    transformOrigin = TransformOrigin(0f, 0f)
                }
            }
        },
    ) {
        CompositionLocalProvider(LocalDensity provides Density(PageWidthPx / StudioWidth.value, 1f), content = content)
    }
}

/** A page made small enough for a list, with nothing in it to touch. */
@Composable
internal fun StudioThumb(design: StudioDesign, shape: StudioShape, content: StudioContent, height: Dp, modifier: Modifier = Modifier) {
    val pageHeightPx = (PageWidthPx * shape.height.value / StudioWidth.value).roundToInt()
    val fit = with(LocalDensity.current) { height.toPx() / pageHeightPx }
    Page(fit, pageHeightPx, modifier.clearAndSetSemantics {}) { StudioCard(design, shape, content) }
}

@Composable
private fun TopicChips(selected: Topic, onPick: (Topic) -> Unit) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = selected.ordinal)
    LazyRow(state = state, contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(Topic.entries, key = { it.name }) { ReelsChip(stringResource(it.label), selected = it == selected) { onPick(it) } }
    }
}

@Composable
private fun DesignRow(topic: Topic, selected: StudioDesign, shape: StudioShape, content: StudioContent, onPick: (StudioDesign) -> Unit) {
    val colors = Liquid.colors
    val state = rememberLazyListState()
    LaunchedEffect(topic) { state.scrollToItem(0) }
    LazyRow(state = state, contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(designsFor(topic), key = { it.name }) { option ->
            val name = stringResource(option.label)
            Box(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .border(2.dp, if (option == selected) colors.accent else Color.Transparent, RoundedCornerShape(12.dp))
                    .clickable(role = Role.Tab) { onPick(option) }
                    .semantics { this.selected = option == selected; contentDescription = name }
                    .padding(4.dp),
            ) {
                StudioThumb(option, shape, StudioContent(content.words, photo = content.photo, look = content.look), 92.dp, Modifier.clip(RoundedCornerShape(9.dp)))
            }
        }
    }
}

@Composable
private fun Inks(selected: Int, onPick: (Int) -> Unit) {
    val colors = Liquid.colors
    LazyRow(contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(StudioInks.size) { i ->
            val name = stringResource(R.string.studio_ink, i + 1)
            Box(
                Modifier.size(38.dp).clip(CircleShape)
                    .border(2.dp, if (i == selected) colors.accent else colors.tertiaryBackground, CircleShape)
                    .clickable(role = Role.RadioButton) { onPick(if (i == selected) -1 else i) }
                    .semantics { this.selected = i == selected; contentDescription = name }
                    .padding(5.dp).background(StudioInks[i], CircleShape),
            )
        }
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, @StringRes hint: Int, lines: Int) {
    val colors = Liquid.colors
    BasicTextField(
        value = value,
        onValueChange = onChange,
        maxLines = lines,
        singleLine = lines == 1,
        textStyle = LiquidTypography.callout.copy(color = colors.label),
        cursorBrush = SolidColor(colors.accent),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = if (lines == 1) ImeAction.Done else ImeAction.Default),
        decorationBox = { inner ->
            Box(Modifier.fillMaxWidth().background(colors.tertiaryBackground, RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 9.dp), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(stringResource(hint), style = LiquidTypography.callout, color = colors.secondaryLabel, maxLines = 1)
                inner()
            }
        },
        modifier = Modifier.fillMaxWidth().padding(horizontal = PageMargin),
    )
}

@Composable
private fun RowScope.SendButton(@StringRes label: Int, color: Color, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.weight(1f).height(48.dp).clip(CircleShape).background(color).clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(stringResource(label), style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1)
    }
}

@Composable
private fun RoundAction(icon: ImageVector, @StringRes label: Int, enabled: Boolean, onClick: () -> Unit) {
    val colors = Liquid.colors
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(colors.tertiaryBackground).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, stringResource(label), tint = colors.label, modifier = Modifier.size(22.dp))
    }
}

/** Home's way in: three pages fanned out, about what this hour calls for. */
@Composable
internal fun StudioHomeCard(modifier: Modifier = Modifier, onClick: () -> Unit) {
    val context = LocalContext.current
    val colors = Liquid.colors
    val topic = remember { topicAt(LocalTime.now().hour) }
    val languageId by rememberPreference(StudioLanguageKey, LineLanguage.Hindi.id)
    val language = LineLanguage.entries.firstOrNull { it.id == languageId } ?: LineLanguage.Hindi
    var book by remember { mutableStateOf<LineBook>(emptyMap()) }
    LaunchedEffect(Unit) { book = StudioLines.builtIn(context) }
    fun line(of: Topic) = StudioContent(book.lines(of, language).firstOrNull().orEmpty())
    Row(
        modifier
            .fillMaxWidth().height(132.dp).clip(RoundedCornerShape(20.dp)).background(colors.secondaryBackground)
            .clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(start = 18.dp, end = 8.dp)) {
            Text(stringResource(R.string.studio_home_title), style = LiquidTypography.title3.copy(fontWeight = FontWeight.Bold), color = colors.label)
            Text(stringResource(R.string.studio_home_text), style = LiquidTypography.footnote, color = colors.secondaryLabel, modifier = Modifier.padding(top = 4.dp))
        }
        Fan(listOf(topic, Topic.Shayari, Topic.Travel).map { designsFor(it).first() to line(it) })
        Spacer(Modifier.width(10.dp))
    }
}

@Composable
private fun Fan(pages: List<Pair<StudioDesign, StudioContent>>) {
    Box(Modifier.size(158.dp, 132.dp), contentAlignment = Alignment.Center) {
        for (i in listOf(1, 2, 0)) {
            val side = when (i) { 0 -> 0; 1 -> -1; else -> 1 }
            val (design, content) = pages[i]
            StudioThumb(
                design, StudioShape.Status, content, if (i == 0) 116.dp else 98.dp,
                Modifier.fanned(side).clip(RoundedCornerShape(8.dp)),
            )
        }
    }
}

private fun Modifier.fanned(side: Int): Modifier =
    this.then(Modifier.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(side * 42.dp.roundToPx(), if (side == 0) 0 else 5.dp.roundToPx()) { rotationZ = side * 10f }
        }
    })

/** Into Pictures/Sanayu. False where that needs a permission this isn't worth asking for. */
private suspend fun keepInGallery(context: Context, file: File): Boolean = withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext false
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Sanayu")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
    try {
        checkNotNull(resolver.openOutputStream(uri)).use { out -> file.inputStream().use { it.copyTo(out) } }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        true
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    }
}
