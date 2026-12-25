package com.sanayu.music.ui.liquid.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.stringPreferencesKey
import com.sanayu.music.R
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.utils.rememberPreference
import kotlinx.coroutines.launch

private val RecentEmojiKey = stringPreferencesKey("chatRecentEmoji")
private const val MaxRecent = 24

/** [recent] with [emoji] moved to the front. */
internal fun usedNow(recent: List<String>, emoji: String): List<String> = (listOf(emoji) + (recent - emoji)).take(MaxRecent)

/** Every emoji by kind, the ones used lately first. */
@Composable
internal fun EmojiGrid(modifier: Modifier = Modifier, onDelete: (() -> Unit)? = null, onPick: (String) -> Unit) {
    val colors = Liquid.colors
    val scope = rememberCoroutineScope()
    var saved by rememberPreference(RecentEmojiKey, "")
    // Kept as it was when the grid opened: nothing moves under a finger that is picking several.
    val recent = remember { saved.split(' ').filter { it.isNotEmpty() } }
    val grid = rememberLazyGridState()
    // Where each kind starts, counting its heading.
    val starts = remember(recent) {
        var at = if (recent.isEmpty()) 0 else recent.size + 1
        EmojiGroup.entries.map { group -> at.also { at += group.emoji.size + 1 } }
    }
    fun pick(emoji: String) {
        saved = usedNow(saved.split(' ').filter { it.isNotEmpty() }, emoji).joinToString(" ")
        onPick(emoji)
    }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceAround) {
                if (recent.isNotEmpty()) Tab({ scope.launch { grid.scrollToItem(0) } }) { Icon(Icons.Rounded.Schedule, stringResource(R.string.emoji_recent), tint = colors.secondaryLabel, modifier = Modifier.size(22.dp)) }
                EmojiGroup.entries.forEachIndexed { i, group ->
                    val label = stringResource(group.label)
                    Tab({ scope.launch { grid.scrollToItem(starts[i]) } }, label) { Text(group.sign, fontSize = 20.sp) }
                }
            }
            if (onDelete != null) Tab(onDelete) { Icon(Icons.AutoMirrored.Rounded.Backspace, stringResource(R.string.emoji_backspace), tint = colors.secondaryLabel, modifier = Modifier.size(22.dp)) }
        }
        LazyVerticalGrid(GridCells.Adaptive(44.dp), Modifier.weight(1f).fillMaxWidth(), grid, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
            if (recent.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { Heading(stringResource(R.string.emoji_recent)) }
                items(recent) { Key(it) { pick(it) } }
            }
            EmojiGroup.entries.forEach { group ->
                item(span = { GridItemSpan(maxLineSpan) }) { Heading(stringResource(group.label)) }
                items(group.emoji) { Key(it) { pick(it) } }
            }
        }
    }
}

@Composable
private fun Tab(onClick: () -> Unit, label: String? = null, content: @Composable () -> Unit) {
    Box(Modifier.size(width = 42.dp, height = 46.dp).clip(CircleShape).clickable(onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = LiquidTypography.caption1.copy(fontWeight = FontWeight.SemiBold), color = Liquid.colors.secondaryLabel, modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 4.dp))
}

@Composable
private fun Key(emoji: String, onClick: () -> Unit) {
    Box(Modifier.height(46.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(emoji, fontSize = 28.sp, lineHeight = 34.sp)
    }
}

@Composable
private fun StickerGrid(modifier: Modifier, onPick: (String) -> Unit) {
    LazyVerticalGrid(GridCells.Adaptive(104.dp), modifier, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
        StickerPack.entries.forEach { pack ->
            item(span = { GridItemSpan(maxLineSpan) }) { Heading(stringResource(pack.label)) }
            items(pack.stickers) { sticker ->
                Box(Modifier.height(92.dp).clip(RoundedCornerShape(16.dp)).clickable { onPick(sticker) }, contentAlignment = Alignment.Center) { Sticker(sticker, size = 42f) }
            }
        }
    }
}

/** What takes the keyboard's place: emoji for the message being written, stickers that go at once. */
@Composable
internal fun EmojiPanel(modifier: Modifier, onEmoji: (String) -> Unit, onDelete: () -> Unit, onSticker: (String) -> Unit) {
    var stickers by rememberSaveable { mutableStateOf(false) }
    Column(modifier) {
        Box(Modifier.weight(1f)) {
            if (stickers) StickerGrid(Modifier.fillMaxWidth(), onSticker) else EmojiGrid(Modifier.fillMaxWidth(), onDelete, onEmoji)
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            Choice(stringResource(R.string.chat_emoji), !stickers) { stickers = false }
            Choice(stringResource(R.string.chat_stickers), stickers) { stickers = true }
        }
    }
}

@Composable
private fun Choice(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.height(44.dp).clip(CircleShape).background(if (selected) Color.White.copy(alpha = 0.2f) else Color.Transparent).clickable(onClick = onClick).padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Color.White.copy(alpha = if (selected) 1f else 0.75f)) }
}
