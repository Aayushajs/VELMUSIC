package com.sanayu.music.partner

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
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
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.sanayu.music.LocalPlayerConnection
import com.sanayu.music.R
import com.sanayu.music.constants.ListenTogetherUsernameKey
import com.sanayu.music.ui.liquid.ArtworkTones
import com.sanayu.music.ui.liquid.ButtonTone
import com.sanayu.music.ui.liquid.GlassIconButton
import com.sanayu.music.ui.liquid.LiquidAlert
import com.sanayu.music.ui.liquid.LiquidBackButton
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidPullDownMenu
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.LocalLiquidBackdrop
import com.sanayu.music.ui.liquid.LocalLiquidColors
import com.sanayu.music.ui.liquid.MenuAction
import com.sanayu.music.ui.liquid.MenuDivider
import com.sanayu.music.ui.liquid.MenuEntry
import com.sanayu.music.ui.liquid.MenuHeader
import com.sanayu.music.ui.liquid.customize.CustomizeLook
import com.sanayu.music.ui.liquid.liquidDarkColors
import com.sanayu.music.ui.liquid.rememberArtworkTones
import com.sanayu.music.ui.liquid.together.CodeCells
import com.sanayu.music.ui.liquid.together.LocalTogether
import com.sanayu.music.ui.liquid.together.spacedCode
import com.sanayu.music.ui.utils.resize
import com.sanayu.music.utils.rememberPreference
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject

@HiltViewModel
class PartnerViewModel @Inject constructor(
    private val repository: PartnerRepository,
    private val notifications: PartnerNotifications,
    val chat: PartnerChat,
    val room: CoupleRoom,
) : ViewModel() {
    /** Null until the stored link has been read. */
    val partner = repository.partner.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val busy = MutableStateFlow(false)
    val result = MutableStateFlow(PartnerResult.Ok)

    fun create(name: String) = run { repository.create(name) }
    fun join(code: String, name: String) = run { repository.join(code, name) }
    fun unlink() = run { repository.unlink() }
    fun setShareListening(on: Boolean) { viewModelScope.launch { repository.setShareListening(on) } }
    fun setDailyNotes(on: Boolean) { viewModelScope.launch { repository.setDailyNotes(on) } }
    fun setTogether(on: Boolean) { viewModelScope.launch { repository.setTogether(on); if (on) room.enter() } }
    fun setAlerts(on: Boolean) { viewModelScope.launch { repository.setAlerts(on) } }
    fun setWeather(season: Season?, off: Boolean = false) { viewModelScope.launch { repository.setWeather(season, off) } }
    val sendingPhoto = MutableStateFlow(false)
    val photoFailed = MutableStateFlow(false)

    fun sendPhoto(context: Context, uri: Uri) {
        if (!sendingPhoto.compareAndSet(expect = false, update = true)) return
        photoFailed.value = false
        viewModelScope.launch {
            try {
                val id = shrinkPhoto(context.applicationContext, uri)?.let { repository.savePhoto(it) }
                if (id != null) chat.sendPhoto(id, "") else photoFailed.value = true
            } finally {
                sendingPhoto.value = false
            }
        }
    }

    internal fun sendVoice(recording: Recording) {
        sendingPhoto.value = true
        photoFailed.value = false
        viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { recording.file.readBytes() }
                val id = repository.saveVoice(bytes)
                if (id != null) chat.sendVoice(id, recording.lengthMs) else photoFailed.value = true
            } finally {
                recording.file.delete()
                sendingPhoto.value = false
            }
        }
    }

    suspend fun voiceFile(id: Long) = repository.voiceFile(id)
    suspend fun photoSource() = repository.photoSource()
    suspend fun album() = repository.album()
    fun clearNotification() = notifications.clearMessages()
    suspend fun refresh() = repository.refresh()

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
 * The couple's own place: two birds on a wire under weather that follows the song, and their
 * conversation below. Always dark, like Now Playing, because the song's colour is the page.
 */
@Composable
fun PartnerScreen(navController: NavController, viewModel: PartnerViewModel = hiltViewModel()) {
    val partner = viewModel.partner.collectAsState().value
    val connection = LocalPlayerConnection.current
    val song = connection?.mediaMetadata?.collectAsState()?.value
    val playing = connection?.isPlaying?.collectAsState()?.value == true
    val month = remember { LocalDate.now().monthValue }
    val season = when {
        partner?.weather == false -> null
        else -> partner?.season ?: seasonFor(song?.title.takeIf { playing }, month)
    }
    val tones = rememberArtworkTones(song?.thumbnailUrl?.resize(120, 120), (season ?: Season.Fireflies).tones())
    val time = rememberSceneTime(moving = CustomizeLook.animations)

    // Notifications are the point of linking, so this is where they are asked for.
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(partner?.joined) {
        if (partner?.joined == true && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    CompositionLocalProvider(LocalLiquidColors provides liquidDarkColors(), LocalLiquidBackdrop provides null) {
        Box(Modifier.fillMaxSize()) {
            SkyScene(season, tones, time, Modifier.fillMaxSize())
            Column(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars).only(WindowInsetsSides.Bottom))
                    .statusBarsPadding(),
            ) {
                when {
                    partner == null -> Unit
                    partner.joined -> PartnerRoom(partner, viewModel, season, playing, time, tones, connection, navController)
                    else -> LinkPhones(partner, viewModel, season, playing, time)
                }
            }
            // Over the birds' sky rather than above it.
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                LiquidBackButton(onClick = { navController.navigateUp() })
                if (partner?.linked == true) PartnerMenu(partner, viewModel, navController)
            }
        }
    }
}

@Composable
private fun PartnerMenu(partner: Partner, viewModel: PartnerViewModel, navController: NavController) {
    var open by remember { mutableStateOf(false) }
    var confirmUnlink by remember { mutableStateOf(false) }
    val name = partner.name.orEmpty()
    var choosing by remember { mutableStateOf<String?>(null) }
    choosing?.let { key ->
        ChooseDay(
            current = if (key == "since") partner.since else partner.meet,
            onChosen = { viewModel.chat.setDate(key, it?.toString()) },
            onDismiss = { choosing = null },
        )
    }

    var naming by remember { mutableStateOf(false) }
    if (naming) NameRoom(partner, viewModel) { naming = false }

    if (confirmUnlink) {
        LiquidAlert(
            title = stringResource(R.string.partner_unlink_confirm, name),
            message = stringResource(R.string.partner_unlink_message),
            confirmLabel = stringResource(R.string.partner_unlink),
            destructive = true,
            onConfirm = { confirmUnlink = false; viewModel.unlink() },
            onDismiss = { confirmUnlink = false },
        )
    }
    val entries = buildList<MenuEntry> {
        if (partner.joined) {
            add(MenuAction(stringResource(R.string.partner_album)) { open = false; navController.navigate("partner/photos") })
            add(MenuAction(stringResource(R.string.room_name)) { open = false; naming = true })
            add(MenuAction(stringResource(R.string.dates_since)) { open = false; choosing = "since" })
            add(MenuAction(stringResource(R.string.dates_meet)) { open = false; choosing = "meet" })
            add(MenuDivider)
        }
        add(MenuHeader(stringResource(R.string.partner_weather)))
        add(MenuAction(stringResource(R.string.season_auto), checked = partner.weather && partner.season == null) { open = false; viewModel.setWeather(null) })
        Season.entries.forEach { season ->
            add(MenuAction(stringResource(season.label), checked = partner.weather && partner.season == season) { open = false; viewModel.setWeather(season) })
        }
        add(MenuAction(stringResource(R.string.season_off), checked = !partner.weather) { open = false; viewModel.setWeather(null, off = true) })
        if (partner.joined) {
            add(MenuDivider)
            add(MenuAction(stringResource(R.string.partner_always_together), checked = partner.together) { open = false; viewModel.setTogether(!partner.together) })
            add(MenuAction(stringResource(R.string.partner_share_listening, name), checked = partner.shareListening) { open = false; viewModel.setShareListening(!partner.shareListening) })
            if (PartnerPush.CAN_RECEIVE) {
                add(MenuAction(stringResource(R.string.partner_alerts, name), checked = partner.alerts) { open = false; viewModel.setAlerts(!partner.alerts) })
            }
            add(MenuAction(stringResource(R.string.daily_notes), checked = partner.dailyNotes) { open = false; viewModel.setDailyNotes(!partner.dailyNotes) })
            add(MenuDivider)
            add(MenuAction(stringResource(R.string.partner_unlink), destructive = true) { open = false; confirmUnlink = true })
        }
    }
    Box {
        GlassIconButton(icon = Icons.Rounded.MoreHoriz, onClick = { open = true }, contentDescription = stringResource(R.string.more_options))
        LiquidPullDownMenu(expanded = open, onDismiss = { open = false }, entries = entries)
    }
}

/** What the two call their room, on both phones. Left empty, it goes by their names again. */
@Composable
internal fun NameRoom(partner: Partner, viewModel: PartnerViewModel, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(partner.room.orEmpty()) }
    LiquidAlert(
        title = stringResource(R.string.room_name_title),
        message = stringResource(R.string.room_name_message, partner.name.orEmpty()),
        confirmLabel = stringResource(R.string.save),
        onConfirm = { viewModel.chat.nameRoom(name.trim().ifEmpty { null }) },
        onDismiss = onDismiss,
    ) {
        BasicTextField(
            value = name,
            onValueChange = { name = it.take(30) },
            singleLine = true,
            textStyle = LiquidTypography.body.copy(color = Color.White, textAlign = TextAlign.Center),
            cursorBrush = SolidColor(Cream),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            decorationBox = { inner ->
                Box(Modifier.fillMaxWidth().padding(top = 16.dp).height(50.dp).background(Color.White.copy(alpha = 0.12f), RoundedCornerShape(25.dp)).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                    if (name.isEmpty()) Text(stringResource(R.string.room_name_hint), style = LiquidTypography.body, color = Color.White.copy(alpha = 0.5f))
                    inner()
                }
            },
        )
    }
}

/** Before the other phone is linked: one bird, and room for another. */
@Composable
private fun LinkPhones(partner: Partner, viewModel: PartnerViewModel, season: Season?, playing: Boolean, time: State<Float>) {
    val busy by viewModel.busy.collectAsState()
    val result by viewModel.result.collectAsState()
    val session = LocalTogether.current
    val context = LocalContext.current
    val (savedName) = rememberPreference(ListenTogetherUsernameKey, "")
    var name by rememberSaveable(savedName) { mutableStateOf(savedName) }
    var joining by rememberSaveable { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }

    fun named(then: (String) -> Unit) {
        val mine = name.trim()
        session?.rename(mine)
        then(mine)
    }

    // While the code is out, watch for the partner using it.
    LaunchedEffect(partner.linked) {
        while (partner.linked) {
            viewModel.refresh()
            delay(4_000)
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BirdsOnWire(Bird(MyBird, Color.White, awake = true), null, season, playing, time, Modifier.fillMaxWidth().height(220.dp))
        Text(
            stringResource(R.string.partner_missing_title),
            style = LiquidTypography.title1,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(R.string.partner_missing_body),
            style = LiquidTypography.callout,
            color = Color.White.copy(alpha = 0.78f),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 10.dp, bottom = 24.dp),
        )
        if (result != PartnerResult.Ok) {
            Text(
                stringResource(
                    when (result) {
                        PartnerResult.BadCode -> R.string.partner_bad_code
                        PartnerResult.AlreadyPaired -> R.string.partner_taken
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
            Text(spacedCode(shown), fontSize = 44.sp, style = LiquidTypography.largeTitle, color = Color.White)
            Text(
                stringResource(R.string.partner_waiting),
                style = LiquidTypography.subheadline,
                color = Color.White.copy(alpha = 0.78f),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 10.dp, bottom = 22.dp),
            )
            LiquidButton(
                text = stringResource(R.string.partner_send_code),
                tone = ButtonTone.Filled,
                containerColor = Cream,
                contentColor = CreamInk,
                height = 54.dp,
                onClick = {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, context.getString(R.string.partner_share_message, shown))
                    context.startActivity(Intent.createChooser(send, null))
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            LiquidButton(
                text = stringResource(R.string.partner_cancel_code),
                enabled = !busy,
                contentColor = Color.White,
                containerColor = Color.White.copy(alpha = 0.14f),
                height = 54.dp,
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
                        if (name.isEmpty()) Text(stringResource(R.string.partner_your_name), style = LiquidTypography.body, color = Color.White.copy(alpha = 0.6f))
                        inner()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            if (joining) {
                CodeCells(
                    code = code,
                    onCode = { code = it },
                    error = result == PartnerResult.BadCode,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                )
            }
            LiquidButton(
                text = stringResource(if (joining) R.string.partner_link else R.string.partner_create),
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
