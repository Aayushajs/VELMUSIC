package com.sanayu.music.partner

import android.Manifest
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.sanayu.music.LocalPlayerConnection
import com.sanayu.music.R
import com.sanayu.music.constants.ListenTogetherUsernameKey
import com.sanayu.music.together.ChatMemory
import com.sanayu.music.together.TogetherServer
import com.sanayu.music.ui.liquid.ButtonTone
import com.sanayu.music.ui.liquid.LiquidBackButton
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.LocalLiquidBackdrop
import com.sanayu.music.ui.liquid.LocalLiquidColors
import com.sanayu.music.ui.liquid.chat.RoomTheme
import com.sanayu.music.ui.liquid.customize.CustomizeLook
import com.sanayu.music.ui.liquid.liquidDarkColors
import com.sanayu.music.ui.liquid.rememberArtworkTones
import com.sanayu.music.ui.liquid.together.CodeCard
import com.sanayu.music.ui.liquid.together.CodeCells
import com.sanayu.music.ui.liquid.together.LocalTogether
import com.sanayu.music.ui.liquid.together.NEW_PARTNER
import com.sanayu.music.ui.liquid.together.pasted
import com.sanayu.music.ui.liquid.together.spacedCode
import com.sanayu.music.ui.utils.resize
import com.sanayu.music.utils.rememberPreference
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject

/** One link, or a new one being made: which it is comes with the page's address and survives the app being closed. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PartnerViewModel @Inject constructor(
    private val handle: SavedStateHandle,
    private val repository: PartnerRepository,
    private val notifications: PartnerNotifications,
    private val memory: ChatMemory,
    val chat: PartnerChat,
    val room: CoupleRoom,
) : ViewModel() {
    /** Null shows whoever was open last. */
    private val chosen = handle.getStateFlow<String?>("id", null)

    /** Null until the stored link has been read. */
    val partner = chosen.flatMapLatest { id ->
        when (id) {
            null -> repository.partner
            NEW_PARTNER -> flowOf(Partner())
            else -> repository.partners.map { all -> all.firstOrNull { it.id == id } ?: Partner() }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val busy = MutableStateFlow(false)
    val result = MutableStateFlow(PartnerResult.Ok)

    private inline fun withPair(crossinline block: suspend (String) -> Unit) {
        val id = partner.value?.id?.takeIf { it.isNotEmpty() } ?: return
        viewModelScope.launch { block(id) }
    }

    fun create(name: String) = run { repository.create(name).also(::linked) }
    fun join(code: String, name: String) = run { repository.join(code, name).also(::linked) }
    private fun linked(result: PartnerResult) {
        if (result == PartnerResult.Ok) repository.lastLinked?.let { handle["id"] = it }
    }

    fun unlink() {
        val id = partner.value?.id?.takeIf { it.isNotEmpty() } ?: return
        run { repository.unlink(id) }
    }

    fun opened(id: String) { viewModelScope.launch { repository.opened(id) } }
    fun setShareListening(on: Boolean) = withPair { repository.setShareListening(it, on) }
    fun setDailyNotes(on: Boolean) = withPair { repository.setDailyNotes(it, on) }
    fun setAlerts(on: Boolean) = withPair { repository.setAlerts(it, on) }
    val sending = MutableStateFlow(false)
    /** Counts what couldn't be sent, so each is told once. */
    val failures = MutableStateFlow(0)

    /** [sticker] for one put in by the keyboard: it keeps its see-through edges and any movement. */
    fun sendPhoto(context: Context, uri: Uri, sticker: Boolean = false) = send { pair ->
        val app = context.applicationContext
        val bytes = if (sticker) readSticker(app, uri) else shrinkPhoto(app, uri)
        bytes?.let { repository.savePhoto(pair, it) }?.also { chat.sendPhoto(pair, it, sticker) } != null
    }

    internal fun sendVoice(recording: Recording) = send { pair ->
        try {
            val bytes = withContext(Dispatchers.IO) { recording.file.readBytes() }
            repository.saveVoice(pair, bytes)?.also { chat.sendVoice(pair, it, recording.lengthMs) } != null
        } finally {
            recording.file.delete()
        }
    }

    private fun send(block: suspend (String) -> Boolean) = withPair { pair ->
        sending.value = true
        try {
            if (!block(pair)) failures.value++
        } finally {
            sending.value = false
        }
    }

    fun hidden(pair: String) = memory.hidden(pair)
    suspend fun voiceFile(id: Long) = partner.value?.id?.let { repository.voiceFile(it, id) }
    suspend fun photoSource(pair: String) = repository.photoSource(pair)
    suspend fun album(pair: String) = repository.album(pair)
    suspend fun pairRoom(pair: String) = repository.room(pair)
    suspend fun markRead(pair: String) = repository.markRead(pair)
    fun clearNotification(pair: String) = notifications.clear(pair)
    suspend fun refresh(pair: String) = repository.refresh(pair)

    private fun run(block: suspend () -> PartnerResult) {
        if (!busy.compareAndSet(expect = false, update = true)) return
        result.value = PartnerResult.Ok
        viewModelScope.launch {
            try {
                result.value = block()
            } finally {
                busy.value = false
            }
        }
    }
}

/**
 * Two people's own place: their birds on a wire under weather that follows the song, and their conversation
 * below. Always dark, like Now Playing, because the song's colour, or the one they chose, is the page.
 */
@Composable
fun PartnerScreen(navController: NavController, code: String? = null, listen: Boolean = false, viewModel: PartnerViewModel = hiltViewModel()) {
    val partner = viewModel.partner.collectAsState().value
    val connection = LocalPlayerConnection.current
    val song = connection?.mediaMetadata?.collectAsState()?.value
    val playing = connection?.isPlaying?.collectAsState()?.value == true
    val month = remember { LocalDate.now().monthValue }
    val season = when {
        partner?.weather == false -> null
        else -> partner?.season ?: seasonFor(song?.title.takeIf { playing }, month)
    }
    val songTones = rememberArtworkTones(song?.thumbnailUrl?.resize(120, 120), (season ?: Season.Fireflies).tones())
    val tones = RoomTheme.of(partner?.theme)?.tones ?: songTones
    val time = rememberSceneTime(moving = CustomizeLook.animations)

    // Notifications are the point of linking, so this is where they are asked for.
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(partner?.joined) {
        if (partner?.joined == true && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    // Unlinked, here or on the other phone: there is no page to show any more.
    var hadLink by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(partner?.linked) {
        if (partner?.linked == true) hadLink = true
        else if (partner != null && hadLink) navController.popBackStack()
    }

    CompositionLocalProvider(LocalLiquidColors provides liquidDarkColors(), LocalLiquidBackdrop provides null) {
        Box(Modifier.fillMaxSize()) {
            SkyScene(season, tones, time, Modifier.fillMaxSize())
            when {
                partner == null -> Unit
                partner.joined -> Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    PartnerRoom(partner, viewModel, season, playing, time, tones, listen, connection, navController)
                }
                else -> {
                    LinkPhones(partner, viewModel, season, playing, time, code)
                    Row(Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp)) { LiquidBackButton(onClick = { navController.popBackStack() }) }
                }
            }
        }
    }
}

/** Before the other phone is linked: one bird, and room for another. */
@Composable
private fun LinkPhones(partner: Partner, viewModel: PartnerViewModel, season: Season?, playing: Boolean, time: State<Float>, given: String?) {
    val busy by viewModel.busy.collectAsState()
    val result by viewModel.result.collectAsState()
    val session = LocalTogether.current
    val context = LocalContext.current
    val (savedName) = rememberPreference(ListenTogetherUsernameKey, "")
    var name by rememberSaveable(savedName) { mutableStateOf(savedName) }
    var joining by rememberSaveable { mutableStateOf(given != null) }
    var code by rememberSaveable { mutableStateOf(given.orEmpty()) }
    var nothingToPaste by remember { mutableStateOf(false) }

    fun named(then: (String) -> Unit) {
        val mine = name.trim()
        session?.rename(mine)
        then(mine)
    }

    // While the code is out, watch for the partner using it.
    LaunchedEffect(partner.id) {
        while (partner.linked) {
            viewModel.refresh(partner.id)
            delay(4_000)
        }
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().imePadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BirdsOnWire(Bird(MyBird, Color.White, awake = true), null, season, playing, time, Modifier.fillMaxWidth().height(200.dp))
        Text(
            stringResource(R.string.partner_missing_title),
            style = LiquidTypography.title1,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(R.string.partner_missing_body),
            style = LiquidTypography.callout,
            color = Color.White.copy(alpha = 0.82f),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 10.dp, bottom = 24.dp),
        )
        if (result != PartnerResult.Ok || nothingToPaste) {
            Text(
                stringResource(
                    when {
                        nothingToPaste -> R.string.rooms_paste_nothing
                        result == PartnerResult.BadCode -> R.string.partner_bad_code
                        result == PartnerResult.AlreadyPaired -> R.string.partner_taken
                        else -> R.string.partner_unreachable
                    }
                ),
                style = LiquidTypography.subheadline,
                color = Color(0xFFFFB4A8),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(bottom = 14.dp),
            )
        }

        if (partner.linked) {
            val shown = partner.code.orEmpty()
            val link = remember(shown) { TogetherServer.base(context)?.let { TogetherServer.partnerUrl(it, shown) }.orEmpty() }
            CodeCard(shown, link, stringResource(R.string.partner_share_message, spacedCode(shown), link), Color.White, Color.White.copy(alpha = 0.14f))
            Text(
                stringResource(R.string.partner_waiting),
                style = LiquidTypography.subheadline,
                color = Color.White.copy(alpha = 0.82f),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 16.dp, bottom = 18.dp),
            )
            LiquidButton(
                text = stringResource(R.string.partner_cancel_code),
                enabled = !busy,
                contentColor = Color.White,
                containerColor = Color.White.copy(alpha = 0.14f),
                height = 50.dp,
                onClick = viewModel::unlink,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            BasicTextField(
                value = name,
                onValueChange = { name = it.take(24) },
                singleLine = true,
                textStyle = LiquidTypography.body.copy(color = Color.White, textAlign = TextAlign.Center),
                cursorBrush = SolidColor(Cream),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                decorationBox = { inner ->
                    Box(
                        Modifier.fillMaxWidth().height(54.dp).background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(27.dp)).padding(horizontal = 20.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (name.isEmpty()) Text(stringResource(R.string.partner_your_name), style = LiquidTypography.body, color = Color.White.copy(alpha = 0.7f))
                        inner()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            if (joining) {
                CodeCells(
                    code = code,
                    onCode = { code = it; nothingToPaste = false },
                    error = result == PartnerResult.BadCode,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                )
                LiquidButton(
                    text = stringResource(R.string.together_paste),
                    icon = Icons.Rounded.ContentPaste,
                    contentColor = Color.White,
                    containerColor = Color.White.copy(alpha = 0.14f),
                    height = 44.dp,
                    onClick = { pasted(context).let { if (it != null) code = it; nothingToPaste = it == null } },
                )
                Spacer(Modifier.height(14.dp))
            }
            LiquidButton(
                text = stringResource(if (busy) R.string.partner_connecting else if (joining) R.string.partner_link else R.string.partner_create),
                tone = ButtonTone.Filled,
                containerColor = Cream,
                contentColor = CreamInk,
                enabled = !busy && name.isNotBlank() && (!joining || code.length == 6),
                height = 54.dp,
                onClick = { named { if (joining) viewModel.join(code, it) else viewModel.create(it) } },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            LiquidButton(
                text = stringResource(if (joining) R.string.partner_create else R.string.partner_have_code),
                contentColor = Color.White,
                containerColor = Color.White.copy(alpha = 0.14f),
                height = 54.dp,
                onClick = { joining = !joining },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(28.dp))
    }
}

/** The page's paper: warm, so it sits under any song's colour, with ink dark enough to read on it. */
internal val Cream = Color(0xFFFFF0E2)
internal val CreamInk = Color(0xFF3B2230)
