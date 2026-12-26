package com.sanayu.music.ui.liquid.watch

import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sanayu.music.R
import com.sanayu.music.ui.component.LocalMenuState
import com.sanayu.music.ui.liquid.ActivityIndicator
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidAlert
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.ui.liquid.SectionHeader
import com.sanayu.music.watch.CinemaPlayerActivity
import com.sanayu.music.watch.LocalVideo
import com.sanayu.music.watch.media

/** Video files on this phone: they play like any other film, and can be watched together. */
@Composable
internal fun OwnFilms(viewModel: CinemaViewModel) {
    val context = LocalContext.current
    val sheet = LocalMenuState.current
    val films by viewModel.own.collectAsStateWithLifecycle()
    var removing by remember { mutableStateOf<LocalVideo?>(null) }
    fun play(film: LocalVideo) = context.startActivity(CinemaPlayerActivity.intent(context, film.details().title.id))
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.take(uri) { film -> if (film != null) play(film) else Toast.makeText(context, R.string.cinema_own_failed, Toast.LENGTH_LONG).show() }
    }
    removing?.let { film ->
        LiquidAlert(
            title = film.name,
            message = stringResource(if (film.given) R.string.cinema_own_delete_message else R.string.cinema_own_remove_message),
            confirmLabel = stringResource(R.string.cinema_forget),
            destructive = true,
            onConfirm = { viewModel.forget(film) },
            onDismiss = { removing = null },
        )
    }
    Column {
        SectionHeader(stringResource(R.string.cinema_own), top = 22.dp)
        Line(Icons.Rounded.FolderOpen, stringResource(R.string.cinema_own_add), stringResource(R.string.cinema_own_hint), busy = viewModel.opening) { pick.launch(arrayOf("video/*")) }
        films.take(SHOWN).forEach { film ->
            val facts = listOfNotNull(film.durationMs.takeIf { it > 0 }?.let(::clock), Formatter.formatShortFileSize(context, film.bytes))
            Line(Icons.Rounded.Movie, film.name, facts.joinToString(" · ")) {
                sheet.show { Choices(film, onPlay = { sheet.dismiss(); play(film) }, onTogether = { sheet.show { WatchTogetherSheet(film.details().let { it.media(it.episodes.single()) }, sheet::dismiss) } }, onRemove = { sheet.dismiss(); removing = film }) }
            }
        }
    }
}

private const val SHOWN = 8

@Composable
private fun ColumnScope.Choices(film: LocalVideo, onPlay: () -> Unit, onTogether: () -> Unit, onRemove: () -> Unit) {
    Text(film.name, style = LiquidTypography.headline, color = Liquid.colors.label, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = PageMargin, vertical = 6.dp))
    Line(Icons.Rounded.PlayArrow, stringResource(R.string.play), onClick = onPlay)
    Line(Icons.Rounded.Group, stringResource(R.string.cinema_together), onClick = onTogether)
    Line(Icons.Rounded.Delete, stringResource(R.string.cinema_forget), onClick = onRemove)
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun Line(icon: ImageVector, name: String, about: String = "", busy: Boolean = false, onClick: () -> Unit) {
    val colors = Liquid.colors
    Row(Modifier.fillMaxWidth().clickable(enabled = !busy, onClick = onClick).padding(horizontal = PageMargin, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(13.dp)).background(colors.tertiaryFill), contentAlignment = Alignment.Center) {
            if (busy) ActivityIndicator(size = 20.dp) else Icon(icon, null, tint = colors.accent, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f).padding(start = 13.dp)) {
            Text(name, style = LiquidTypography.body, color = colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (about.isNotEmpty()) Text(about, style = LiquidTypography.footnote, color = colors.secondaryLabel, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
