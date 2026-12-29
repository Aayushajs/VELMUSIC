package com.sanayu.music.ui.liquid.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.sanayu.music.LocalDatabase
import com.sanayu.music.R
import com.sanayu.music.avatar.Avatar
import com.sanayu.music.avatar.AvatarFace
import com.sanayu.music.avatar.myAvatar
import com.sanayu.music.constants.AccountEmailKey
import com.sanayu.music.constants.AccountNameKey
import com.sanayu.music.db.entities.Song
import com.sanayu.music.ui.liquid.Artwork
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.MediaTile
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.ui.liquid.appearance.rememberReducedMotion
import com.sanayu.music.ui.liquid.rememberLiquidActions
import com.sanayu.music.ui.liquid.rememberRowHighlight
import com.sanayu.music.ui.liquid.stats.StatsPage
import com.sanayu.music.ui.theme.pressScale
import com.sanayu.music.utils.rememberPreference

@Composable
private fun recentTracks(limit: Int): List<Song> {
    val database = LocalDatabase.current
    val tracks by remember(database, limit) {
        database.libraryDao.recentHistory(limit)
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    return tracks
}

@Composable
private fun Identity(imageUrl: String?, compact: Boolean, modifier: Modifier = Modifier) {
    val name by rememberPreference(AccountNameKey, "")
    val email by rememberPreference(AccountEmailKey, "")
    val colors = Liquid.colors
    val context = LocalContext.current
    val face by remember(context) { context.myAvatar }.collectAsStateWithLifecycle(initialValue = null)
    val avatar = remember(face) { Avatar.of(face) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (avatar != null) AvatarFace(avatar, Modifier.size(if (compact) 46.dp else 64.dp).clip(CircleShape))
        else Artwork(
            model = imageUrl,
            modifier = Modifier.size(if (compact) 46.dp else 64.dp),
            shape = CircleShape,
            placeholder = Icons.Rounded.Person,
            scaleCorners = false,
        )
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                if (compact) stringResource(R.string.sanayu_your_profile)
                else name.trim().ifBlank { stringResource(R.string.sanayu_profile_guest) },
                style = if (compact) LiquidTypography.headline else LiquidTypography.title2,
                color = colors.label,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (compact) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.sanayu_profile_link),
                        style = LiquidTypography.footnote,
                        color = colors.secondaryLabel,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(16.dp), tint = colors.secondaryLabel)
                }
            } else if (email.isNotBlank()) {
                Text(email, style = LiquidTypography.subheadline, color = colors.secondaryLabel,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun ListenerCard(imageUrl: String?, onClick: () -> Unit) {
    val colors = Liquid.colors
    val interaction = remember { MutableInteractionSource() }
    val covers = recentTracks(9).mapNotNull { it.thumbnailUrl }.distinct().take(3)
    val reduced = rememberReducedMotion()
    val reveal = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(covers.isNotEmpty(), reduced) {
        if (reduced) reveal.snapTo(1f)
        else if (covers.isNotEmpty()) reveal.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 280f))
    }
    Row(
        Modifier.padding(horizontal = SettingsCardMargin).padding(top = 12.dp)
            .fillMaxWidth().pressScale(interaction, 0.975f).clip(RoundedCornerShape(24.dp))
            .background(colors.secondaryGroupedBackground)
            .background(Brush.linearGradient(listOf(colors.accent.copy(alpha = 0.19f), colors.accent.copy(alpha = 0.025f))))
            .clickable(interactionSource = interaction, indication = rememberRowHighlight(), role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Identity(imageUrl, compact = true, modifier = Modifier.weight(1f))
        if (covers.isNotEmpty()) {
            Box(Modifier.fillMaxWidth(0.30f).height(76.dp), contentAlignment = Alignment.Center) {
                covers.indices.reversed().forEach { index ->
                    val offset = index - (covers.size - 1) / 2f
                    Artwork(
                        model = covers[index],
                        modifier = Modifier.fillMaxWidth(0.71f).aspectRatio(1f).graphicsLayer {
                            val p = reveal.value
                            rotationZ = offset * 10f * p
                            translationX = offset * size.width * 0.24f * p
                            translationY = (1f - p) * size.height * 0.2f
                            alpha = p.coerceIn(0f, 1f)
                        },
                        shape = RoundedCornerShape(10.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun ListenerProfileScreen(navController: NavController, imageUrl: String?) {
    val actions = rememberLiquidActions(navController) ?: return
    StatsPage(
        database = LocalDatabase.current,
        onBack = { navController.navigateUp() },
        onPlay = { songs, index, title -> actions.playSongs(title, songs, index) },
        onMenu = { actions.menu(it) },
        profileHeader = {
            val context = LocalContext.current
            val recent = recentTracks(12)
            val title = stringResource(R.string.liquid_recently_played)
            Column(Modifier.fillMaxWidth()) {
                Identity(imageUrl, compact = false, modifier = Modifier.padding(horizontal = PageMargin).padding(top = 14.dp))
                val face by remember(context) { context.myAvatar }.collectAsStateWithLifecycle(initialValue = null)
                LiquidButton(
                    text = stringResource(if (face == null) R.string.avatar_make else R.string.avatar_edit),
                    icon = Icons.Rounded.Face,
                    height = 44.dp,
                    onClick = { navController.navigate("avatar") },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 14.dp),
                )
                if (recent.isNotEmpty()) {
                    Text(title, style = LiquidTypography.title2, color = Liquid.colors.label,
                        modifier = Modifier.padding(horizontal = PageMargin).padding(top = 26.dp, bottom = 12.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        itemsIndexed(recent, key = { _, song -> song.id }) { index, song ->
                            MediaTile(
                                title = song.title,
                                subtitle = song.artists.joinToString { it.name },
                                artwork = song.thumbnailUrl,
                                width = 124.dp,
                                songId = song.id,
                                onClick = { actions.playSongs(title, recent, index) },
                                onLongClick = { actions.menu(song) },
                            )
                        }
                    }
                }
            }
        },
    )
}
