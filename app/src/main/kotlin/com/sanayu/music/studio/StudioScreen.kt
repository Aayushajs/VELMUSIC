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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import com.sanayu.music.LocalPlayerConnection
import com.sanayu.music.R
import com.sanayu.music.reels.ReelsChip
import com.sanayu.music.together.TogetherJson
import com.sanayu.music.together.TogetherTrack
import com.sanayu.music.together.toMediaMetadata
import com.sanayu.music.together.toTogetherTrack
import com.sanayu.music.ui.component.LocalMenuState
import com.sanayu.music.ui.liquid.ActivityIndicator
import com.sanayu.music.ui.liquid.ButtonTone
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidBackButton
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidSegmentedControl
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.LocalLiquidColors
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.ui.liquid.liquidDarkColors
import com.sanayu.music.ui.liquid.share.CardPlace
import com.sanayu.music.ui.liquid.share.InAppShareSheet
import com.sanayu.music.ui.liquid.share.InAppShareViewModel
import com.sanayu.music.ui.liquid.share.readCover
import com.sanayu.music.ui.liquid.share.readPhoto
import com.sanayu.music.ui.liquid.share.sendCard
import com.sanayu.music.ui.liquid.share.songLink
import com.sanayu.music.ui.liquid.together.LocalTogether
import com.sanayu.music.ui.liquid.together.TogetherAddSongs
import com.sanayu.music.ui.utils.resize
import com.sanayu.music.utils.rememberPreference
import com.sanayu.music.utils.reportException
import java.io.File
import java.time.LocalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

private val StudioSignKey = stringPreferencesKey("studioSign")
private val StudioLanguageKey = stringPreferencesKey("studioLanguage")

/** How long a video may be, in seconds. */
internal val StudioLengths = listOf(10, 15, 20, 30)
private const val MostMedia = 10

private enum class Tool(@param:StringRes val label: Int, val icon: ImageVector) {
    Templates(R.string.studio_tool_templates, Icons.Rounded.Dashboard), Media(R.string.studio_tool_media, Icons.Rounded.PhotoLibrary),
    Song(R.string.studio_tool_song, Icons.Rounded.MusicNote), Words(R.string.studio_tool_words, Icons.Rounded.TextFields),
    Style(R.string.studio_tab_style, Icons.Rounded.Palette), Effects(R.string.studio_tool_effects, Icons.Rounded.AutoAwesome),
}

/** Everything about the page being made, so that it can be put away and taken up again. */
@Serializable
internal data class StudioDraft(
    val topic: Topic,
    val design: StudioDesign,
    val shape: StudioShape = StudioShape.Status,
    val words: String = "",
    /** Once they have written something themselves, picking a design or topic must not wipe it. */
    val own: Boolean = false,
    val font: StudioFont? = null,
    val ink: Int = -1,
    val scale: Float = 1f,
    val movedX: Float = 0f, val movedY: Float = 0f,
    val songX: Float = 0f, val songY: Float = 0f,
    val media: List<StudioMedia> = emptyList(),
    val look: PhotoLook = PhotoLook.Original,
    val song: TogetherTrack? = null,
    /** The second of the song it starts at; below zero until the best part has been found. */
    val from: Float = -1f,
    val seconds: Int = 15,
    val motion: StudioMotion = StudioMotion.ZoomIn,
    val fx: StudioFx = StudioFx.None,
    val wordsIn: WordsIn = WordsIn.Rise,
) {
    /** A template brings its own place for the words, and its own way of moving. */
    fun with(next: StudioDesign) = copy(
        design = next, movedX = 0f, movedY = 0f, songX = 0f, songY = 0f, ink = -1, font = null, scale = 1f, motion = next.motion, fx = next.fx,
    )

    val shownMedia: List<StudioMedia> get() = if (design.takesPhoto) media else emptyList()
    /** There is something to hear or see move that a picture can't show. */
    val wantsVideo: Boolean get() = song != null || shownMedia.size > 1 || shownMedia.any { it.video }
}

internal val StudioDesign.motion: StudioMotion get() = when (this) {
    StudioDesign.Paper, StudioDesign.Velvet, StudioDesign.Poster, StudioDesign.Party -> StudioMotion.Still
    StudioDesign.Movie -> StudioMotion.Drift
    StudioDesign.Heart -> StudioMotion.Pulse
    else -> StudioMotion.ZoomIn
}

internal val StudioDesign.fx: StudioFx get() = when (this) {
    StudioDesign.Heart, StudioDesign.Lanterns -> StudioFx.Hearts
    StudioDesign.Velvet -> StudioFx.Petals
    StudioDesign.Winter -> StudioFx.Snow
    StudioDesign.Moon, StudioDesign.Toran, StudioDesign.Party -> StudioFx.Sparkle
    StudioDesign.Record -> StudioFx.Lights
    else -> StudioFx.None
}

private val DraftSaver = Saver<StudioDraft, String>({ TogetherJson.encodeToString(StudioDraft.serializer(), it) }, { TogetherJson.decodeFromString(StudioDraft.serializer(), it) })

/** What the page becomes, and where it goes. */
private enum class Goal(@param:StringRes val label: Int, val icon: ImageVector, val color: Color) {
    Save(R.string.studio_save_short, Icons.Rounded.Download, Color(0xFF3A3A3C)),
    WhatsApp(R.string.card_whatsapp, Icons.AutoMirrored.Rounded.Chat, Color(0xFF1FA855)),
    Instagram(R.string.card_instagram, Icons.Rounded.PhotoCamera, Color(0xFFC13584)),
    InApp(R.string.share_in_app, Icons.Rounded.Favorite, Color(0xFFD81B4A)),
    More(R.string.card_more, Icons.Rounded.Share, Color(0xFF3A3A3C)),
}

/** Makes a picture or a short video with a song, to post anywhere. Anyone can, with or without a partner. */
@Composable
fun StudioScreen(navController: NavController, inApp: InAppShareViewModel = hiltViewModel()) = CompositionLocalProvider(LocalLiquidColors provides liquidDarkColors()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val colors = Liquid.colors
    val session = LocalTogether.current
    val sheet = LocalMenuState.current

    var draft by rememberSaveable(stateSaver = DraftSaver) { mutableStateOf(topicAt(LocalTime.now().hour).let { StudioDraft(it, designsFor(it).first()).with(designsFor(it).first()) }) }
    var tool by rememberSaveable { mutableStateOf(Tool.Templates) }
    var languageId by rememberPreference(StudioLanguageKey, LineLanguage.Hindi.id)
    val language = LineLanguage.entries.firstOrNull { it.id == languageId } ?: LineLanguage.Hindi
    var savedSign by rememberPreference(StudioSignKey, "")
    // What is typed can't wait for the disk, or letters land in the wrong place.
    var typedSign by rememberSaveable { mutableStateOf<String?>(null) }
    val sign = typedSign ?: savedSign

    // Words to start from.
    var book by remember { mutableStateOf<LineBook>(emptyMap()) }
    var lines by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(Unit) { book = StudioLines.builtIn(context) }
    LaunchedEffect(book, draft.topic, language) {
        if (book.isEmpty()) return@LaunchedEffect
        lines = book.lines(draft.topic, language)
        if (!draft.own && draft.words !in lines) draft = draft.copy(words = lines.firstOrNull().orEmpty())
        // New ones come after those already here, so what is on the page doesn't change by itself.
        lines = (lines + StudioLines.fresh(context, draft.topic, language)).distinct()
    }

    // Photos, and a still of every video.
    val photos = remember { mutableStateMapOf<String, ImageBitmap>() }
    LaunchedEffect(draft.media.map { it.uri }) {
        photos.keys.retainAll(draft.media.map { it.uri }.toSet())
        for (one in draft.media) if (one.uri !in photos) {
            val uri = Uri.parse(one.uri)
            (if (one.video) videoStill(context, uri)?.asImageBitmap() else readPhoto(context, uri, 1440))?.let { photos[one.uri] = it }
        }
    }
    var adding by remember { mutableStateOf(false) }
    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MostMedia)) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        adding = true
        scope.launch {
            val found = uris.mapNotNull { uri ->
                if (context.contentResolver.getType(uri)?.startsWith("video/") == true) readVideo(context, uri) else StudioMedia(uri.toString())
            }
            if (found.size < uris.size) Toast.makeText(context, R.string.studio_media_unreadable, Toast.LENGTH_LONG).show()
            val all = (draft.media + found).distinctBy { it.uri }.take(MostMedia)
            draft = (if (draft.design.takesPhoto) draft else draft.with(StudioDesign.Photo)).copy(media = all)
            adding = false
        }
    }
    fun askForMedia() { focus.clearFocus(); pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }

    // The song.
    val song = remember(draft.song) { draft.song?.toMediaMetadata() }
    var cover by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(song?.thumbnailUrl) {
        cover = null
        cover = song?.thumbnailUrl?.let { readCover(context, it.resize(544, 544)) }
    }
    var sound by remember { mutableStateOf<StudioSound?>(null) }
    var fetched by remember { mutableFloatStateOf(0f) }
    var soundFailed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(song?.id, attempt) {
        sound = null; soundFailed = false; fetched = 0f
        val id = song?.id ?: return@LaunchedEffect
        try {
            val got = StudioSounds.load(context.applicationContext, id) { fetched = it }
            sound = got
            if (draft.from < 0f) draft = draft.copy(from = bestStart(got.loud, draft.seconds.toFloat()))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            reportException(e)
            soundFailed = true
        }
    }
    fun askForSong() {
        focus.clearFocus()
        if (session != null) sheet.show(tall = true) {
            TogetherAddSongs(
                session = session,
                onDismiss = sheet::dismiss,
                sendInChat = { draft = draft.copy(song = it.toTogetherTrack(), from = -1f) },
                startWithChat = true,
                onlyChat = true,
                chatHint = R.string.studio_pick_song_hint,
                chatAction = R.string.pick_use,
            )
        }
    }

    // Time: the song's own while it plays, a clock's otherwise.
    var paused by rememberSaveable { mutableStateOf(false) }
    var resumed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) { resumed = true; onPauseOrDispose { resumed = false } }
    var making by remember { mutableStateOf<Float?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val playing = resumed && !paused && making == null && !sheet.isVisible
    val length = draft.seconds.toFloat().let { most -> sound?.let { minOf(most, it.seconds) } ?: most }
    val from = draft.from.coerceIn(0f, ((sound?.seconds ?: 0f) - length).coerceAtLeast(0f))
    val connection by rememberUpdatedState(LocalPlayerConnection.current)
    val clip = remember { ClipPlayer(context.applicationContext) { connection } }
    DisposableEffect(clip) { onDispose { clip.release() } }
    LaunchedEffect(playing, sound, from, length) {
        val file = sound?.file
        if (!playing || file == null) return@LaunchedEffect clip.pause()
        // While the part is being chosen it changes many times a second.
        delay(160)
        clip.play(file, from, length)
    }
    var clock by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing, sound, length) {
        if (!playing) return@LaunchedEffect
        val at = clock
        val began = withFrameNanos { it }
        while (true) withFrameNanos { now -> clock = if (sound != null && clip.ready) clip.seconds.coerceIn(0f, length) else (at + (now - began) / 1e9f) % length }
    }

    // The page.
    val shown = draft.shownMedia
    val turn by remember(shown.size, length) { derivedStateOf { turnAt(clock, length, shown.size).first } }
    val current = shown.getOrNull(turn)
    fun contentOf(media: StudioMedia?) = StudioContent(
        draft.words, sign, draft.font, StudioInks.getOrNull(draft.ink), draft.scale, Offset(draft.movedX, draft.movedY),
        media?.let { photos[it.uri] }, draft.look, media?.zoom ?: 1f, media?.pan ?: Offset.Zero,
        song?.let { StudioSong(it.title, it.artists.joinToString { a -> a.name }, cover) }, Offset(draft.songX, draft.songY),
    )
    val content = contentOf(current)
    val painter = remember(draft.fx, length, draft.design, draft.shape) { FxPainter(draft.fx, length, barOf(draft.design, draft.shape)) }
    val record = remember(cover, draft.design == StudioDesign.Record) { if (draft.design == StudioDesign.Record) recordOf(cover?.asAndroidBitmap(), 400).asImageBitmap() else null }
    val live = StudioLive(
        seconds = { clock },
        move = { moveAt(draft.motion, clock, length, shown.size) },
        pose = { if (playing) draft.wordsIn.at(clock) else Pose() },
        painter = painter,
        record = record,
        video = current?.takeIf { it.video }?.let { media -> { VideoPane(media, draft.look, silent = song != null, playing = playing) } },
    )
    val shapeNow by rememberUpdatedState(draft.shape)
    val currentNow by rememberUpdatedState(current)
    val touch = remember {
        fun tall() = shapeNow.height.value
        StudioTouch(
            moveWords = { by -> draft = draft.copy(movedX = (draft.movedX + by.x).coerceIn(-150f, 150f), movedY = (draft.movedY + by.y).coerceIn(-tall() * 0.9f, tall() * 0.45f)) },
            tapWords = { tool = Tool.Words },
            moveSong = { by -> draft = draft.copy(songX = (draft.songX + by.x).coerceIn(-150f, 150f), songY = (draft.songY + by.y).coerceIn(-tall() * 0.7f, tall() * 0.7f)) },
            tapSong = { tool = Tool.Song },
            tapPhoto = { askForMedia() },
            movePhoto = { by, times ->
                val was = currentNow
                if (was != null) {
                    val zoom = (was.zoom * times).coerceIn(1f, 5f)
                    val at = keepInFrame(was.pan + by, zoom)
                    draft = draft.copy(media = draft.media.map { if (it.uri == was.uri) it.copy(zoom = zoom, panX = at.x, panY = at.y) else it })
                }
            },
        )
    }

    val room = remember { Darkroom() }
    /** The last one made: sending it somewhere else as well doesn't make it again. */
    var made by remember { mutableStateOf<Triple<StudioDraft, String, File>?>(null) }
    fun send(goal: Goal, asVideo: Boolean) {
        if (making != null) return
        focus.clearFocus()
        making = 0f
        job = scope.launch {
            try {
                if (asVideo && song != null && sound == null) throw IllegalStateException("The song is not here yet")
                val key = sign + asVideo
                val file = made?.takeIf { it.first == draft && it.second == key && it.third.exists() }?.third ?: run {
                    val wish = FilmWish(draft.design, draft.shape, contentOf(shown.firstOrNull()), shown, length, draft.motion, draft.fx, draft.wordsIn, sound?.file, from)
                    val now = draft
                    (if (asVideo) room.film(context, wish) { making = it } else room.picture(context, wish)).also { made = Triple(now, key, it) }
                }
                val along = song?.let { "♪ ${it.title} · ${it.artists.joinToString { a -> a.name }}\n${songLink(it.id)}" }
                when (goal) {
                    Goal.Save ->
                        if (keepInGallery(context, file)) Toast.makeText(context, if (asVideo) R.string.studio_saved_video else R.string.studio_saved, Toast.LENGTH_LONG).show()
                        else sendCard(context, file, null, CardPlace.Anywhere)
                    Goal.WhatsApp -> sendCard(context, file, along, CardPlace.WhatsApp)
                    Goal.Instagram -> sendCard(context, file, along, CardPlace.Instagram)
                    Goal.More -> sendCard(context, file, along, CardPlace.Anywhere)
                    Goal.InApp -> sheet.show { InAppShareSheet(inApp, navController, file, draft.words, song, onDismiss = sheet::dismiss) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportException(e)
                Toast.makeText(context, if (asVideo) R.string.studio_video_failed else R.string.card_failed, Toast.LENGTH_LONG).show()
            } finally {
                making = null
            }
        }
    }
    fun finish() {
        focus.clearFocus()
        val soundState by derivedStateOf { if (song == null || sound != null) 1 else if (soundFailed) -1 else 0 }
        sheet.show { SendSheet(draft, length, song?.title, { soundState }) { goal, asVideo -> sheet.dismiss(); send(goal, asVideo) } }
    }

    Column(Modifier.fillMaxSize().background(colors.background).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            LiquidBackButton(onClick = { navController.navigateUp() })
            Spacer(Modifier.weight(1f))
            LiquidSegmentedControl(
                StudioShape.entries.map { stringResource(it.label) }, draft.shape.ordinal,
                { draft = draft.copy(shape = StudioShape.entries[it], movedX = 0f, movedY = 0f, songX = 0f, songY = 0f) }, Modifier.width(150.dp),
            )
            Spacer(Modifier.weight(1f))
            LiquidButton(stringResource(R.string.studio_done), onClick = ::finish, tone = ButtonTone.Filled, height = 40.dp, enabled = making == null)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(top = 4.dp, bottom = 10.dp), contentAlignment = Alignment.Center) {
            val pageHeightPx = pageHeight(draft.shape)
            val fit = with(LocalDensity.current) { minOf((maxWidth - 32.dp).toPx() / PageWidthPx, maxHeight.toPx() / pageHeightPx) }
            room.Stage()
            Box {
                Page(fit, pageHeightPx, Modifier.clip(RoundedCornerShape(18.dp))) { StudioCard(draft.design, draft.shape, content, touch = touch, live = live) }
                // Over the page, not on it: none of this ends up in the picture.
                val round = if (paused) R.string.play else R.string.pause
                Box(
                    Modifier.align(Alignment.TopEnd).padding(8.dp).size(40.dp).clip(CircleShape).background(Color(0x80000000))
                        .clickable(role = Role.Button) { paused = !paused },
                    contentAlignment = Alignment.Center,
                ) { Icon(if (paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, stringResource(round), tint = Color.White, modifier = Modifier.size(22.dp)) }
                if (draft.design.takesPhoto && draft.media.isEmpty()) LiquidButton(
                    stringResource(R.string.studio_add_media), onClick = ::askForMedia, icon = Icons.Rounded.Add, height = 44.dp, modifier = Modifier.align(Alignment.Center),
                    tone = ButtonTone.Filled, containerColor = Color.White, contentColor = Color(0xFF231A1E),
                )
                making?.let { part ->
                    val percent by animateFloatAsState(part, label = "making")
                    Column(
                        Modifier.matchParentSize().clip(RoundedCornerShape(18.dp)).background(Color(0xCC000000)).clickable(remember { MutableInteractionSource() }, null) {},
                        Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator({ percent }, color = colors.accent, trackColor = Color(0x33FFFFFF), modifier = Modifier.size(64.dp))
                        Text(stringResource(R.string.studio_making, (percent * 100).toInt()), style = LiquidTypography.headline, color = Color.White)
                        LiquidButton(stringResource(R.string.cancel), onClick = { job?.cancel() }, height = 40.dp)
                    }
                }
            }
        }
        if (making != null) KeepScreenOn()
        Column(Modifier.fillMaxWidth().height(184.dp), verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
            when (tool) {
                Tool.Templates -> {
                    TopicChips(draft.topic) { draft = draft.copy(topic = it, own = false).with(designsFor(it).first()) }
                    DesignRow(draft.topic, draft.design, draft.shape, content) { draft = draft.with(it) }
                }
                Tool.Media -> {
                    MediaRow(
                        draft.media, photos, adding, onAdd = ::askForMedia,
                        onRemove = { gone -> draft = draft.copy(media = draft.media - gone) },
                        onFirst = { first -> draft = draft.copy(media = listOf(first) + (draft.media - first)) },
                    )
                    LazyRow(contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(PhotoLook.entries, key = { it.name }) { option -> ReelsChip(stringResource(option.label), selected = option == draft.look) { draft = draft.copy(look = option) } }
                    }
                    Hint(if (draft.media.size > 1) R.string.studio_media_many_hint else R.string.studio_media_hint)
                }
                Tool.Song -> if (song == null) {
                    LiquidButton(
                        stringResource(R.string.studio_add_song), onClick = ::askForSong, icon = Icons.Rounded.MusicNote, tone = ButtonTone.Filled,
                        modifier = Modifier.padding(horizontal = PageMargin).fillMaxWidth(),
                    )
                    Hint(R.string.studio_song_video_hint)
                } else SongPanel(
                    song.title, song.artists.joinToString { it.name }, cover, sound, fetched, soundFailed, from, length, draft.seconds, { clock },
                    onFrom = { draft = draft.copy(from = it) },
                    onSeconds = { next -> draft = draft.copy(seconds = next) },
                    onChange = ::askForSong, onRemove = { draft = draft.copy(song = null, from = -1f) }, onRetry = { attempt++ },
                )
                Tool.Words -> {
                    Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        LiquidSegmentedControl(
                            LineLanguage.entries.map { stringResource(it.label) }, language.ordinal,
                            { languageId = LineLanguage.entries[it].id; draft = draft.copy(own = false) }, Modifier.weight(1f),
                        )
                        LiquidButton(stringResource(R.string.studio_another), onClick = { draft = draft.copy(words = nextLine(lines, draft.words), own = false) }, icon = Icons.Rounded.Refresh, height = 36.dp)
                    }
                    Field(draft.words, { draft = draft.copy(words = it.take(240), own = true) }, R.string.studio_write, lines = 2)
                    Field(sign, { typedSign = it.take(28); savedSign = it.take(28) }, R.string.studio_sign, lines = 1)
                }
                Tool.Style -> {
                    LazyRow(contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(StudioFont.entries, key = { it.name }) { option ->
                            ReelsChip(stringResource(option.label), selected = option == (draft.font ?: draft.design.font)) { draft = draft.copy(font = option) }
                        }
                    }
                    Inks(draft.ink) { draft = draft.copy(ink = it) }
                    Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin), verticalAlignment = Alignment.CenterVertically) {
                        Text("A", style = LiquidTypography.footnote, color = colors.secondaryLabel)
                        val size = stringResource(R.string.studio_size)
                        Slider(
                            draft.scale, { draft = draft.copy(scale = it) }, valueRange = 0.6f..1.7f,
                            colors = SliderDefaults.colors(thumbColor = colors.accent, activeTrackColor = colors.accent, inactiveTrackColor = colors.tertiaryBackground),
                            modifier = Modifier.weight(1f).height(36.dp).padding(horizontal = 12.dp).semantics { contentDescription = size },
                        )
                        Text("A", style = LiquidTypography.title2, color = colors.secondaryLabel)
                    }
                }
                Tool.Effects -> {
                    Choices(R.string.studio_fx_title, StudioFx.entries, draft.fx, { it.label }) { draft = draft.copy(fx = it) }
                    Choices(R.string.studio_motion_title, StudioMotion.entries, draft.motion, { it.label }) { draft = draft.copy(motion = it) }
                    Choices(R.string.studio_words_title, WordsIn.entries, draft.wordsIn, { it.label }) { draft = draft.copy(wordsIn = it) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp).padding(top = 6.dp, bottom = 6.dp)) {
            for (each in Tool.entries) {
                val on = each == tool
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Tab) { focus.clearFocus(); tool = each }
                        .semantics { selected = on }.padding(vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(each.icon, null, tint = if (on) colors.accent else colors.secondaryLabel, modifier = Modifier.size(24.dp))
                    Text(stringResource(each.label), style = LiquidTypography.caption1, color = if (on) colors.label else colors.secondaryLabel, maxLines = 1, modifier = Modifier.padding(top = 3.dp))
                }
            }
        }
    }
}

@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
private fun Hint(@StringRes text: Int) =
    Text(stringResource(text), style = LiquidTypography.footnote, color = Liquid.colors.secondaryLabel, maxLines = 2, modifier = Modifier.padding(horizontal = PageMargin))

@Composable
private fun <T : Enum<T>> Choices(@StringRes title: Int, all: List<T>, selected: T, label: (T) -> Int, onPick: (T) -> Unit) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (selected.ordinal - 1).coerceAtLeast(0))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(title), style = LiquidTypography.footnote, color = Liquid.colors.secondaryLabel, maxLines = 1, modifier = Modifier.padding(start = PageMargin).width(62.dp))
        LazyRow(state = state, contentPadding = PaddingValues(end = PageMargin), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(all, key = { it.name }) { option -> ReelsChip(stringResource(label(option)), selected = option == selected) { onPick(option) } }
        }
    }
}

/** The photos and videos on the page, in the order they are shown. A tap puts one first. */
@Composable
private fun MediaRow(media: List<StudioMedia>, photos: Map<String, ImageBitmap>, adding: Boolean, onAdd: () -> Unit, onRemove: (StudioMedia) -> Unit, onFirst: (StudioMedia) -> Unit) {
    val colors = Liquid.colors
    val shape = RoundedCornerShape(12.dp)
    LazyRow(contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (media.size < MostMedia) item(key = "add") {
            Box(Modifier.size(64.dp, 80.dp).clip(shape).background(colors.tertiaryBackground).clickable(enabled = !adding, role = Role.Button, onClick = onAdd), contentAlignment = Alignment.Center) {
                if (adding) ActivityIndicator() else Icon(Icons.Rounded.Add, stringResource(R.string.studio_add_media), tint = colors.label, modifier = Modifier.size(28.dp))
            }
        }
        items(media, key = { it.uri }) { one ->
            Box(Modifier.animateItem().size(64.dp, 80.dp).clip(shape).background(colors.tertiaryBackground).clickable(role = Role.Button) { onFirst(one) }) {
                photos[one.uri]?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                if (one.video) Icon(Icons.Rounded.Videocam, null, tint = Color.White, modifier = Modifier.align(Alignment.BottomStart).padding(5.dp).size(18.dp))
                Box(Modifier.align(Alignment.TopEnd).size(30.dp).clickable(role = Role.Button) { onRemove(one) }.padding(5.dp).background(Color(0xB3000000), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.studio_remove_media), tint = Color.White, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

/** The song, how long the video is, and the part of the song that plays. */
@Composable
private fun SongPanel(
    title: String, artist: String, cover: ImageBitmap?, sound: StudioSound?, fetched: Float, failed: Boolean, from: Float, length: Float, seconds: Int, clock: () -> Float,
    onFrom: (Float) -> Unit, onSeconds: (Int) -> Unit, onChange: () -> Unit, onRemove: () -> Unit, onRetry: () -> Unit,
) {
    val colors = Liquid.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = stringResource(R.string.studio_other_song), onClick = onChange), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(9.dp)).background(colors.tertiaryBackground)) { if (cover != null) Image(cover, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            Column(Modifier.padding(horizontal = 10.dp)) {
                Text(title, style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(artist, style = LiquidTypography.footnote, color = colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        LiquidButton(stringResource(R.string.studio_change), onClick = onChange, height = 36.dp)
        Icon(Icons.Rounded.Close, stringResource(R.string.studio_remove_song), tint = colors.secondaryLabel, modifier = Modifier.padding(start = 6.dp).size(36.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onRemove).padding(8.dp))
    }
    when {
        failed -> Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.studio_song_failed), style = LiquidTypography.subheadline, color = colors.secondaryLabel, modifier = Modifier.weight(1f).padding(end = 10.dp))
            LiquidButton(stringResource(R.string.retry), onClick = onRetry, height = 36.dp)
        }
        sound == null -> Column(Modifier.fillMaxWidth().padding(horizontal = PageMargin).height(56.dp), Arrangement.Center) {
            Text(stringResource(R.string.studio_song_loading), style = LiquidTypography.footnote, color = colors.secondaryLabel, modifier = Modifier.padding(bottom = 8.dp))
            LinearProgressIndicator({ fetched }, color = colors.accent, trackColor = colors.tertiaryBackground, modifier = Modifier.fillMaxWidth())
        }
        else -> PartPicker(sound, from, length, clock, onFrom)
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (each in StudioLengths) ReelsChip(stringResource(R.string.studio_seconds, each), selected = each == seconds) { onSeconds(each) }
    }
}

/** The song as a strip that is pulled under a window; what is in the window plays. */
@Composable
private fun PartPicker(sound: StudioSound, from: Float, length: Float, clock: () -> Float, onFrom: (Float) -> Unit) {
    val colors = Liquid.colors
    val start by rememberUpdatedState(from)
    val most = (sound.seconds - length).coerceAtLeast(0f)
    val name = stringResource(R.string.studio_part)
    Canvas(
        Modifier.fillMaxWidth().height(56.dp)
            .semantics {
                contentDescription = name
                stateDescription = clockTime(start)
                progressBarRangeInfo = ProgressBarRangeInfo(start, 0f..most.coerceAtLeast(0.01f))
                setProgress { onFrom(it.coerceIn(0f, most)); true }
            }
            .pointerInput(sound, length) {
                var at = 0f
                detectHorizontalDragGestures(onDragStart = { at = start }) { change, by ->
                    change.consume()
                    at = (at - by / (size.width * WindowPart) * length).coerceIn(0f, most)
                    onFrom(at)
                }
            },
    ) {
        val window = size.width * WindowPart
        val left = (size.width - window) / 2
        val perSecond = window / length
        val gap = 5.dp.toPx()
        val secondsPerBar = gap / perSecond
        val now = clock()
        val middle = size.height / 2
        drawRoundRect(colors.tertiaryBackground, Offset(left, 0f), Size(window, size.height), CornerRadius(12.dp.toPx()))
        // Bars stand at fixed places in the song, so they glide with it.
        var bar = ((start - left / perSecond) / secondsPerBar).toInt().coerceAtLeast(0)
        while (true) {
            val second = bar * secondsPerBar
            val x = left + (second - start) * perSecond
            if (x > size.width || second >= sound.seconds) break
            val loud = sound.loud[(second / LoudStep).toInt().coerceIn(sound.loud.indices)]
            val high = (size.height * 0.78f * loud * loud).coerceAtLeast(4.dp.toPx())
            val inside = second in start..(start + length)
            val color = if (!inside) colors.tertiaryLabel else if (second - start <= now) colors.accent else Color.White
            drawLine(color, Offset(x + gap / 2, middle - high / 2), Offset(x + gap / 2, middle + high / 2), 3.dp.toPx(), StrokeCap.Round)
            bar++
        }
        drawRoundRect(colors.accent, Offset(left, 0f), Size(window, size.height), CornerRadius(12.dp.toPx()), style = Stroke(2.dp.toPx()))
    }
}

private const val WindowPart = 0.62f
private fun clockTime(seconds: Float) = "%d:%02d".format(seconds.toInt() / 60, seconds.toInt() % 60)

/** Video or picture, and where to. [soundState] is 1 when the song is ready, 0 while it comes and -1 when it couldn't. */
@Composable
private fun ColumnScope.SendSheet(draft: StudioDraft, length: Float, song: String?, soundState: () -> Int, onSend: (Goal, Boolean) -> Unit) {
    val colors = Liquid.colors
    var asVideo by remember { mutableStateOf(draft.wantsVideo) }
    val waiting = asVideo && soundState() != 1
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 24.dp)) {
        Text(stringResource(R.string.studio_send_title), style = LiquidTypography.title3, color = colors.label)
        LiquidSegmentedControl(
            listOf(stringResource(R.string.studio_as_video), stringResource(R.string.studio_as_picture)), if (asVideo) 0 else 1, { asVideo = it == 0 },
            Modifier.fillMaxWidth().padding(top = 14.dp),
        )
        Text(
            when {
                !asVideo -> stringResource(if (song != null) R.string.studio_picture_with_song else R.string.studio_picture_note)
                waiting -> stringResource(if (soundState() == 0) R.string.studio_song_loading else R.string.studio_song_failed)
                song != null -> stringResource(R.string.studio_video_with_song, length.toInt(), song)
                draft.shownMedia.any { it.video } -> stringResource(R.string.studio_video_own_sound, length.toInt())
                else -> stringResource(R.string.studio_video_silent, length.toInt())
            },
            style = LiquidTypography.footnote, color = colors.secondaryLabel, modifier = Modifier.padding(top = 10.dp),
        )
        Row(Modifier.fillMaxWidth().padding(top = 20.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            // Videos can't go into a conversation here: its server keeps pictures only.
            for (goal in Goal.entries) if (goal != Goal.InApp || !asVideo) Column(
                Modifier.clip(RoundedCornerShape(14.dp)).clickable(enabled = !waiting, role = Role.Button) { onSend(goal, asVideo) }.graphicsLayer { alpha = if (waiting) 0.4f else 1f }.padding(4.dp).width(62.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(56.dp).background(goal.color, CircleShape), contentAlignment = Alignment.Center) { Icon(goal.icon, null, tint = Color.White, modifier = Modifier.size(25.dp)) }
                Text(stringResource(goal.label), style = LiquidTypography.caption1, color = colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
            }
        }
    }
}

/** A page made small enough for a list, with nothing in it to touch. */
@Composable
internal fun StudioThumb(design: StudioDesign, shape: StudioShape, content: StudioContent, height: Dp, modifier: Modifier = Modifier) {
    val pageHeightPx = pageHeight(shape)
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
                StudioThumb(option, shape, StudioContent(content.words, photo = content.photo, look = content.look, song = content.song), 92.dp, Modifier.clip(RoundedCornerShape(9.dp)))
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

/** Into Pictures/Sanayu, or Movies/Sanayu for a video. False where that needs a permission this isn't worth asking for. */
private suspend fun keepInGallery(context: Context, file: File): Boolean = withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext false
    val resolver = context.contentResolver
    val video = file.extension == "mp4"
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
        put(MediaStore.MediaColumns.MIME_TYPE, if (video) "video/mp4" else "image/jpeg")
        put(MediaStore.MediaColumns.RELATIVE_PATH, "${if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES}/Sanayu")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = resolver.insert(if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
    try {
        checkNotNull(resolver.openOutputStream(uri)).use { out -> file.inputStream().use { it.copyTo(out) } }
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        true
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    }
}
