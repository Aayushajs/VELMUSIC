package com.sanayu.music.ui.liquid.together

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sanayu.music.R
import com.sanayu.music.together.MODE_AWAY
import com.sanayu.music.together.MODE_REMOTE
import com.sanayu.music.together.RoomLine
import com.sanayu.music.together.TogetherMember
import com.sanayu.music.together.TogetherQueueItem
import com.sanayu.music.together.TogetherRoom
import com.sanayu.music.together.TogetherSession
import com.sanayu.music.together.makeHost
import com.sanayu.music.together.removeMember
import com.sanayu.music.together.setRules
import com.sanayu.music.ui.liquid.Artwork
import com.sanayu.music.ui.liquid.ButtonTone
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidPullDownMenu
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.MenuAction
import com.sanayu.music.ui.liquid.MenuDivider
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.ui.liquid.chat.copyText
import com.sanayu.music.ui.liquid.settings.SettingsToggleRow

/** Hands [text] to whatever app the person picks. */
internal fun shareText(context: Context, text: String) {
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
}

/** A code to read out, with copying and sending it next to it. [link] opens the room on a phone with the app. */
@Composable
internal fun CodeCard(code: String, link: String, message: String, ink: Color, ground: Color, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(ground)
                .combinedClickableNoRipple { copyText(context, code, R.string.together_code_copied) }
                .padding(start = 22.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                spacedCode(code),
                style = LiquidTypography.title1.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold),
                color = ink,
                letterSpacing = 3.sp,
                maxLines = 1,
            )
            Spacer(Modifier.width(14.dp))
            Icon(Icons.Rounded.ContentCopy, stringResource(R.string.together_copy_code), tint = ink, modifier = Modifier.size(24.dp))
        }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LiquidButton(
                text = stringResource(R.string.rooms_share_link),
                icon = Icons.Rounded.IosShare,
                tone = ButtonTone.Filled,
                containerColor = Color(0xFFFFF0E2),
                contentColor = Color(0xFF3B2230),
                height = 50.dp,
                onClick = { shareText(context, message) },
                modifier = Modifier.weight(1f),
            )
            LiquidButton(
                text = stringResource(R.string.rooms_copy_link),
                icon = Icons.Rounded.Link,
                contentColor = ink,
                containerColor = ground,
                height = 50.dp,
                onClick = { copyText(context, link, R.string.rooms_link_copied) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
internal fun ColumnScope.InviteSheet(code: String, link: String) {
    val colors = Liquid.colors
    val context = LocalContext.current
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = PageMargin).padding(top = 6.dp, bottom = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.together_invite_title), style = LiquidTypography.title3, color = colors.label)
        Text(
            stringResource(R.string.rooms_invite_hint),
            style = LiquidTypography.footnote,
            color = colors.secondaryLabel,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp, bottom = 18.dp),
        )
        CodeCard(code, link, context.getString(R.string.together_invite_message, spacedCode(code), link), colors.label, colors.tertiaryFill)
        InviteQrCode(text = link, modifier = Modifier.padding(top = 22.dp).width(210.dp))
    }
}

/** Up Next with who added what. Everyone can vote; whoever added a song, or leads, can take it out. */
@Composable
internal fun ColumnScope.QueueSheet(session: TogetherSession, onAdd: () -> Unit) {
    val colors = Liquid.colors
    val state by session.state.collectAsState()
    val room = state.room
    var menu by remember { mutableStateOf<String?>(null) }
    Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.together_up_next), style = LiquidTypography.title3, color = colors.label, modifier = Modifier.weight(1f))
        if (state.canAdd) LiquidButton(text = stringResource(R.string.together_add_songs), icon = Icons.Rounded.Add, height = 44.dp, onClick = onAdd)
    }
    val queue = room?.queue.orEmpty()
    if (queue.isEmpty()) {
        Text(
            stringResource(R.string.rooms_queue_empty),
            style = LiquidTypography.subheadline,
            color = colors.secondaryLabel,
            modifier = Modifier.padding(horizontal = PageMargin, vertical = 24.dp),
        )
        return
    }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
        items(queue.take(100), key = { it.uid }) { item ->
            val voters = room?.votes?.get(item.track.id).orEmpty()
            Box {
                QueueRow(
                    item = item,
                    votes = voters.size,
                    voted = state.meId in voters,
                    onVote = { session.vote(item.track.id, on = state.meId !in voters) },
                    onMore = if (state.isHost || item.addedBy?.id == state.meId) ({ menu = item.uid }) else null,
                )
                Box(Modifier.align(Alignment.CenterEnd).padding(end = 16.dp)) {
                    LiquidPullDownMenu(
                        expanded = menu == item.uid,
                        onDismiss = { menu = null },
                        entries = listOf(MenuAction(stringResource(R.string.together_remove_song), icon = Icons.Rounded.Delete, destructive = true) { session.remove(item) }),
                    )
                }
            }
        }
        item(key = "tail") { Spacer(Modifier.height(24.dp)) }
    }
}

/** Who is in the room and, for whoever runs it, what they may do. */
@Composable
internal fun ColumnScope.PeopleSheet(room: TogetherRoom?, meId: String?, line: RoomLine, onInvite: () -> Unit) {
    val colors = Liquid.colors
    if (room == null) return
    val manages = meId != null && (room.hostId == meId || room.ownerId == meId)
    val people = room.members.sortedWith(compareByDescending<TogetherMember> { it.id == room.hostId }.thenByDescending { it.connected }.thenBy { it.joinedAt })
    val host = room.members.firstOrNull { it.id == room.hostId }?.name.orEmpty()
    var menu by remember { mutableStateOf<String?>(null) }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 620.dp)) {
        item(key = "title") {
            Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.together_people, people.size), style = LiquidTypography.title3, color = colors.label, modifier = Modifier.weight(1f))
                LiquidButton(text = stringResource(R.string.together_invite), icon = Icons.Rounded.IosShare, height = 44.dp, onClick = onInvite)
            }
        }
        items(people, key = { it.id }) { person ->
            Box {
                PersonRow(person, isMe = person.id == meId, isHost = person.id == room.hostId, hostName = host, onMore = if (manages && person.id != meId) ({ menu = person.id }) else null)
                Box(Modifier.align(Alignment.CenterEnd).padding(end = 16.dp)) {
                    LiquidPullDownMenu(
                        expanded = menu == person.id,
                        onDismiss = { menu = null },
                        entries = buildList {
                            if (person.connected && person.mode != MODE_AWAY && person.id != room.hostId) {
                                add(MenuAction(stringResource(R.string.together_make_host), icon = Icons.Rounded.Star) { line.makeHost(person.id) })
                                add(MenuDivider)
                            }
                            add(MenuAction(stringResource(R.string.together_remove_person), icon = Icons.Rounded.PersonRemove, destructive = true) { line.removeMember(person.id, block = false) })
                            add(MenuAction(stringResource(R.string.together_block_person), icon = Icons.Rounded.Block, destructive = true) { line.removeMember(person.id, block = true) })
                        },
                    )
                }
            }
        }
        if (manages) item(key = "rules") {
            Text(
                stringResource(R.string.together_rules),
                style = LiquidTypography.headline,
                color = colors.label,
                modifier = Modifier.padding(start = PageMargin, end = PageMargin, top = 22.dp, bottom = 4.dp),
            )
            SettingsToggleRow(stringResource(R.string.together_rule_approval), room.settings.approval == "ask", { line.setRules(approval = if (it) "ask" else "open") }, divider = false)
            SettingsToggleRow(stringResource(R.string.together_rule_add), room.settings.guestsCanAdd, { line.setRules(guestsCanAdd = it) }, divider = false)
            SettingsToggleRow(stringResource(R.string.together_rule_control), room.settings.guestsCanControl, { line.setRules(guestsCanControl = it) }, divider = false)
            SettingsToggleRow(stringResource(R.string.together_rule_votes), room.settings.votesReorder, { line.setRules(votesReorder = it) }, divider = false)
        }
        item(key = "tail") { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun QueueRow(item: TogetherQueueItem, votes: Int, voted: Boolean, onVote: () -> Unit, onMore: (() -> Unit)?) {
    val colors = Liquid.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = PageMargin, end = 10.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(model = item.track.thumbnail, shape = RoundedCornerShape(6.dp), modifier = Modifier.size(48.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(item.track.title, style = LiquidTypography.body, color = colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                item.addedBy?.let { person ->
                    Monogram(person.name, size = 16.dp)
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    text = when {
                        item.pending -> stringResource(R.string.together_adding)
                        item.addedBy != null -> "${item.addedBy.name} · ${item.track.artist}"
                        else -> item.track.artist
                    },
                    style = LiquidTypography.subheadline,
                    color = colors.secondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            Modifier
                .height(44.dp)
                .clip(CircleShape)
                .combinedClickableNoRipple(onVote)
                .padding(vertical = 6.dp)
                .clip(CircleShape)
                .background(if (voted) colors.accent else colors.quaternaryFill)
                .padding(start = 8.dp, end = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.rooms_vote_up), tint = if (voted) colors.onAccent else colors.label, modifier = Modifier.size(18.dp))
            Text(votes.toString(), style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = if (voted) colors.onAccent else colors.label)
        }
        if (onMore != null) MoreKey(onMore)
    }
}

@Composable
private fun MoreKey(onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).combinedClickableNoRipple(onClick), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.MoreHoriz, stringResource(R.string.more_options), tint = Liquid.colors.secondaryLabel, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun PersonRow(person: TogetherMember, isMe: Boolean, isHost: Boolean, hostName: String, onMore: (() -> Unit)?) {
    val colors = Liquid.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = PageMargin, end = 10.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Monogram(person.name, size = 40.dp, away = !person.connected, face = person.avatar)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (isMe) stringResource(R.string.together_you_named, person.name) else person.name,
                    style = LiquidTypography.body,
                    color = colors.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isHost) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Rounded.Star, null, tint = Color(0xFFFFCC00), modifier = Modifier.size(16.dp))
                }
            }
            Text(
                text = when {
                    !person.connected -> stringResource(R.string.together_person_away)
                    person.mode == MODE_AWAY -> stringResource(R.string.rooms_person_chatting)
                    isHost -> stringResource(R.string.together_person_host)
                    person.mode == MODE_REMOTE -> stringResource(R.string.together_person_remote, hostName)
                    else -> stringResource(R.string.together_person_phone)
                },
                style = LiquidTypography.footnote,
                color = colors.secondaryLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onMore != null) MoreKey(onMore)
    }
}
