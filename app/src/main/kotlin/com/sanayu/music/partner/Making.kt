package com.sanayu.music.partner

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sanayu.music.R
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidTypography
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@Composable
private fun Pill(text: String, ground: Color = Color.White.copy(alpha = 0.16f), ink: Color = Color.White, onClick: () -> Unit) {
    Text(
        text,
        style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold),
        color = ink,
        maxLines = 1,
        modifier = Modifier.clip(CircleShape).background(ground).clickable(onClick = onClick).padding(horizontal = 15.dp, vertical = 12.dp),
    )
}

/** After a quarrel: what was said, and the gentle ways on from there. */
@Composable
internal fun MoodStrip(mood: Mood, name: String, onSong: () -> Unit, onOkay: () -> Unit, onGesture: (Gesture) -> Unit) {
    val gesture = Gesture.of(mood.kind) ?: return
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = 0.26f)).padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(
                when (gesture) {
                    Gesture.Sorry -> if (mood.mine) R.string.mood_you_sorry else R.string.mood_they_sorry
                    Gesture.Space -> if (mood.mine) R.string.mood_you_space else R.string.mood_they_space
                    else -> if (mood.mine) R.string.mood_you_talk else R.string.mood_they_talk
                },
                name,
            ),
            style = LiquidTypography.subheadline,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        if (mood.mine) {
            Row(Modifier.padding(top = 11.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // A song often says it better. Whoever asked for quiet isn't nudged.
                if (gesture != Gesture.Space) Pill("🎵 ${stringResource(R.string.mood_send_song)}", Cream, CreamInk, onSong)
                Pill(stringResource(R.string.mood_okay_now), onClick = onOkay)
            }
        } else {
            Row(Modifier.padding(top = 11.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("${Gesture.Hug.emoji} ${stringResource(R.string.mood_hug_back)}", Cream, CreamInk) { onGesture(Gesture.Hug) }
                // Someone who asked for time isn't pressed to talk.
                if (gesture != Gesture.Space) Pill("${Gesture.Space.emoji} ${stringResource(R.string.gesture_space)}") { onGesture(Gesture.Space) }
            }
        }
    }
}

/** Everything that can be said or sent without typing, opened from the composer. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GestureTray(name: String, onHeart: () -> Unit, onGesture: (Gesture) -> Unit, onPhoto: () -> Unit, onSong: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("📷 ${stringResource(R.string.partner_photo)}", onClick = onPhoto)
            Pill("🎵 ${stringResource(R.string.partner_song)}", onClick = onSong)
            Pill("❤️ ${stringResource(R.string.partner_send_heart)}", onClick = onHeart)
            for (gesture in listOf(Gesture.Miss, Gesture.Hug, Gesture.Night)) Pill("${gesture.emoji} ${stringResource(gesture.label)}") { onGesture(gesture) }
        }
        Text(
            stringResource(R.string.mood_heading, name),
            style = LiquidTypography.footnote,
            color = Color.White.copy(alpha = 0.78f),
            modifier = Modifier.padding(top = 14.dp, bottom = 8.dp, start = 4.dp),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (gesture in listOf(Gesture.Sorry, Gesture.Talk, Gesture.Space)) Pill("${gesture.emoji} ${stringResource(gesture.label)}") { onGesture(gesture) }
        }
    }
}

/** A gesture the two birds act out once: a hug, a heart sent along the wire, a good night. */
internal class SceneMoment(val key: String, val gesture: String, val mine: Boolean)

private const val FRESH_MS = 10 * 60_000L

/** The gesture that has just been sent or has just arrived; on opening the page, one that came in the last few minutes. */
@Composable
internal fun rememberSceneMoment(state: ChatState): SceneMoment? {
    val last = state.messages.lastOrNull()
    var opened by remember { mutableStateOf(false) }
    var moment by remember { mutableStateOf<SceneMoment?>(null) }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(last?.key) {
        if (last == null) return@LaunchedEffect
        val replay = !opened && last.mine
        opened = true
        if (replay || last.kind !in Acted || System.currentTimeMillis() - last.at > FRESH_MS) return@LaunchedEffect
        moment = SceneMoment(last.key, last.kind, last.mine)
        if (!last.mine) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }
    return moment
}

private val Acted = setOf(Gesture.Hug.kind, Gesture.Miss.kind, Gesture.Night.kind, ChatMessage.KIND_HEART)

/** True for a little while after a quarrel ends in front of them. */
@Composable
internal fun rememberMadeUp(mood: Mood?): Boolean {
    var upset by remember { mutableStateOf(false) }
    var madeUp by remember { mutableStateOf(false) }
    LaunchedEffect(mood == null) {
        if (mood != null) upset = true
        else if (upset) {
            upset = false
            madeUp = true
            delay(6_000)
        }
        madeUp = false
    }
    return madeUp
}

/** The weather over the two birds, under the colours in the theme sheet. Null follows the song and the season. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WeatherChoice(partner: Partner, onPick: (String?) -> Unit) {
    val colors = Liquid.colors
    Text(stringResource(R.string.partner_weather), style = LiquidTypography.headline, color = colors.label, modifier = Modifier.padding(top = 10.dp, bottom = 10.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val now = partner.weatherName()
        val choices = listOf(null to R.string.season_auto) + Season.entries.map { it.name to it.label } + (WEATHER_OFF to R.string.season_off)
        choices.forEach { (weather, label) ->
            val chosen = weather == now
            Pill(stringResource(label), if (chosen) colors.accent else colors.tertiaryFill, if (chosen) colors.onAccent else colors.label) { onPick(weather) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChooseDay(current: LocalDate?, onChosen: (LocalDate?) -> Unit, onDismiss: () -> Unit) {
    // The picker counts days in UTC, whatever the phone's own zone.
    val picker = rememberDatePickerState(initialSelectedDateMillis = (current ?: LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                picker.selectedDateMillis?.let { onChosen(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                onDismiss()
            }) { Text(stringResource(android.R.string.ok)) }
        },
        dismissButton = {
            if (current != null) TextButton(onClick = { onChosen(null); onDismiss() }) { Text(stringResource(R.string.dates_clear)) }
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    ) { DatePicker(picker) }
}

/** "412 days together · 17 days until you meet", or whichever half is known. */
@Composable
internal fun datesLine(partner: Partner, today: LocalDate): String? = listOfNotNull(
    daysTogether(partner.since, today)?.let { androidx.compose.ui.res.pluralStringResource(R.plurals.dates_together, it.toInt(), it.toInt()) },
    daysUntil(partner.meet, today)?.let { if (it == 0L) stringResource(R.string.dates_meet_today) else androidx.compose.ui.res.pluralStringResource(R.plurals.dates_until, it.toInt(), it.toInt()) },
).joinToString("  ·  ").ifEmpty { null }
