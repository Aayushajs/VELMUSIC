package com.sanayu.music.ui.liquid.watch

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sanayu.music.R
import com.sanayu.music.ui.component.LocalMenuState
import com.sanayu.music.ui.liquid.ActivityIndicator
import com.sanayu.music.ui.liquid.Artwork
import com.sanayu.music.ui.liquid.ButtonTone
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.ui.liquid.SectionHeader
import com.sanayu.music.ui.liquid.Spacing
import com.sanayu.music.watch.NewReleases
import com.sanayu.music.watch.Release
import com.sanayu.music.watch.YouTubePlayer

internal val NewReleases.Row.label: Int
    get() = when (this) {
        NewReleases.Row.CinemasHindi -> R.string.cinema_in_cinemas
        NewReleases.Row.StreamingHindi -> R.string.cinema_streaming_hindi
        NewReleases.Row.StreamingEnglish -> R.string.cinema_streaming_english
        NewReleases.Row.SeriesHindi -> R.string.cinema_series_hindi
        NewReleases.Row.SeriesEnglish -> R.string.cinema_series_english
    }

/** Films that are out now but not played here; a press says where they can be watched. */
@Composable
internal fun ReleaseShelf(name: String, releases: List<Release>, details: suspend (Release) -> Release?) {
    val sheet = LocalMenuState.current
    Column {
        SectionHeader(name, top = 22.dp)
        com.sanayu.music.ui.liquid.Shelf(releases, key = { it.id }) { one ->
            Column(Modifier.width(124.dp).clip(PosterShape).clickable { sheet.show { ReleaseSheet(one, details) } }) {
                Artwork(one.poster, Modifier.fillMaxWidth().aspectRatio(2f / 3f), shape = PosterShape, placeholder = Icons.Rounded.Movie, contentDescription = null)
                Text(one.title, style = LiquidTypography.footnote.copy(fontWeight = FontWeight.Medium), color = Liquid.colors.label, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                Text(one.released?.take(4).orEmpty(), style = LiquidTypography.caption1, color = Liquid.colors.secondaryLabel, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ReleaseSheet(release: Release, details: suspend (Release) -> Release?) {
    val colors = Liquid.colors
    val context = LocalContext.current
    fun open(page: Uri) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, page)) }
    val found by produceState<Load<Release>>(Load.Busy, release) { value = details(release)?.let { Load.Ready(it) } ?: Load.Failed }
    val all = (found as? Load.Ready)?.value ?: release
    Column(Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(bottom = Spacing.Section), verticalArrangement = Arrangement.spacedBy(Spacing.Gap)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Artwork(all.poster, Modifier.width(96.dp).aspectRatio(2f / 3f), shape = PosterShape, placeholder = Icons.Rounded.Movie)
            Column(Modifier.weight(1f)) {
                Text(all.title, style = LiquidTypography.title3, color = colors.label)
                val facts = listOfNotNull(all.released?.take(4), all.minutes?.let { stringResource(R.string.cinema_minutes, it) }, all.rating?.let { "★ $it" })
                Text(facts.joinToString(" · "), style = LiquidTypography.footnote, color = colors.secondaryLabel, modifier = Modifier.padding(top = 4.dp))
                Text(all.genres.joinToString(), style = LiquidTypography.footnote, color = colors.secondaryLabel, modifier = Modifier.padding(top = 2.dp))
                Text(all.cast.take(4).joinToString(), style = LiquidTypography.footnote, color = colors.secondaryLabel, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (all.about.isNotBlank()) Text(all.about, style = LiquidTypography.subheadline, color = colors.label.copy(alpha = 0.86f), maxLines = 6, overflow = TextOverflow.Ellipsis)
        all.trailer?.let { LiquidButton(stringResource(R.string.cinema_trailer), icon = Icons.Rounded.PlayArrow, modifier = Modifier.fillMaxWidth(), onClick = { open(YouTubePlayer.watchPage(it)) }) }
        Text(stringResource(R.string.cinema_where), style = LiquidTypography.headline, color = colors.label)
        when {
            found is Load.Busy -> ActivityIndicator()
            all.where.isEmpty() -> Text(stringResource(if (found is Load.Failed) R.string.cinema_unreachable else R.string.cinema_where_nowhere), style = LiquidTypography.subheadline, color = colors.secondaryLabel)
            else -> {
                all.where.forEach { service ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Artwork(service.logo, Modifier.size(34.dp), shape = RoundedCornerShape(8.dp), placeholder = Icons.Rounded.Movie)
                        Text(service.name, style = LiquidTypography.body, color = colors.label, modifier = Modifier.weight(1f).padding(start = 12.dp))
                        Text(
                            stringResource(when (service.how) { "free", "ads" -> R.string.cinema_how_free; "rent" -> R.string.cinema_how_rent; "buy" -> R.string.cinema_how_buy; else -> R.string.cinema_how_subscription }),
                            style = LiquidTypography.footnote, color = colors.secondaryLabel,
                        )
                    }
                }
                all.link?.let { LiquidButton(stringResource(R.string.cinema_go_there), icon = Icons.Rounded.OpenInNew, tone = ButtonTone.Filled, modifier = Modifier.fillMaxWidth(), onClick = { open(Uri.parse(it)) }) }
            }
        }
        Text(stringResource(R.string.cinema_tmdb), style = LiquidTypography.caption1, color = colors.secondaryLabel)
    }
}
