package com.sanayu.music.ui.liquid.watch

import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sanayu.music.R
import com.sanayu.music.together.WatchMedia
import com.sanayu.music.ui.liquid.ActivityIndicator
import com.sanayu.music.ui.liquid.ButtonTone
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.watch.CinemaPlayer
import com.sanayu.music.watch.DirectShare
import com.sanayu.music.watch.WatchParty

/** Getting a film that is on somebody else's phone, and being asked for one's own. */
@Composable
internal fun DirectPanel(cinema: CinemaPlayer, share: DirectShare, party: WatchParty.State) {
    val context = LocalContext.current
    val state by share.state.collectAsStateWithLifecycle()
    state.asks.forEach { ask ->
        Card {
            Head(
                if (ask.copy) stringResource(R.string.cinema_direct_asks_copy, ask.name, Formatter.formatShortFileSize(context, share.giving?.bytes ?: 0))
                else stringResource(R.string.cinema_direct_asks_watch, ask.name),
            )
            Small(stringResource(R.string.cinema_direct_rights))
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiquidButton(stringResource(R.string.cinema_direct_refuse), onClick = { share.answer(ask, false) }, height = 40.dp, modifier = Modifier.weight(1f))
                LiquidButton(stringResource(R.string.cinema_direct_allow), onClick = { share.answer(ask, true) }, tone = ButtonTone.Filled, height = 40.dp, modifier = Modifier.weight(1f))
            }
        }
    }

    val film = party.watch?.media?.takeIf { it.kind == WatchMedia.FILE } ?: return
    if (!party.connected || cinema.loading || cinema.details != null) return
    val giver = party.giver
    val other = stringResource(R.string.cinema_direct_other_file)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) cinema.bring(uri) { same -> if (!same) Toast.makeText(context, other, Toast.LENGTH_LONG).show() }
    }
    Card {
        when (val now = state.getting) {
            DirectShare.Getting.Asking -> Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Head(stringResource(R.string.cinema_direct_asking, giver?.name.orEmpty())) }
                ActivityIndicator(size = 20.dp)
                LiquidButton(stringResource(R.string.cancel), onClick = share::stopGetting, height = 36.dp, modifier = Modifier.padding(start = 10.dp))
            }
            is DirectShare.Getting.Copying -> Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Head(stringResource(R.string.cinema_of, Formatter.formatShortFileSize(context, now.done), Formatter.formatShortFileSize(context, now.of)))
                    ProgressLine(now.done, now.of, Modifier.padding(top = 8.dp), height = 5.dp)
                }
                LiquidButton(stringResource(R.string.cancel), onClick = share::stopGetting, height = 36.dp, modifier = Modifier.padding(start = 12.dp))
            }
            else -> {
                Head(if (giver != null) stringResource(R.string.cinema_direct_title, giver.name) else stringResource(R.string.cinema_direct_nobody))
                Small(
                    stringResource(
                        when ((now as? DirectShare.Getting.Failed)?.why) {
                            DirectShare.Problem.Refused -> R.string.cinema_direct_refused
                            DirectShare.Problem.NotNearby -> R.string.cinema_direct_far
                            DirectShare.Problem.NoSpace -> R.string.cinema_no_space
                            DirectShare.Problem.Lost -> R.string.cinema_direct_lost
                            null -> R.string.cinema_direct_hint
                        },
                    ),
                )
                if (giver != null) Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LiquidButton(stringResource(R.string.cinema_direct_copy), onClick = { share.ask(giver.id, film.id, copy = true) }, height = 40.dp, modifier = Modifier.weight(1f))
                    LiquidButton(stringResource(R.string.cinema_direct_watch), onClick = { share.ask(giver.id, film.id, copy = false) }, tone = ButtonTone.Filled, height = 40.dp, modifier = Modifier.weight(1f))
                }
                LiquidButton(stringResource(R.string.cinema_direct_mine), onClick = { pick.launch(arrayOf("video/*")) }, height = 40.dp, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        }
    }
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 5.dp).clip(RoundedCornerShape(20.dp)).background(Liquid.colors.tertiaryFill).padding(14.dp), content = content,
)

@Composable
private fun Head(text: String) = Text(text, style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Liquid.colors.label)

@Composable
private fun Small(text: String) = Text(text, style = LiquidTypography.footnote, color = Liquid.colors.secondaryLabel, modifier = Modifier.padding(top = 3.dp))
