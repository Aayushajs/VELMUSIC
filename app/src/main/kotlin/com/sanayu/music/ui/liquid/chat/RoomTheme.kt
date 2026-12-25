package com.sanayu.music.ui.liquid.chat

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sanayu.music.R
import com.sanayu.music.partner.sky
import com.sanayu.music.ui.liquid.ArtworkTones
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.PageMargin

/** A room's colours, chosen by anyone in it and the same for everyone. [id] is what the server keeps. */
enum class RoomTheme(val id: String, @param:StringRes val label: Int, deep: Long, vivid: Long) {
    Rose("rose", R.string.theme_rose, 0xFF4A1A30, 0xFFB43E68),
    Sunset("sunset", R.string.theme_sunset, 0xFF4A2216, 0xFFB8582F),
    Ocean("ocean", R.string.theme_ocean, 0xFF12304A, 0xFF1F6F9E),
    Forest("forest", R.string.theme_forest, 0xFF16352A, 0xFF2C7355),
    Lavender("lavender", R.string.theme_lavender, 0xFF2E2350, 0xFF6C55AE),
    Midnight("midnight", R.string.theme_midnight, 0xFF12141F, 0xFF2B3250);

    val tones = ArtworkTones(Color(deep), Color(vivid))

    companion object {
        /** Null for none, and for one a newer app knows and this one doesn't. */
        fun of(id: String?) = entries.firstOrNull { it.id == id }
    }
}

/** What a conversation is drawn in. The page is always dark, like Now Playing. */
@Immutable
class ChatLook(tones: ArtworkTones) {
    private val sky = tones.sky()
    val ground: Brush = Brush.verticalGradient(listOf(sky.first, sky.second))
    val foot: Color = sky.second

    /** One's own words: a pale tint with dark ink. */
    val mine: Color = lerp(tones.vivid, Color(0xFFFFF6EE), 0.86f)
    val mineInk: Color = lerp(tones.deep, Color(0xFF1C1218), 0.45f)

    /** Everyone else's: the page's own colour a shade lighter. */
    val theirs: Color = lerp(sky.first, Color.White, 0.14f)
    val theirsInk: Color = Color.White
    val field: Color = lerp(sky.second, Color.White, 0.16f)
}

@Composable
fun rememberChatLook(tones: ArtworkTones): ChatLook = remember(tones) { ChatLook(tones) }

/** The colours to choose from. [extra] is shown under them. */
@Composable
fun ColumnScope.ThemeSheet(current: String?, @StringRes caption: Int, onPick: (String?) -> Unit, extra: @Composable () -> Unit = {}) {
    val colors = Liquid.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 6.dp, bottom = 24.dp)) {
        Text(stringResource(R.string.theme_title), style = LiquidTypography.title3, color = colors.label)
        Text(stringResource(caption), style = LiquidTypography.footnote, color = colors.secondaryLabel, modifier = Modifier.padding(top = 2.dp, bottom = 14.dp))
        (listOf<RoomTheme?>(null) + RoomTheme.entries).chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { theme -> ThemeTile(theme, RoomTheme.of(current) == theme, Modifier.weight(1f)) { onPick(theme?.id) } }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        extra()
    }
}

@Composable
private fun ThemeTile(theme: RoomTheme?, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val look = remember(theme) { ChatLook(theme?.tones ?: ArtworkTones(Color(0xFF2C2A3A), Color(0xFF6A5A78))) }
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier
            .height(96.dp)
            .clip(shape)
            .background(look.ground)
            .then(if (selected) Modifier.border(2.5.dp, Color.White, shape) else Modifier)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(12.dp),
    ) {
        Box(Modifier.size(width = 58.dp, height = 14.dp).clip(RoundedCornerShape(7.dp)).background(look.theirs))
        Spacer(Modifier.height(5.dp))
        Box(Modifier.align(Alignment.End).size(width = 46.dp, height = 14.dp).clip(RoundedCornerShape(7.dp)).background(look.mine))
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(theme?.label ?: R.string.theme_song), style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1, modifier = Modifier.weight(1f))
            if (selected) {
                Spacer(Modifier.width(6.dp))
                Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }
}
