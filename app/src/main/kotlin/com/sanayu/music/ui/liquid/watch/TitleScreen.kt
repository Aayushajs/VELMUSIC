package com.sanayu.music.ui.liquid.watch

import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.sanayu.music.R
import com.sanayu.music.cinema.Episode
import com.sanayu.music.cinema.Quality
import com.sanayu.music.cinema.Source
import com.sanayu.music.cinema.TitleDetails
import com.sanayu.music.cinema.VideoFile
import com.sanayu.music.cinema.pick
import com.sanayu.music.db.entities.CinemaDownload
import com.sanayu.music.db.entities.CinemaProgress
import com.sanayu.music.network.connectionShared
import com.sanayu.music.ui.component.LocalMenuState
import com.sanayu.music.ui.component.backdrop.backdrops.layerBackdrop
import com.sanayu.music.ui.liquid.Artwork
import com.sanayu.music.ui.liquid.ButtonTone
import com.sanayu.music.ui.liquid.DetailTopBar
import com.sanayu.music.ui.liquid.GlassIconButton
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidAlert
import com.sanayu.music.ui.liquid.LiquidBackButton
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.ui.liquid.ScopeCapsule
import com.sanayu.music.ui.liquid.SectionHeader
import com.sanayu.music.ui.liquid.SkeletonBlock
import com.sanayu.music.ui.liquid.Spacing
import com.sanayu.music.ui.liquid.liquidBottomPadding
import com.sanayu.music.ui.liquid.rememberLiquidBackdrop
import com.sanayu.music.ui.liquid.rememberRowHighlight
import com.sanayu.music.watch.CinemaDownloads
import com.sanayu.music.watch.CinemaPlayerActivity
import com.sanayu.music.watch.media
import com.sanayu.music.watch.CinemaRepository

@Composable
internal fun Episode.label(): String = when {
    season != null && number != null -> stringResource(R.string.cinema_season_episode, season!!, number!!) + " · " + name
    number != null -> "$number · $name"
    else -> name
}

/** One film or series: what it is, its episodes, and everything that can be done with it. */
@Composable
fun TitleScreen(navController: NavController, viewModel: TitleViewModel = hiltViewModel()) {
    when (val details = viewModel.details) {
        is Load.Ready -> TitlePage(details.value, viewModel, navController)
        else -> Box(Modifier.fillMaxSize().background(Liquid.colors.background)) {
            if (details is Load.Busy) Column {
                SkeletonBlock(Modifier.fillMaxWidth().aspectRatio(4f / 3f), RoundedCornerShape(0.dp))
                SkeletonBlock(Modifier.padding(start = PageMargin, top = 20.dp).size(240.dp, 28.dp))
                SkeletonBlock(Modifier.padding(start = PageMargin, top = 12.dp).size(150.dp, 14.dp))
                SkeletonBlock(Modifier.padding(PageMargin).fillMaxWidth().height(48.dp), RoundedCornerShape(24.dp))
            } else Box(Modifier.align(Alignment.Center)) { Failure(viewModel::load) }
            LiquidBackButton(onClick = { navController.popBackStack() }, modifier = Modifier.padding(start = 14.dp, top = com.sanayu.music.ui.liquid.statusBarHeight() + 4.dp))
        }
    }
}

@Composable
private fun TitlePage(details: TitleDetails, viewModel: TitleViewModel, navController: NavController) {
    val colors = Liquid.colors
    val context = LocalContext.current
    val sheet = LocalMenuState.current
    val saved by viewModel.saved.collectAsStateWithLifecycle()
    val favorite by viewModel.favorite.collectAsStateWithLifecycle()
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    val kept by viewModel.kept.collectAsStateWithLifecycle()
    val connection by context.connectionShared().collectAsStateWithLifecycle()
    val state = rememberLazyListState()
    val backdrop = rememberLiquidBackdrop(colors.background)
    val scrolled by remember { derivedStateOf { if (state.firstVisibleItemIndex > 0) 1f else (state.firstVisibleItemScrollOffset / 500f).coerceIn(0f, 1f) } }
    val title = details.title
    val keeps = title.keeps
    // Only what YouTube shows is a page there; everything else is a file with a licence, kept or not.
    val onYouTube = title.source == Source.YouTube || title.source == Source.YouTubeSeries
    val seasons = remember(details) { details.episodes.mapNotNull { it.season }.distinct().sorted() }
    // The episode to go on with: the one left in the middle, else the one after the last that was seen.
    val next = remember(details, progress) { nextOf(details, progress) }
    var season by rememberSaveable(title.id) { mutableStateOf<Int?>(null) }
    val shownSeason = season ?: next?.season ?: seasons.firstOrNull()
    val episodes = if (seasons.size > 1) details.episodes.filter { it.season == shownSeason } else details.episodes
    var removing by remember { mutableStateOf<CinemaDownload?>(null) }

    fun play(episode: Episode) = context.startActivity(CinemaPlayerActivity.intent(context, title.id, episode.key))
    fun keep(episode: Episode) {
        val here = kept[episode.key]
        when {
            here == null -> if (episode.files.size == 1 && !connection.metered) viewModel.download(episode, episode.files.first())
            else sheet.show { QualitySheet(episode, connection.metered) { file -> viewModel.download(episode, file); sheet.dismiss() } }
            here.state == CinemaDownload.DONE -> removing = here
            else -> viewModel.change(here)
        }
    }

    removing?.let { one ->
        LiquidAlert(
            title = stringResource(R.string.cinema_remove_download),
            message = one.episodeName,
            confirmLabel = stringResource(R.string.delete),
            destructive = true,
            onConfirm = { viewModel.delete(one) },
            onDismiss = { removing = null },
        )
    }

    Box(Modifier.fillMaxSize().background(colors.background)) {
        LazyColumn(state = state, modifier = Modifier.fillMaxSize().layerBackdrop(backdrop), contentPadding = PaddingValues(bottom = liquidBottomPadding())) {
            item(key = "head") {
                Box(Modifier.fillMaxWidth().aspectRatio(4f / 3.2f)) {
                    Artwork(title.backdrop ?: title.poster, Modifier.fillMaxSize(), shape = RoundedCornerShape(0.dp), placeholder = Icons.Rounded.Movie, hairline = false)
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.25f), 0.5f to Color.Transparent, 1f to colors.background)))
                    Column(Modifier.align(Alignment.BottomStart).padding(horizontal = PageMargin)) {
                        Text(title.name, style = LiquidTypography.title1, color = colors.label, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        val facts = listOfNotNull(
                            title.year?.toString(),
                            title.rating?.takeIf { it > 0.0 }?.let { stringResource(R.string.cinema_rating, it) },
                            if (details.isSeries) pluralStringResource(R.plurals.cinema_episodes, details.episodes.size, details.episodes.size)
                            else details.episodes.firstOrNull()?.durationMs?.takeIf { it > 0 }?.let { stringResource(R.string.cinema_minutes, (it / 60_000).toInt().coerceAtLeast(1)) },
                            details.episodes.maxOfOrNull { e -> e.files.maxOfOrNull { it.quality } ?: Quality.Low }?.label?.takeIf { !onYouTube },
                            stringResource(R.string.cinema_has_subtitles).takeIf { details.episodes.any { it.subtitles.isNotEmpty() } },
                        )
                        Text(facts.joinToString(" · "), style = LiquidTypography.subheadline, color = colors.secondaryLabel, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            item(key = "actions") {
                Column(Modifier.padding(horizontal = PageMargin, vertical = Spacing.Page), verticalArrangement = Arrangement.spacedBy(Spacing.Gap)) {
                    val at = next?.let { progress[it.key] }?.takeIf { !it.finished }
                    LiquidButton(
                        text = when {
                            next == null -> stringResource(R.string.cinema_not_playable)
                            details.isSeries -> stringResource(if (at != null) R.string.cinema_resume_episode else R.string.cinema_play_episode, next.label())
                            at != null -> stringResource(R.string.cinema_resume)
                            else -> stringResource(R.string.play)
                        },
                        icon = Icons.Rounded.PlayArrow,
                        tone = ButtonTone.Filled,
                        enabled = next != null,
                        onClick = { next?.let(::play) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (at != null) ProgressLine(at.positionMs, at.durationMs)
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Gap)) {
                        if (next != null) LiquidButton(
                            stringResource(R.string.cinema_together_short), icon = Icons.Rounded.Group, modifier = Modifier.weight(1f),
                            onClick = { sheet.show { WatchTogetherSheet(details.media(next), onDone = sheet::dismiss) } },
                        )
                        if (keeps && !details.isSeries && next != null) DownloadButton(kept[next.key], Modifier.weight(1f)) { keep(next) }
                    }
                }
            }
            if (details.description.isNotBlank()) item(key = "about") {
                var open by rememberSaveable { mutableStateOf(false) }
                Text(
                    details.description, style = LiquidTypography.subheadline, color = colors.label.copy(alpha = 0.86f),
                    maxLines = if (open) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().clickable(null, null) { open = !open }.padding(horizontal = PageMargin),
                )
            }
            if (details.isSeries) {
                item(key = "episodes") {
                    SectionHeader(stringResource(R.string.cinema_episodes_title), top = 22.dp, trailing = if (!keeps) null else ({
                        LiquidButton(stringResource(R.string.cinema_download_all), icon = Icons.Rounded.Download, height = 36.dp, onClick = {
                            sheet.show {
                                SeasonSheet(episodes, connection.metered) { wanted ->
                                    viewModel.downloadAll(episodes) { it.pick(wanted) }
                                    sheet.dismiss()
                                }
                            }
                        })
                    }))
                    if (seasons.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = PageMargin).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        seasons.forEach { one -> ScopeCapsule(stringResource(R.string.cinema_season, one), selected = one == shownSeason, onClick = { season = one }) }
                    }
                }
                items(episodes, key = { "e" + it.key }, contentType = { "episode" }) { episode ->
                    EpisodeRow(
                        episode = episode,
                        progress = progress[episode.key],
                        download = kept[episode.key],
                        onPlay = { play(episode) },
                        onToggleWatched = { viewModel.toggleEpisodeWatched(episode) },
                        onKeep = if (keeps) ({ keep(episode) }) else null,
                    )
                }
            }
            if (viewModel.similar.isNotEmpty()) item(key = "similar") { PosterShelf(stringResource(R.string.cinema_similar), viewModel.similar, navController) }
            item(key = "licence") {
                Column(Modifier.fillMaxWidth().clickable { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(title.page))) }.padding(horizontal = PageMargin, vertical = Spacing.Section)) {
                    if (!onYouTube && details.creator.isNotBlank()) Text(stringResource(R.string.cinema_by, details.creator), style = LiquidTypography.footnote, color = colors.secondaryLabel)
                    if (onYouTube || title.licence.isNotBlank()) Text(if (onYouTube) stringResource(R.string.cinema_shown_by, title.by) else stringResource(R.string.cinema_licence, title.licence), style = LiquidTypography.footnote, color = colors.secondaryLabel)
                    Text(stringResource(
                        when (title.source) {
                            Source.Wikimedia -> R.string.cinema_open_wikimedia
                            Source.Blender -> R.string.cinema_open_blender
                            Source.YouTube, Source.YouTubeSeries -> R.string.cinema_open_youtube
                            else -> R.string.cinema_open_source
                        },
                    ), style = LiquidTypography.footnote.copy(fontWeight = FontWeight.SemiBold), color = colors.accent, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        DetailTopBar(backdrop, title.name, onBack = { navController.popBackStack() }, titleAlpha = { scrolled }, edgeBackdrop = backdrop) {
            GlassIconButton(
                if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, onClick = viewModel::toggleFavorite,
                contentDescription = stringResource(if (favorite) R.string.cinema_unfavorite else R.string.cinema_favorite),
            )
            GlassIconButton(
                if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, onClick = viewModel::toggleSaved,
                contentDescription = stringResource(if (saved) R.string.cinema_unsave else R.string.cinema_save),
            )
            GlassIconButton(Icons.Rounded.IosShare, onClick = {
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${title.name}\n${title.page}"), null))
            }, contentDescription = stringResource(R.string.share))
        }
    }
}

internal fun nextOf(details: TitleDetails, progress: Map<String, CinemaProgress>): Episode? {
    val playable = details.episodes.filter { it.files.isNotEmpty() }
    val last = progress.values.maxByOrNull { it.watchedAt } ?: return playable.firstOrNull()
    val episode = playable.firstOrNull { it.key == last.episodeKey } ?: return playable.firstOrNull()
    return if (last.finished) details.after(episode)?.takeIf { it.files.isNotEmpty() } ?: playable.first() else episode
}

@Composable
private fun DownloadButton(download: CinemaDownload?, modifier: Modifier, onClick: () -> Unit) = LiquidButton(
    text = when (download?.state) {
        null -> stringResource(R.string.cinema_download)
        CinemaDownload.DONE -> stringResource(R.string.cinema_on_phone)
        CinemaDownload.FAILED -> stringResource(R.string.retry_button)
        CinemaDownload.PAUSED -> stringResource(R.string.cinema_paused)
        else -> if (download.bytes > 0) "${download.doneBytes * 100 / download.bytes} %" else stringResource(R.string.cinema_waiting)
    },
    icon = download.icon(), onClick = onClick, modifier = modifier,
)

private fun CinemaDownload?.icon() = when (this?.state) {
    null, CinemaDownload.PAUSED -> Icons.Rounded.Download
    CinemaDownload.DONE -> Icons.Rounded.CheckCircle
    CinemaDownload.FAILED -> Icons.Rounded.ErrorOutline
    else -> Icons.Rounded.Pause
}

@Composable
private fun EpisodeRow(
    episode: Episode,
    progress: CinemaProgress?,
    download: CinemaDownload?,
    onPlay: () -> Unit,
    onToggleWatched: () -> Unit,
    onKeep: (() -> Unit)?,
) {
    val colors = Liquid.colors
    val seen = progress?.finished == true
    Row(
        Modifier.fillMaxWidth().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, rememberRowHighlight(), enabled = episode.files.isNotEmpty(), onClick = onPlay)
            .padding(start = PageMargin, end = 6.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!episode.thumbnail.isNullOrBlank()) {
            Artwork(
                episode.thumbnail!!,
                Modifier.width(96.dp).aspectRatio(16f / 9f),
                shape = RoundedCornerShape(8.dp),
                placeholder = Icons.Rounded.Movie,
                contentDescription = null,
            )
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(episode.label(), style = LiquidTypography.body, color = if (seen) colors.secondaryLabel else colors.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (episode.description.isNotBlank()) {
                Text(episode.description, style = LiquidTypography.caption1, color = colors.secondaryLabel, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
            val facts = listOfNotNull(
                episode.durationMs.takeIf { it > 0 }?.let { stringResource(R.string.cinema_minutes, (it / 60_000).toInt().coerceAtLeast(1)) },
                stringResource(R.string.cinema_seen).takeIf { seen },
                download?.let { downloadLine(it) },
            )
            if (facts.isNotEmpty()) Text(facts.joinToString(" · "), style = LiquidTypography.footnote, color = colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (progress != null && !seen) ProgressLine(progress.positionMs, progress.durationMs, Modifier.padding(top = 6.dp).width(140.dp))
        }
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(50)).clickable(onClick = onToggleWatched), contentAlignment = Alignment.Center) {
            Icon(
                if (seen) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = stringResource(if (seen) R.string.cinema_mark_unwatched else R.string.cinema_mark_watched),
                tint = if (seen) colors.accent else colors.secondaryLabel,
                modifier = Modifier.size(21.dp),
            )
        }
        if (onKeep != null) Box(Modifier.size(44.dp).clip(RoundedCornerShape(50)).clickable(onClick = onKeep), contentAlignment = Alignment.Center) {
            Icon(download.icon(), stringResource(R.string.cinema_download), tint = if (download?.state == CinemaDownload.DONE) colors.accent else colors.secondaryLabel, modifier = Modifier.size(22.dp))
        }
    }
}

/** How a download stands, in a few words. */
@Composable
internal fun downloadLine(download: CinemaDownload): String {
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    return when (download.state) {
        CinemaDownload.DONE -> "${download.quality} · ${size(download.bytes)}"
        CinemaDownload.QUEUED -> stringResource(R.string.cinema_waiting)
        CinemaDownload.PAUSED -> stringResource(R.string.cinema_paused) + " · ${size(download.doneBytes)}"
        CinemaDownload.FAILED -> stringResource(
            when (download.problem) {
                CinemaDownload.NO_SPACE -> R.string.cinema_no_space
                CinemaDownload.DAMAGED -> R.string.cinema_damaged
                CinemaDownload.GONE -> R.string.cinema_gone
                else -> R.string.cinema_no_network
            },
        )
        else -> if (download.bytes > 0) stringResource(R.string.cinema_of, size(download.doneBytes), size(download.bytes)) else size(download.doneBytes)
    }
}

@Composable
private fun ColumnScope.SheetHead(title: String, note: String?) {
    Text(title, style = LiquidTypography.title3, color = Liquid.colors.label, modifier = Modifier.padding(horizontal = PageMargin, vertical = 4.dp))
    if (note != null) Text(note, style = LiquidTypography.footnote, color = Liquid.colors.secondaryLabel, modifier = Modifier.padding(horizontal = PageMargin))
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun Choice(label: String, detail: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = PageMargin, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = LiquidTypography.body, color = Liquid.colors.label, modifier = Modifier.weight(1f))
        Text(detail, style = LiquidTypography.subheadline, color = Liquid.colors.secondaryLabel)
    }
}

@Composable
private fun storageNote(metered: Boolean): String {
    val context = LocalContext.current
    val free = remember { Formatter.formatShortFileSize(context, CinemaDownloads.freeBytes(context)) }
    val room = stringResource(R.string.cinema_free_space, free)
    return if (metered) stringResource(R.string.cinema_mobile_data) + " " + room else room
}

@Composable
private fun ColumnScope.QualitySheet(episode: Episode, metered: Boolean, onPick: (VideoFile) -> Unit) {
    val context = LocalContext.current
    SheetHead(stringResource(R.string.cinema_choose_quality), storageNote(metered))
    // Two files of one size differ only in how they were made: the smaller will do.
    val sizes = remember(episode) { episode.files.groupBy { it.quality }.map { (_, all) -> all.minBy { if (it.bytes > 0) it.bytes else Long.MAX_VALUE } }.sortedByDescending { it.quality } }
    sizes.forEach { file -> Choice(file.quality.label, if (file.bytes > 0) Formatter.formatShortFileSize(context, file.bytes) else "") { onPick(file) } }
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun ColumnScope.SeasonSheet(episodes: List<Episode>, metered: Boolean, onPick: (Quality) -> Unit) {
    val context = LocalContext.current
    SheetHead(stringResource(R.string.cinema_choose_quality), storageNote(metered))
    val sizes = remember(episodes) { episodes.flatMap { it.files }.map { it.quality }.distinct().sortedDescending() }
    sizes.forEach { quality ->
        val bytes = remember(quality) { episodes.sumOf { it.pick(quality)?.bytes ?: 0 } }
        Choice(quality.label, if (bytes > 0) Formatter.formatShortFileSize(context, bytes) else "") { onPick(quality) }
    }
    Spacer(Modifier.height(16.dp))
}
