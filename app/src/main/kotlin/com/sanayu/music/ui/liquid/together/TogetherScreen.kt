package com.sanayu.music.ui.liquid.together

import android.content.ClipboardManager
import android.content.Context
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.sanayu.music.R
import com.sanayu.music.partner.Partner
import com.sanayu.music.partner.PartnerRepository
import com.sanayu.music.together.SavedRoom
import com.sanayu.music.together.TogetherPreview
import com.sanayu.music.together.TogetherRooms
import com.sanayu.music.together.TogetherSession
import com.sanayu.music.together.title
import com.sanayu.music.ui.component.LocalMenuState
import com.sanayu.music.ui.liquid.ActivityIndicator
import com.sanayu.music.ui.liquid.Artwork
import com.sanayu.music.ui.liquid.ButtonTone
import com.sanayu.music.ui.liquid.GlassIconButton
import com.sanayu.music.ui.liquid.LargeTitlePage
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidAlert
import com.sanayu.music.ui.liquid.LiquidBackButton
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.ui.liquid.rememberRowHighlight
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import java.util.Date
import javax.inject.Inject

@HiltViewModel
class RoomsViewModel @Inject constructor(rooms: TogetherRooms, partners: PartnerRepository) : ViewModel() {
    /** Null until they have been read. */
    val rooms = rooms.rooms.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val partners = partners.partners.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

/**
 * Everyone this person listens and talks with: the people their phone is linked to and their rooms with
 * friends, each its own conversation with its own music. New ones start here too.
 */
@Composable
fun TogetherScreen(navController: NavController, showBack: Boolean, viewModel: RoomsViewModel = hiltViewModel()) {
    val session = LocalTogether.current ?: return
    val state by session.state.collectAsState()
    val rooms = viewModel.rooms.collectAsState().value
    val partners = viewModel.partners.collectAsState().value
    val colors = Liquid.colors
    val context = LocalContext.current
    val sheet = LocalMenuState.current
    var starting by rememberSaveable { mutableStateOf(false) }
    var alertShownFor by rememberSaveable { mutableLongStateOf(0L) }

    // The new room has no code, and so no page, until the server has given it one.
    LaunchedEffect(starting, state.code, state.phase) {
        if (!starting) return@LaunchedEffect
        val code = state.code
        if (code != null) {
            starting = false
            navController.openRoom(code)
        } else if (!state.active) starting = false
    }
    fun start() {
        session.start()
        starting = true
    }
    if (state.ending == TogetherSession.Ending.Unreachable && state.endedAt > alertShownFor) {
        LiquidAlert(
            title = stringResource(R.string.together_unreachable_title),
            message = stringResource(R.string.together_ended_unreachable),
            confirmLabel = stringResource(android.R.string.ok),
            onConfirm = {},
            onDismiss = { alertShownFor = state.endedAt },
        )
    }

    LargeTitlePage(
        title = stringResource(R.string.listen_together),
        navigationButton = if (showBack) ({ LiquidBackButton(onClick = { navController.navigateUp() }) }) else null,
        scrollToTopSignal = if (showBack) null else navController,
        actions = {
            GlassIconButton(icon = Icons.Rounded.Settings, onClick = { navController.navigate("settings/together") }, contentDescription = stringResource(R.string.settings))
        },
    ) {
        if (!session.serverConfigured) {
            item(key = "server") {
                LiquidButton(
                    text = stringResource(R.string.together_set_up_server),
                    height = 52.dp,
                    onClick = { navController.navigate("settings/together") },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 12.dp),
                )
            }
            return@LargeTitlePage
        }
        item(key = "doors") {
            Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 10.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LiquidButton(
                    text = stringResource(if (starting) R.string.partner_connecting else R.string.rooms_new),
                    icon = Icons.Rounded.Add,
                    tone = ButtonTone.Filled,
                    height = 52.dp,
                    enabled = !starting,
                    onClick = ::start,
                    modifier = Modifier.weight(1f),
                )
                LiquidButton(
                    text = stringResource(R.string.rooms_enter_code),
                    icon = Icons.Rounded.Password,
                    height = 52.dp,
                    onClick = { sheet.show { JoinSheet(session, navController, sheet::dismiss) } },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        items(partners.orEmpty().sortedByDescending { it.lastAt }, key = { it.id }) { partner ->
            val on = state.isLive && state.pairId == partner.id
            RoomRow(
                title = partner.room ?: partner.name ?: stringResource(R.string.rooms_link_waiting),
                line = when {
                    !partner.joined -> stringResource(R.string.rooms_code_waiting, spacedCode(partner.code.orEmpty()))
                    partner.last.isEmpty() -> stringResource(R.string.rooms_say_hello)
                    partner.lastMine -> stringResource(R.string.rooms_you_said, partner.last)
                    else -> partner.last
                },
                at = partner.lastAt,
                unread = partner.unread,
                playing = on,
                heard = state.room?.playback?.track != null,
                picture = { CouplePicture(partner) },
                onClick = { navController.openPartner(partner.id) },
            )
        }
        items(rooms.orEmpty(), key = { "room_${it.code}" }) { room ->
            RoomRow(
                title = room.title(context),
                line = when {
                    room.last.isEmpty() -> room.song?.let { "♪ $it" } ?: stringResource(R.string.rooms_say_hello)
                    room.lastFrom.isEmpty() -> stringResource(R.string.rooms_you_said, room.last)
                    else -> "${room.lastFrom}: ${room.last}"
                },
                at = room.lastAt,
                unread = room.unread,
                playing = state.isLive && state.code == room.code,
                heard = state.room?.playback?.track != null,
                picture = { GroupPicture(room) },
                onClick = { navController.openRoom(room.code) },
            )
        }
        if (rooms != null && partners != null && rooms.isEmpty() && partners.isEmpty()) item(key = "empty") {
            Text(
                stringResource(R.string.rooms_none),
                style = LiquidTypography.subheadline,
                color = colors.secondaryLabel,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = PageMargin + 12.dp, vertical = 20.dp),
            )
        }
        if (partners != null) item(key = "link") {
            RoomRow(
                title = stringResource(if (partners.isEmpty()) R.string.partner_row_unpaired else R.string.rooms_link_another),
                line = stringResource(R.string.rooms_link_hint),
                at = 0,
                unread = 0,
                playing = false,
                picture = {
                    Box(Modifier.size(52.dp).clip(CircleShape).background(colors.tertiaryFill), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Favorite, null, tint = colors.accent, modifier = Modifier.size(24.dp))
                    }
                },
                onClick = { navController.openPartner(NEW_PARTNER) },
            )
        }
    }
}

/** Where a link with one more person starts. */
internal const val NEW_PARTNER = "new"

// A page of the same kind that is already open makes way: two of one conversation would only confuse.
internal fun NavController.openRoom(code: String) = navigate("together/room/$code") { popUpTo(ROOM_ROUTE) { inclusive = true } }

internal fun NavController.openPartner(id: String? = null, code: String? = null, listen: Boolean = false) =
    navigate(
        listOfNotNull(id?.let { "id=$it" }, code?.let { "code=$it" }, if (listen) "listen=1" else null)
            .joinToString("&").let { if (it.isEmpty()) "partner" else "partner?$it" }
    ) { popUpTo(PARTNER_ROUTE) { inclusive = true } }

internal const val ROOM_ROUTE = "together/room/{code}"
internal const val PARTNER_ROUTE = "partner?id={id}&code={code}&listen={listen}"

@Composable
internal fun CouplePicture(partner: Partner) = Box(Modifier.size(52.dp)) {
    Monogram(partner.name ?: "?", size = 52.dp, away = !partner.joined, face = partner.avatar)
    Box(Modifier.align(Alignment.BottomEnd).size(22.dp).clip(CircleShape).background(Liquid.colors.background).padding(2.dp), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Favorite, null, tint = Color(0xFFFF375F), modifier = Modifier.size(16.dp))
    }
}

@Composable
internal fun GroupPicture(room: SavedRoom) = Box(Modifier.size(52.dp)) {
    val people = room.people
    when {
        people.size > 1 -> {
            Monogram(people[1], size = 36.dp, modifier = Modifier.align(Alignment.TopEnd))
            Monogram(people[0], size = 38.dp, ring = Liquid.colors.background, modifier = Modifier.align(Alignment.BottomStart))
        }
        people.size == 1 -> Monogram(people[0], size = 52.dp)
        else -> Box(Modifier.size(52.dp).clip(CircleShape).background(Liquid.colors.tertiaryFill), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Group, null, tint = Liquid.colors.secondaryLabel, modifier = Modifier.size(26.dp))
        }
    }
}

@Composable
internal fun RoomRow(title: String, line: String, at: Long, unread: Int, playing: Boolean, picture: @Composable () -> Unit, heard: Boolean = true, onClick: () -> Unit) {
    val colors = Liquid.colors
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().combinedClickableNoRipple(onClick).heightIn(min = 76.dp).padding(horizontal = PageMargin, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        picture()
        Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
            Text(title, style = LiquidTypography.headline, color = colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (playing) Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Headphones, null, tint = colors.accent, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text(stringResource(if (heard) R.string.rooms_music_on else R.string.rooms_you_are_here), style = LiquidTypography.subheadline, color = colors.accent, maxLines = 1)
            } else Text(line, style = LiquidTypography.subheadline.copy(fontWeight = if (unread > 0) FontWeight.SemiBold else FontWeight.Normal), color = if (unread > 0) colors.label else colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End) {
            if (at > 0) Text(
                remember(at) {
                    if (DateUtils.isToday(at)) DateFormat.getTimeFormat(context).format(Date(at))
                    else DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR)
                },
                style = LiquidTypography.caption1,
                color = if (unread > 0) colors.accent else colors.secondaryLabel,
            )
            if (unread > 0) Box(
                Modifier.padding(top = 5.dp).heightIn(min = 22.dp).widthIn(min = 22.dp).clip(CircleShape).background(colors.accent).padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) { Text(if (unread > 99) "99+" else unread.toString(), style = LiquidTypography.caption1.copy(fontWeight = FontWeight.SemiBold), color = colors.onAccent) }
        }
    }
}

/** Into someone's room by its code, typed, or copied from a message together with everything round it. */
@Composable
private fun ColumnScope.JoinSheet(session: TogetherSession, navController: NavController, onDismiss: () -> Unit) {
    val colors = Liquid.colors
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    var code by rememberSaveable { mutableStateOf("") }
    var preview by remember { mutableStateOf<TogetherPreview?>(null) }
    var looking by remember { mutableStateOf(false) }
    var notFound by remember { mutableStateOf(false) }
    var unreachable by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var nothingToPaste by remember { mutableStateOf(false) }
    LaunchedEffect(code, attempt) {
        preview = null
        unreachable = false
        notFound = false
        looking = false
        if (code.isNotEmpty()) nothingToPaste = false
        if (code.length != 6) return@LaunchedEffect
        looking = true
        val found = session.preview(code)
        looking = false
        preview = found.getOrNull()
        unreachable = found.isFailure
        notFound = found.isSuccess && preview == null
        if (preview != null) keyboard?.hide()
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = PageMargin).padding(top = 6.dp, bottom = 26.dp)) {
        Text(stringResource(R.string.rooms_enter_code), style = LiquidTypography.title3, color = colors.label)
        Text(stringResource(R.string.rooms_code_hint), style = LiquidTypography.footnote, color = colors.secondaryLabel, modifier = Modifier.padding(top = 2.dp, bottom = 16.dp))
        CodeCells(code = code, onCode = { code = it }, error = notFound, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = when {
                    nothingToPaste -> stringResource(R.string.rooms_paste_nothing)
                    unreachable -> stringResource(R.string.together_ended_unreachable)
                    notFound -> stringResource(R.string.together_code_not_found)
                    looking -> stringResource(R.string.together_code_looking)
                    else -> ""
                },
                style = LiquidTypography.footnote,
                color = if (notFound || nothingToPaste || unreachable) colors.destructive else colors.secondaryLabel,
                modifier = Modifier.weight(1f).padding(end = 10.dp),
            )
            LiquidButton(text = stringResource(R.string.together_paste), icon = Icons.Rounded.ContentPaste, height = 44.dp, onClick = {
                val clip = pasted(context)
                if (clip != null) code = clip else nothingToPaste = true
            })
        }
        preview?.let { found ->
            Row(
                Modifier.fillMaxWidth().padding(top = 16.dp).clip(RoundedCornerShape(20.dp)).background(colors.tertiaryFill).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(model = found.playing?.thumbnail, shape = RoundedCornerShape(10.dp), modifier = Modifier.size(54.dp))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        found.name ?: found.host?.let { stringResource(R.string.together_session_of, it) } ?: stringResource(R.string.listen_together),
                        style = LiquidTypography.headline, color = colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        found.playing?.let { "♪ ${it.title}" } ?: stringResource(R.string.rooms_here, found.listeners),
                        style = LiquidTypography.subheadline, color = colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            LiquidButton(
                text = stringResource(R.string.together_join_now),
                tone = ButtonTone.Filled,
                height = 52.dp,
                onClick = {
                    onDismiss()
                    session.join(found.code)
                    navController.openRoom(found.code)
                },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
        }
        if (unreachable) LiquidButton(text = stringResource(R.string.login_retry), height = 52.dp, onClick = { attempt++ }, modifier = Modifier.fillMaxWidth().padding(top = 14.dp))
        // Codes that link two phones look the same, and people don't tell them apart.
        if (notFound) LiquidButton(
            text = stringResource(R.string.rooms_partner_code),
            icon = Icons.Rounded.Favorite,
            height = 52.dp,
            onClick = {
                onDismiss()
                navController.openPartner(NEW_PARTNER, code)
            },
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
        )
        if (looking) Box(Modifier.fillMaxWidth().padding(top = 18.dp), contentAlignment = Alignment.Center) { ActivityIndicator() }
    }
}

/** The code in whatever was copied, or null when there is none. */
internal fun pasted(context: Context): String? {
    val clip = (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.takeIf { it.itemCount > 0 } ?: return null
    return TogetherSession.normalizeCode(clip.getItemAt(0)?.coerceToText(context)?.toString().orEmpty())
}

@Composable
internal fun Modifier.combinedClickableNoRipple(onClick: () -> Unit): Modifier =
    combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = rememberRowHighlight(), onClick = onClick)
