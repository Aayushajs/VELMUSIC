package com.sanayu.music.ui.liquid.watch

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sanayu.music.R
import com.sanayu.music.together.TogetherReactions
import com.sanayu.music.ui.liquid.ActivityIndicator
import com.sanayu.music.ui.liquid.ButtonTone
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.ui.liquid.ScopeCapsule
import com.sanayu.music.ui.liquid.together.TogetherReactionsLayer
import com.sanayu.music.watch.CinemaPlayer
import com.sanayu.music.watch.PartyLine
import com.sanayu.music.watch.WatchParty

/** Who is watching, how the room stands, and what they say. */
@Composable
internal fun PartyPanel(cinema: CinemaPlayer, party: WatchParty, modifier: Modifier) {
    val colors = Liquid.colors
    val state by party.state.collectAsStateWithLifecycle()
    val lines by party.lines.collectAsStateWithLifecycle(emptyList())
    Box(modifier.imePadding().navigationBarsPadding()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = PageMargin, end = 8.dp, top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        when {
                            state.problem != null -> stringResource(R.string.cinema_party_lost)
                            !state.connected -> stringResource(R.string.partner_connecting)
                            state.people.size > 1 -> state.people.joinToString(", ") { it.name }
                            else -> stringResource(R.string.cinema_party_alone)
                        },
                        style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    standing(cinema, state)?.let { Text(it, style = LiquidTypography.caption1, color = colors.secondaryLabel, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
                if (!state.connected && state.problem == null) ActivityIndicator(size = 20.dp)
                LiquidButton(stringResource(R.string.cinema_party_leave), onClick = cinema::leaveParty, height = 36.dp, contentColor = colors.label)
            }
            if (state.problem == WatchParty.Problem.Unreachable) LiquidButton(stringResource(R.string.retry_button), onClick = party::again, modifier = Modifier.padding(horizontal = PageMargin), height = 40.dp)
            if (cinema.apart && state.watch != null) LiquidButton(stringResource(R.string.cinema_rejoin), onClick = cinema::rejoin, tone = ButtonTone.Filled, height = 42.dp, modifier = Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 4.dp))

            cinema.share?.let { DirectPanel(cinema, it, state) }
            val films = state.room?.films
            var plans by rememberSaveable { mutableStateOf(false) }
            if (state.connected && films != null) {
                val context = LocalContext.current
                val notYours = stringResource(R.string.cinema_not_yours)
                Row(Modifier.padding(horizontal = PageMargin, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScopeCapsule(stringResource(R.string.cinema_chat), selected = !plans, onClick = { plans = false })
                    ScopeCapsule(stringResource(R.string.cinema_our_films) + if (films.isNotEmpty()) " · ${films.size}" else "", selected = plans, onClick = { plans = true })
                }
                if (plans) {
                    Plans(films, state.room?.night, party, Modifier.weight(1f)) { media -> if (cinema.show(media)) plans = false else Toast.makeText(context, notYours, Toast.LENGTH_SHORT).show() }
                    return@Column
                }
            }

            val list = rememberLazyListState()
            // Keeps to the newest line unless somebody is reading further up.
            LaunchedEffect(lines.lastOrNull()?.key) { if (list.firstVisibleItemIndex <= 2) list.animateScrollToItem(0) }
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f), state = list, reverseLayout = true,
                contentPadding = PaddingValues(horizontal = PageMargin, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                state.typing?.let { name -> item(key = "typing") { Text(stringResource(R.string.partner_typing, name), style = LiquidTypography.caption1, color = colors.secondaryLabel) } }
                items(lines.asReversed(), key = PartyLine::key) { Line(it, Modifier.animateItem()) }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                TogetherReactions.forEach { emoji ->
                    Box(Modifier.size(38.dp).clip(CircleShape).clickable(enabled = state.connected) { party.react(emoji) }, contentAlignment = Alignment.Center) { Text(emoji, fontSize = 21.sp) }
                }
            }
            Say(party)
        }
        TogetherReactionsLayer(party.reactions, Modifier.matchParentSize())
    }
}

/** One line on what is happening to the film; null when nothing needs saying. */
@Composable
private fun standing(cinema: CinemaPlayer, state: WatchParty.State): String? = when {
    state.problem == WatchParty.Problem.OldServer -> stringResource(R.string.cinema_party_old_server)
    state.problem == WatchParty.Problem.Gone -> stringResource(R.string.cinema_party_gone)
    state.problem != null -> stringResource(R.string.cinema_no_network)
    !state.connected -> null
    cinema.apart -> stringResource(R.string.cinema_apart)
    cinema.holding -> stringResource(R.string.cinema_holding)
    state.waitingFor.isNotEmpty() -> stringResource(R.string.cinema_loading_for, state.waitingFor.joinToString(", "))
    state.watch?.playing == false -> state.by?.takeIf { state.action == "pause" }?.let { stringResource(R.string.cinema_paused_by, it) }
        ?: if (state.canDrive) stringResource(R.string.cinema_press_play) else stringResource(R.string.cinema_wait_for, state.leader.orEmpty())
    !state.canDrive -> stringResource(R.string.cinema_led_by, state.leader.orEmpty())
    else -> null
}

@Composable
private fun Line(line: PartyLine, modifier: Modifier) {
    val colors = Liquid.colors
    Column(modifier.fillMaxWidth(), horizontalAlignment = if (line.mine) Alignment.End else Alignment.Start) {
        if (!line.mine && line.author.isNotEmpty()) Text(line.author, style = LiquidTypography.caption2, color = colors.secondaryLabel, modifier = Modifier.padding(start = 12.dp, bottom = 2.dp))
        Row(
            Modifier.widthIn(max = 260.dp).clip(RoundedCornerShape(17.dp)).background(if (line.mine) colors.accent else colors.gray5).padding(horizontal = 13.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val ink = if (line.mine) colors.onAccent else colors.label
            Text(line.text, style = LiquidTypography.subheadline, color = ink, modifier = Modifier.weight(1f, fill = false))
            if (line.pending) Icon(Icons.Rounded.Schedule, stringResource(R.string.cinema_waiting), tint = ink.copy(alpha = 0.7f), modifier = Modifier.padding(start = 6.dp).size(13.dp))
        }
    }
}

@Composable
private fun Say(party: WatchParty) {
    val colors = Liquid.colors
    var words by rememberSaveable { mutableStateOf("") }
    var told by remember { mutableStateOf(0L) }
    fun send() {
        if (words.isBlank()) return
        party.say(words)
        words = ""
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BasicTextField(
            value = words,
            onValueChange = {
                words = it.take(500)
                val now = System.currentTimeMillis()
                if (it.isNotEmpty() && now - told > 2_500) {
                    told = now
                    party.typing()
                }
            },
            textStyle = LiquidTypography.body.copy(color = colors.label),
            cursorBrush = SolidColor(colors.accent),
            maxLines = 4,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { send() }),
            modifier = Modifier.weight(1f),
            decorationBox = { field ->
                Box(Modifier.clip(RoundedCornerShape(22.dp)).background(colors.tertiaryFill).padding(horizontal = 16.dp, vertical = 11.dp)) {
                    if (words.isEmpty()) Text(stringResource(R.string.together_chat_placeholder), style = LiquidTypography.body, color = colors.secondaryLabel, maxLines = 1)
                    field()
                }
            },
        )
        Box(Modifier.size(44.dp).clip(CircleShape).background(if (words.isBlank()) colors.tertiaryFill else colors.accent).clickable(onClick = ::send), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Rounded.Send, stringResource(R.string.pick_send), tint = if (words.isBlank()) colors.secondaryLabel else colors.onAccent, modifier = Modifier.size(20.dp))
        }
    }
}
