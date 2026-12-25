package com.sanayu.music.ui.liquid.chat

import android.icu.text.BreakIterator
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.delete
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sanayu.music.R
import com.sanayu.music.ui.liquid.LiquidTypography
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** What is being written, and whether the emoji have the keyboard's place. */
@Stable
class ComposerState(val text: TextFieldState) {
    var panel by mutableStateOf(false)
        internal set
    internal val focus = FocusRequester()

    /** The keyboard or the emoji are up: the page keeps out of their way. */
    var raised by mutableStateOf(false)
        internal set

    fun closePanel() { panel = false }
}

@Composable
fun rememberComposerState(): ComposerState {
    val text = rememberTextFieldState()
    return remember(text) { ComposerState(text) }
}

private fun TextFieldState.insert(piece: String) = edit {
    val start = selection.min
    replace(start, selection.max, piece)
    selection = TextRange(start + piece.length)
}

/** One whole character back, however many code points an emoji is made of. */
private fun TextFieldState.backspace() = edit {
    if (!selection.collapsed) return@edit delete(selection.min, selection.max)
    if (selection.min == 0) return@edit
    val breaks = BreakIterator.getCharacterInstance().apply { setText(asCharSequence().toString()) }
    delete(breaks.preceding(selection.min).coerceAtLeast(0), selection.min)
}

/**
 * Where a message is written. The emoji and stickers open in the keyboard's own place and at its height, so
 * the conversation doesn't move when one takes over from the other. It reaches to the foot of the screen.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatComposer(
    state: ComposerState,
    look: ChatLook,
    hint: String,
    answering: ChatQuote?,
    onForget: () -> Unit,
    onSay: (String) -> Unit,
    onSticker: (String) -> Unit,
    onType: () -> Unit,
    maxLength: Int = 500,
    /** Everything that isn't words. Null leaves only [onSong]. */
    onMore: (() -> Unit)? = null,
    moreOpen: Boolean = false,
    onSong: (() -> Unit)? = null,
    onRecord: (() -> Unit)? = null,
    /** A sticker, GIF or picture put in by the keyboard itself. */
    onPicture: ((Uri) -> Unit)? = null,
) {
    val density = LocalDensity.current
    val keyboard = LocalSoftwareKeyboardController.current
    val imePx = WindowInsets.ime.getBottom(density)
    val navPx = WindowInsets.navigationBars.getBottom(density)
    // As tall as this phone's keyboard, once it has been seen.
    var keyboardPx by rememberSaveable { mutableIntStateOf(0) }
    val panelPx = if (keyboardPx > 0) keyboardPx else with(density) { 290.dp.roundToPx() } + navPx
    var calling by remember { mutableIntStateOf(0) }
    val currentIme by androidx.compose.runtime.rememberUpdatedState(imePx)

    LaunchedEffect(imePx) {
        if (imePx <= navPx) return@LaunchedEffect
        // Once it has stopped moving.
        delay(120)
        keyboardPx = imePx
    }
    // The emoji stay until the keyboard has covered them, so nothing drops in between.
    LaunchedEffect(calling) {
        if (calling == 0) return@LaunchedEffect
        withTimeoutOrNull(600) { snapshotFlow { currentIme }.first { it >= panelPx * 0.9f } }
        state.panel = false
    }
    LaunchedEffect(answering?.key) {
        if (answering != null && !state.panel) {
            state.focus.requestFocus()
            keyboard?.show()
        }
    }
    LaunchedEffect(state) { snapshotFlow { state.text.text.length }.drop(1).collect { if (it > 0) onType() } }
    LaunchedEffect(imePx > navPx, state.panel) { state.raised = imePx > navPx || state.panel }
    BackHandler(enabled = state.panel) { state.panel = false }

    fun toKeyboard() {
        state.focus.requestFocus()
        keyboard?.show()
        calling++
    }

    Column(Modifier.fillMaxWidth().background(if (state.panel) look.foot else Color.Transparent)) {
        if (answering != null) {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                QuoteLine(answering, Color.White, Modifier.weight(1f))
                FieldKey(Icons.Rounded.Close, stringResource(android.R.string.cancel), onForget)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(Modifier.weight(1f).background(look.field, RoundedCornerShape(25.dp)), verticalAlignment = Alignment.Bottom) {
                FieldKey(
                    if (state.panel) Icons.Rounded.Keyboard else Icons.Rounded.EmojiEmotions,
                    stringResource(if (state.panel) R.string.chat_keyboard else R.string.chat_emoji_and_stickers),
                ) {
                    if (state.panel) toKeyboard() else {
                        state.panel = true
                        keyboard?.hide()
                    }
                }
                BasicTextField(
                    state = state.text,
                    inputTransformation = InputTransformation.maxLength(maxLength),
                    lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 5),
                    textStyle = LiquidTypography.body.copy(color = Color.White),
                    cursorBrush = SolidColor(look.mine),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    decorator = { inner ->
                        Box(Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(vertical = 14.dp), contentAlignment = Alignment.CenterStart) {
                            if (state.text.text.isEmpty()) Text(hint, style = LiquidTypography.body, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            inner()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(state.focus)
                        .onFocusChanged { if (it.isFocused && state.panel) calling++ }
                        .then(
                            if (onPicture == null) Modifier else Modifier.contentReceiver { content ->
                                if (!content.hasMediaType(MediaType.Image)) return@contentReceiver content
                                content.consume { item -> item.uri?.let { onPicture(it); true } ?: false }
                            }
                        ),
                )
                if (onMore != null) FieldKey(if (moreOpen) Icons.Rounded.Close else Icons.Rounded.Add, stringResource(R.string.partner_more_ways), onMore)
                else if (onSong != null) FieldKey(Icons.Rounded.MusicNote, stringResource(R.string.chat_send_song), onSong)
            }
            val blank = state.text.text.isBlank()
            if (blank && onRecord != null) {
                RoundKey(Icons.Rounded.Mic, stringResource(R.string.partner_voice), look.mine, look.mineInk, onRecord)
            } else {
                RoundKey(Icons.Rounded.ArrowUpward, stringResource(R.string.send), if (blank) look.field else look.mine, if (blank) Color.White.copy(alpha = 0.6f) else look.mineInk) {
                    if (!blank) {
                        onSay(state.text.text.toString())
                        state.text.clearText()
                    }
                }
            }
        }
        val footPx = if (state.panel) maxOf(panelPx, imePx) else maxOf(imePx, navPx)
        if (state.panel) {
            Column(Modifier.fillMaxWidth().height(with(density) { footPx.toDp() })) {
                EmojiPanel(Modifier.fillMaxWidth().weight(1f), onEmoji = { state.text.insert(it) }, onDelete = { state.text.backspace() }, onSticker = onSticker)
                Spacer(Modifier.height(with(density) { navPx.toDp() }))
            }
        } else {
            Spacer(Modifier.height(with(density) { footPx.toDp() }))
        }
    }
}

@Composable
private fun FieldKey(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(width = 46.dp, height = 50.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(24.dp))
    }
}

@Composable
internal fun RoundKey(icon: ImageVector, label: String, ground: Color, ink: Color, onClick: () -> Unit) {
    Box(Modifier.size(50.dp).clip(CircleShape).background(ground).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = ink, modifier = Modifier.size(23.dp))
    }
}
