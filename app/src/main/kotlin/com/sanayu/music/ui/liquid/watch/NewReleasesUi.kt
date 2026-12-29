package com.sanayu.music.ui.liquid.watch

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sanayu.music.R
import com.sanayu.music.cinema.Release
import com.sanayu.music.ui.component.LocalMenuState
import com.sanayu.music.ui.liquid.ActivityIndicator
import com.sanayu.music.ui.liquid.Artwork
import com.sanayu.music.ui.liquid.ButtonTone
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.ui.liquid.ScopeCapsule
import com.sanayu.music.ui.liquid.SectionHeader
import com.sanayu.music.ui.liquid.Spacing
import com.sanayu.music.watch.NewReleases

internal val NewReleases.Row.label: Int
    get() = when (this) {
        NewReleases.Row.TopFilms -> R.string.cinema_top_films
        NewReleases.Row.TopHindi -> R.string.cinema_top_hindi
        NewReleases.Row.SeriesHindi -> R.string.cinema_series_hindi
        NewReleases.Row.SeriesEnglish -> R.string.cinema_series_english
    }

private val Release.Facts.credit: Int
    get() = when (this) {
        Release.Facts.Apple -> R.string.cinema_apple
        Release.Facts.TvMaze -> R.string.cinema_tvmaze
    }

private val Release.Facts.open: Int
    get() = when (this) {
        Release.Facts.Apple -> R.string.cinema_open_apple
        Release.Facts.TvMaze -> R.string.cinema_open_tvmaze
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
                            stringResource(when (service.how) { "rent" -> R.string.cinema_how_rent; "buy" -> R.string.cinema_how_buy; else -> R.string.cinema_how_unknown }),
                            style = LiquidTypography.footnote, color = colors.secondaryLabel,
                        )
                    }
                }
            }
        }
        // Who has it may be unknown while its page is not.
        all.link?.takeIf { found !is Load.Busy }?.let { LiquidButton(stringResource(all.facts.open), icon = Icons.Rounded.OpenInNew, tone = ButtonTone.Filled, modifier = Modifier.fillMaxWidth(), onClick = { open(Uri.parse(it)) }) }
        if (all.episodes.isNotEmpty()) Airings(all)
        Text(stringResource(all.facts.credit), style = LiquidTypography.caption1, color = colors.secondaryLabel)
    }
}

/** Every episode there is of a series, one season at a time, the newest first. */
@Composable
private fun Airings(release: Release) {
    val colors = Liquid.colors
    val seasons = release.seasons
    var season by remember(release.id) { mutableStateOf(seasons.last()) }
    Text(stringResource(R.string.cinema_episodes_title), style = LiquidTypography.headline, color = colors.label)
    if (seasons.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        seasons.asReversed().forEach { one -> ScopeCapsule(stringResource(R.string.cinema_season, one), selected = one == season, onClick = { season = one }) }
    }
    release.episodes.filter { it.season == season }.forEach { one ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(listOfNotNull(one.number?.toString(), one.name.ifEmpty { null }).joinToString(" · "), style = LiquidTypography.subheadline, color = colors.label, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(one.date.orEmpty(), style = LiquidTypography.caption1, color = colors.secondaryLabel, modifier = Modifier.padding(start = 12.dp))
        }
    }
}
