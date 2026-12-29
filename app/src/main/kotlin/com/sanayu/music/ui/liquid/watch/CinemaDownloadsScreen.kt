package com.sanayu.music.ui.liquid.watch

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.sanayu.music.R
import com.sanayu.music.cinema.Title
import com.sanayu.music.db.entities.CinemaDownload
import com.sanayu.music.ui.liquid.Artwork
import com.sanayu.music.ui.liquid.EmptyState
import com.sanayu.music.ui.liquid.LargeTitlePage
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidAlert
import com.sanayu.music.ui.liquid.LiquidBackButton
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.watch.CinemaDownloads
import com.sanayu.music.watch.CinemaPlayerActivity

/** What is kept on the phone and what is on its way. */
@Composable
fun CinemaDownloadsScreen(navController: NavController, viewModel: CinemaDownloadsViewModel = hiltViewModel()) {
    val all by viewModel.all.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val colors = Liquid.colors
    var removing by remember { mutableStateOf<CinemaDownload?>(null) }

    removing?.let { one ->
        LiquidAlert(
            title = stringResource(R.string.cinema_remove_download),
            message = one.titleName,
            confirmLabel = stringResource(R.string.delete),
            destructive = true,
            onConfirm = { viewModel.delete(one) },
            onDismiss = { removing = null },
        )
    }

    LargeTitlePage(stringResource(R.string.cinema_downloads), navigationButton = { LiquidBackButton(onClick = { navController.popBackStack() }) }) {
        val downloads = all ?: return@LargeTitlePage
        if (downloads.isEmpty()) {
            item(key = "none") { EmptyState(Icons.Rounded.Download, stringResource(R.string.cinema_no_downloads), stringResource(R.string.cinema_no_downloads_hint)) }
            return@LargeTitlePage
        }
        item(key = "space") {
            val used = downloads.sumOf { it.doneBytes.coerceAtLeast(if (it.state == CinemaDownload.DONE) it.bytes else 0) }
            val free = remember(downloads.size) { CinemaDownloads.freeBytes(context) }
            Text(
                stringResource(R.string.cinema_space, Formatter.formatShortFileSize(context, used), Formatter.formatShortFileSize(context, free)),
                style = LiquidTypography.footnote, color = colors.secondaryLabel, modifier = Modifier.padding(horizontal = PageMargin, vertical = 8.dp),
            )
        }
        items(downloads.sortedBy { it.state == CinemaDownload.DONE }, key = { it.titleId + "/" + it.episodeKey }, contentType = { "download" }) { one ->
            Row(
                Modifier.fillMaxWidth().clickable {
                    if (one.state == CinemaDownload.DONE) context.startActivity(CinemaPlayerActivity.intent(context, one.titleId, one.episodeKey)) else navController.openTitle(one.titleId)
                }.padding(start = PageMargin, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(Title(one.titleId, one.titleName).poster, Modifier.size(width = 58.dp, height = 78.dp), shape = PosterShape, placeholder = Icons.Rounded.Movie)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(one.titleName, style = LiquidTypography.body, color = colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (one.episodeName != one.titleName) Text(one.episodeName, style = LiquidTypography.footnote, color = colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(downloadLine(one), style = LiquidTypography.footnote, color = if (one.state == CinemaDownload.FAILED) colors.destructive else colors.secondaryLabel, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (one.state != CinemaDownload.DONE) ProgressLine(one.doneBytes, one.bytes, Modifier.padding(top = 6.dp))
                }
                when (one.state) {
                    CinemaDownload.DONE -> Unit
                    CinemaDownload.FAILED -> RowKey(Icons.Rounded.Refresh, stringResource(R.string.retry_button), colors.accent) { viewModel.change(one) }
                    CinemaDownload.PAUSED -> RowKey(Icons.Rounded.PlayArrow, stringResource(R.string.play), colors.accent) { viewModel.change(one) }
                    else -> RowKey(Icons.Rounded.Pause, stringResource(R.string.pause), colors.accent) { viewModel.change(one) }
                }
                RowKey(Icons.Rounded.Delete, stringResource(R.string.delete), colors.secondaryLabel) { removing = one }
            }
        }
    }
}

@Composable
private fun RowKey(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) =
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) { Icon(icon, label, tint = tint, modifier = Modifier.size(23.dp)) }
