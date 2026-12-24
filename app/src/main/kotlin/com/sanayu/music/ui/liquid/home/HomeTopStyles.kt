package com.sanayu.music.ui.liquid.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.sanayu.music.db.entities.RecSurface
import com.sanayu.music.db.entities.Song
import com.sanayu.music.home.ShortcutsSection
import com.sanayu.music.playback.queues.PlaybackOrigin
import com.sanayu.music.ui.liquid.ArtworkTones
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidActions
import com.sanayu.music.ui.liquid.rememberArtworkTones
import com.sanayu.music.ui.liquid.statusBarHeight
import com.sanayu.music.ui.utils.resize

@Composable
internal fun ListenNowTop(
    title: String,
    mix: List<Song>,
    fallback: List<Song>,
    activeId: String?,
    actions: LiquidActions,
) {
    val fromMix = mix.isNotEmpty()
    val songs = remember(mix, fallback) { (mix.ifEmpty { fallback }).distinctBy { it.id }.take(12) }
    if (songs.isEmpty()) return
    val origin = remember(fromMix) { if (fromMix) PlaybackOrigin(RecSurface.HomeMix) else null }
    CompactTop(glowFrom = songs.firstOrNull()?.thumbnailUrl) {
        HomeSectionTitle(title)
        HomeTrackGrid(items = songs, key = { it.id }) { song, index, modifier ->
            HomeTrackRow(
                songId = song.id,
                title = song.title,
                subtitle = song.artists.joinToString { it.name },
                artwork = song.thumbnailUrl?.resize(240, 240),
                isActive = song.id == activeId,
                onClick = { if (song.id == activeId) actions.togglePlayPause() else actions.playSongMix(title, songs, index, origin) },
                onLongClick = { actions.menu(song) },
                modifier = modifier,
            )
        }
    }
}

@Composable
internal fun HopInTop(title: String, section: ShortcutsSection, glowFrom: String?, actions: LiquidActions, headed: Boolean = true) {
    // The page already greeted: just the tiles.
    if (!headed) {
        Column(Modifier.fillMaxWidth()) {
            Spacer(Modifier.height(18.dp))
            ShortcutsRow(section, actions)
        }
        return
    }
    CompactTop(glowFrom = glowFrom) {
        HomeSectionTitle(title)
        ShortcutsRow(section, actions)
    }
}

@Composable
internal fun CompactTop(glowFrom: String?, content: @Composable () -> Unit) {
    val tones = rememberArtworkTones(glowFrom?.resize(120, 120), ArtworkTones(Color.Transparent, Color.Transparent, Color.Transparent, isMonochrome = true))
    val ground = Liquid.colors.background
    val vivid = tones.vivid
    val accent = tones.accent
    val monoScale = if (tones.isMonochrome) 0.55f else 1f
    Box(Modifier.fillMaxWidth()) {
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val maxDim = maxOf(w, h)
            val c1 = Offset(w * 0.22f, h * 0.16f)
            val r1 = maxDim * 0.92f
            drawCircle(
                brush = Brush.radialGradient(
                    0f to vivid.copy(alpha = vivid.alpha * 0.36f * monoScale),
                    0.55f to vivid.copy(alpha = vivid.alpha * 0.14f * monoScale),
                    1f to Color.Transparent,
                    center = c1,
                    radius = r1,
                ),
                radius = r1,
                center = c1,
            )
            val c2 = Offset(w * 0.88f, h * 0.30f)
            val r2 = maxDim * 0.80f
            drawCircle(
                brush = Brush.radialGradient(
                    0f to accent.copy(alpha = accent.alpha * 0.24f * monoScale),
                    0.55f to accent.copy(alpha = accent.alpha * 0.09f * monoScale),
                    1f to Color.Transparent,
                    center = c2,
                    radius = r2,
                ),
                radius = r2,
                center = c2,
            )
            drawRect(
                Brush.verticalGradient(
                    0.55f to Color.Transparent,
                    1f to ground,
                )
            )
        }
        Column(Modifier.fillMaxWidth()) {
            Spacer(Modifier.height(statusBarHeight() + 40.dp))
            content()
            Spacer(Modifier.height(6.dp))
        }
    }
}
