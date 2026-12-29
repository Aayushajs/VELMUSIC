package com.sanayu.music.ui.liquid.watch

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sanayu.music.R
import com.sanayu.music.together.RoomFilm
import com.sanayu.music.together.RoomLine
import com.sanayu.music.together.RoomNight
import com.sanayu.music.together.WatchMedia
import com.sanayu.music.ui.liquid.Artwork
import com.sanayu.music.ui.liquid.ButtonTone
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.ui.liquid.ScopeCapsule
import com.sanayu.music.watch.Evening
import com.sanayu.music.watch.evenings
import com.sanayu.music.watch.planNight
import com.sanayu.music.watch.removeFilm
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

internal fun nightTime(context: Context, at: Long): String =
    DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL)

/** What the room means to watch, and when. Everyone in it sees and changes the same. */
@Composable
internal fun Plans(films: List<RoomFilm>, night: RoomNight?, line: RoomLine, modifier: Modifier = Modifier, onWatch: (WatchMedia) -> Unit) {
    val colors = Liquid.colors
    val context = LocalContext.current
    // Which film the evening being planned is for; the first of the two says whether one is being planned.
    var planning by remember { mutableStateOf<Pair<Boolean, WatchMedia?>>(false to null) }
    fun sent(ok: Boolean) { if (!ok) Toast.makeText(context, R.string.chat_offline, Toast.LENGTH_SHORT).show() }
    fun plan(at: Long) {
        sent(line.planNight(at, planning.second))
        planning = false to null
    }

    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 8.dp)) {
        item(key = "night") {
            Column(Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 4.dp).clip(RoundedCornerShape(20.dp)).background(colors.tertiaryFill).padding(14.dp)) {
                Text(stringResource(R.string.cinema_night), style = LiquidTypography.headline, color = colors.label)
                Text(
                    when {
                        planning.first -> planning.second?.title ?: stringResource(R.string.cinema_night_when)
                        night != null -> listOfNotNull(nightTime(context, night.at), night.media?.title).joinToString(" · ")
                        else -> stringResource(R.string.cinema_night_none)
                    },
                    style = LiquidTypography.subheadline, color = colors.secondaryLabel, modifier = Modifier.padding(top = 2.dp),
                )
                if (planning.first) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    evenings(ZonedDateTime.now()).forEach { (which, at) ->
                        ScopeCapsule(
                            stringResource(when (which) { Evening.Tonight -> R.string.cinema_tonight; Evening.Tomorrow -> R.string.cinema_tomorrow; Evening.Saturday -> R.string.cinema_saturday }) + " " + DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_TIME),
                            selected = false, onClick = { plan(at) },
                        )
                    }
                    ScopeCapsule(stringResource(R.string.cinema_other_time), selected = false, onClick = { pickTime(context, ::plan) })
                    ScopeCapsule(stringResource(R.string.cancel), selected = false, onClick = { planning = false to null })
                } else Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (night == null) LiquidButton(stringResource(R.string.cinema_night_plan), onClick = { planning = true to null }, height = 40.dp, modifier = Modifier.weight(1f))
                    else {
                        LiquidButton(stringResource(R.string.cinema_night_cancel), onClick = { sent(line.planNight(null)) }, height = 40.dp, modifier = Modifier.weight(1f))
                        val film = night.media
                        if (film != null && System.currentTimeMillis() > night.at - 30 * 60_000L) LiquidButton(stringResource(R.string.cinema_join), onClick = { onWatch(film) }, tone = ButtonTone.Filled, height = 40.dp, modifier = Modifier.weight(1f))
                        else LiquidButton(stringResource(R.string.cinema_calendar), onClick = { remind(context, night) }, height = 40.dp, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        if (films.isEmpty()) item(key = "none") {
            Text(stringResource(R.string.cinema_list_empty), style = LiquidTypography.footnote, color = colors.secondaryLabel, modifier = Modifier.padding(horizontal = PageMargin, vertical = 12.dp))
        }
        items(films, key = { it.media.kind + it.media.id + it.media.episode }) { film ->
            Row(Modifier.animateItem().fillMaxWidth().clickable { onWatch(film.media) }.padding(start = PageMargin, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(film.media.poster, Modifier.size(width = 46.dp, height = 64.dp), shape = RoundedCornerShape(9.dp), placeholder = Icons.Rounded.Movie, hairline = false)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(film.media.title, style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = colors.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.cinema_added_by, film.by.name), style = LiquidTypography.caption1, color = colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Small(Icons.Rounded.Event, stringResource(R.string.cinema_night_plan)) { planning = true to film.media }
                Small(Icons.Rounded.Close, stringResource(R.string.cinema_forget)) { sent(line.removeFilm(film)) }
            }
        }
    }
}

@Composable
private fun Small(icon: ImageVector, label: String, onClick: () -> Unit) =
    Box(Modifier.size(42.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) { Icon(icon, label, tint = Liquid.colors.secondaryLabel, modifier = Modifier.size(21.dp)) }

private fun pickTime(context: Context, onPicked: (Long) -> Unit) {
    val now = ZonedDateTime.now()
    DatePickerDialog(context, { _, year, month, day ->
        TimePickerDialog(context, { _, hour, minute ->
            val at = LocalDate.of(year, month + 1, day).atTime(hour, minute).atZone(ZoneId.systemDefault()).toInstant()
            if (at > Instant.now()) onPicked(at.toEpochMilli()) else Toast.makeText(context, R.string.cinema_time_past, Toast.LENGTH_SHORT).show()
        }, 21, 0, DateFormat.is24HourFormat(context)).show()
    }, now.year, now.monthValue - 1, now.dayOfMonth).apply {
        datePicker.minDate = System.currentTimeMillis() - 1_000
        // The server plans no further.
        datePicker.maxDate = System.currentTimeMillis() + 89L * 24 * 3600_000
    }.show()
}

/** Into the phone's own calendar, which reminds even with this app closed. */
private fun remind(context: Context, night: RoomNight) = try {
    context.startActivity(
        Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, "🍿 " + (night.media?.title ?: context.getString(R.string.cinema_night)))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, night.at)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, night.at + (night.media?.durationMs?.takeIf { it > 0 } ?: 7_200_000L)),
    )
} catch (e: ActivityNotFoundException) {
    Toast.makeText(context, R.string.cinema_no_calendar, Toast.LENGTH_SHORT).show()
}
