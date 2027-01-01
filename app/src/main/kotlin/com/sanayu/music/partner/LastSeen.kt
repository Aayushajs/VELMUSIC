package com.sanayu.music.partner

import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.sanayu.music.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Date

/** How many days before [today] the moment [at] was. A phone whose clock is behind still says today. */
internal fun daysSince(at: Long, today: LocalDate, zone: ZoneId): Long =
    ChronoUnit.DAYS.between(Instant.ofEpochMilli(at).atZone(zone).toLocalDate(), today).coerceAtLeast(0)

/** "Last seen today at 10:30 PM", in the way this phone writes the time. */
@Composable
internal fun lastSeen(at: Long): String {
    val context = LocalContext.current
    val time = DateFormat.getTimeFormat(context).format(Date(at))
    return when (daysSince(at, LocalDate.now(), ZoneId.systemDefault())) {
        0L -> stringResource(R.string.partner_last_today, time)
        1L -> stringResource(R.string.partner_last_yesterday, time)
        else -> stringResource(R.string.partner_last_on, DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH), time)
    }
}
