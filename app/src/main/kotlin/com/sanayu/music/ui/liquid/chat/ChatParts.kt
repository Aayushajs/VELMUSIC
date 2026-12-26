package com.sanayu.music.ui.liquid.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sanayu.music.LocalPlayerConnection
import com.sanayu.music.R
import com.sanayu.music.ui.liquid.Artwork
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidAlert
import com.sanayu.music.ui.liquid.LiquidBackButton
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.NowPlayingBars
import com.sanayu.music.ui.utils.resize

/** The head of a conversation: whose it is, and how things stand there. */
@Composable
internal fun ConversationBar(title: String, caption: String, onBack: () -> Unit, onTitle: () -> Unit, actions: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        LiquidBackButton(onClick = onBack)
        Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable(onClick = onTitle).padding(horizontal = 12.dp, vertical = 2.dp)) {
            Text(title, style = LiquidTypography.headline, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(caption, style = LiquidTypography.caption1, color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

/** A song sent as a message; [foundBy] is who recognised it with the scanner. */
@Composable
internal fun SongInChat(title: String, artist: String, cover: String?, ink: Color, id: String, foundBy: String? = null, onPlay: () -> Unit) {
    val player = LocalPlayerConnection.current
    val here = player?.mediaMetadata?.collectAsState()?.value?.id == id
    val playing = here && player?.isPlaying?.collectAsState()?.value == true
    if (foundBy != null) Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.GraphicEq, null, tint = ink.copy(alpha = 0.78f), modifier = Modifier.size(15.dp))
        Text(stringResource(R.string.chat_found_by, foundBy), style = LiquidTypography.caption1, color = ink.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp))
    }
    Row(Modifier.width(272.dp).clickable(onClick = onPlay).padding(start = 8.dp, end = 10.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(cover?.resize(160, 160), Modifier.size(50.dp), shape = RoundedCornerShape(10.dp), hairline = false)
        Column(Modifier.weight(1f).padding(horizontal = 11.dp)) {
            Text(title, style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(artist, style = LiquidTypography.caption1, color = ink.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.size(38.dp).clip(CircleShape).background(ink.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            // The bars move only while this very song is heard.
            if (here) NowPlayingBars(playing = playing, color = ink, modifier = Modifier.size(18.dp)) else Icon(Icons.Rounded.PlayArrow, stringResource(R.string.play), tint = ink, modifier = Modifier.size(25.dp))
        }
    }
}

/** A room's name, the same for everyone in it. Null when it is left empty. */
@Composable
internal fun NameAlert(current: String, message: String, onName: (String?) -> Unit, onDismiss: () -> Unit) {
    val colors = Liquid.colors
    var name by rememberSaveable { mutableStateOf(current) }
    LiquidAlert(
        title = stringResource(R.string.room_name_title),
        message = message,
        confirmLabel = stringResource(R.string.save),
        onConfirm = { onName(name.trim().ifEmpty { null }) },
        onDismiss = onDismiss,
    ) {
        BasicTextField(
            value = name,
            onValueChange = { name = it.take(30) },
            singleLine = true,
            textStyle = LiquidTypography.body.copy(color = colors.label, textAlign = TextAlign.Center),
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            decorationBox = { inner ->
                Box(Modifier.fillMaxWidth().padding(top = 16.dp).height(50.dp).background(colors.tertiaryFill, CircleShape).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                    if (name.isEmpty()) Text(stringResource(R.string.room_name_hint), style = LiquidTypography.body, color = colors.secondaryLabel)
                    inner()
                }
            },
        )
    }
}
