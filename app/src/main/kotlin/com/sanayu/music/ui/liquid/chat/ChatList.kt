package com.sanayu.music.ui.liquid.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.sanayu.music.R
import com.sanayu.music.ui.component.LocalMenuState
import com.sanayu.music.ui.liquid.LiquidAlert
import com.sanayu.music.ui.liquid.LiquidMenuPopup
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.Hairline
import com.sanayu.music.ui.liquid.MenuAction
import com.sanayu.music.ui.liquid.MenuRow
import com.sanayu.music.ui.liquid.together.Monogram
import com.sanayu.music.ui.liquid.together.personColor
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Date
import kotlin.math.PI
import kotlin.math.sin

/** [Sent] is on the server, [Delivered] on the phone of everyone it is for. */
enum class ChatStatus { Sending, Sent, Delivered, Seen }

/** Several of one emoji under a message, and whether one is this person's. */
@Immutable
data class ChatReaction(val emoji: String, val count: Int, val mine: Boolean)

/** What a message answers. [key] finds it in the list. */
@Immutable
data class ChatQuote(val key: String, val author: String, val text: String)

/** One message as any conversation shows it; [source] is what the conversation itself knows it as. */
@Immutable
data class ChatItem(
    val key: String,
    val mine: Boolean,
    val author: String,
    val text: String,
    val at: Long,
    val source: Any,
    val status: ChatStatus = ChatStatus.Sent,
    val quote: ChatQuote? = null,
    val reactions: List<ChatReaction> = emptyList(),
    /** "🤗 Jaldi milo": shown without a bubble. */
    val sticker: String? = null,
    /** Has something besides words: a song, a photo, a recording. */
    val media: Boolean = false,
    /** That something needs no bubble round it. */
    val bare: Boolean = false,
    val deleted: Boolean = false,
    val canDelete: Boolean = false,
    /** The author's drawn face, where authors are shown. */
    val face: String? = null,
) {
    val answerable: Boolean get() = status != ChatStatus.Sending && !deleted
}

/** What can be done to a message. */
class ChatActions(
    val onReply: (ChatItem) -> Unit,
    /** Null takes one's own reaction back. */
    val onReact: (ChatItem, String?) -> Unit,
    val onHide: (ChatItem) -> Unit,
    val onDelete: (ChatItem) -> Unit,
)

/** A conversation, the newest at the foot. [items] come oldest first. */
@Composable
fun ChatList(
    items: List<ChatItem>,
    look: ChatLook,
    actions: ChatActions,
    modifier: Modifier = Modifier,
    /** With more than two people, whose words they are has to be said. */
    showAuthors: Boolean = false,
    hasOlder: Boolean = false,
    onOlder: () -> Unit = {},
    /** Who is writing right now. */
    typing: String? = null,
    typingFace: String? = null,
    media: @Composable (ChatItem, Color) -> Unit,
    empty: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val messages = remember(items) { items.asReversed() }
    // The list is upside down: its last items are the oldest messages.
    val nearTop by remember { derivedStateOf { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.layoutInfo.totalItemsCount - 6 } }
    val away by remember { derivedStateOf { list.firstVisibleItemIndex > 5 } }
    // What was here when the page opened, or came with older pages, is simply there; what comes later arrives.
    val known = remember { HashSet<String>() }
    val newest = remember { longArrayOf(0L) }
    val arrivals = remember { HashMap<String, Long>() }
    remember(messages) {
        if (known.isNotEmpty()) messages.takeWhile { it.at >= newest[0] }.forEach { if (it.key !in known) arrivals[it.key] = SystemClock.uptimeMillis() }
        messages.mapTo(known) { it.key }
        newest[0] = maxOf(newest[0], messages.firstOrNull()?.at ?: 0L)
    }
    LaunchedEffect(typing != null) { if (typing != null && list.firstVisibleItemIndex < 2) list.animateScrollToItem(0) }
    var deleting by remember { mutableStateOf<ChatItem?>(null) }
    LaunchedEffect(nearTop, messages.size, hasOlder) { if (nearTop && hasOlder) onOlder() }
    LaunchedEffect(messages.firstOrNull()?.key) { if (messages.firstOrNull()?.mine == true || list.firstVisibleItemIndex < 3) list.animateScrollToItem(0) }

    deleting?.let { item ->
        LiquidAlert(
            title = stringResource(R.string.chat_delete_title),
            message = stringResource(R.string.chat_delete_message),
            confirmLabel = stringResource(R.string.chat_delete),
            destructive = true,
            onConfirm = { actions.onDelete(item) },
            onDismiss = { deleting = null },
        )
    }
    Box(modifier) {
        if (messages.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { empty() }
            return@Box
        }
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), reverseLayout = true) {
            if (typing != null) item(key = "typing", contentType = 3) { TypingBubble(typing, typingFace, look, showAuthors) }
            itemsIndexed(messages, key = { _, m -> m.key }, contentType = { _, m -> if (m.media) 2 else if (m.sticker != null) 1 else 0 }) { index, message ->
                val older = messages.getOrNull(index + 1)
                val newer = messages.getOrNull(index - 1)
                val newDay = older == null || !sameDay(older.at, message.at)
                val fresh = remember { SystemClock.uptimeMillis() - (arrivals[message.key] ?: 0L) < ARRIVING_MS }
                Column(Modifier.fillMaxWidth().then(if (fresh) Modifier.arrive(message.mine) else Modifier)) {
                    if (newDay) DayLabel(message.at)
                    MessageRow(
                        message, look, actions, showAuthors,
                        startsRun = newDay || older?.author != message.author || older.mine != message.mine,
                        endsRun = newer?.author != message.author || newer.mine != message.mine,
                        media = media,
                        onDelete = { deleting = message },
                        onQuote = { quote ->
                            val at = messages.indexOfFirst { it.key == quote.key }
                            if (at >= 0) scope.launch { list.animateScrollToItem(if (typing != null) at + 1 else at) }
                        },
                    )
                }
            }
        }
        AnimatedVisibility(away, Modifier.align(Alignment.BottomEnd).padding(14.dp), enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(look.field).clickable { scope.launch { list.scrollToItem(0) } },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.chat_newest), tint = Color.White) }
        }
    }
}

/** A message scrolled back to later than this is no longer new. */
private const val ARRIVING_MS = 700L

/** One's own message rises from where it was written; another's opens from their side. Drawn only, once. */
@Composable
private fun Modifier.arrive(mine: Boolean): Modifier {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 420f)) }
    return graphicsLayer {
        val t = shown.value
        alpha = (t * 1.6f).coerceIn(0f, 1f)
        translationY = (1f - t) * (if (mine) 44.dp else 14.dp).toPx()
        val scale = 0.86f + 0.14f * t
        scaleX = scale
        scaleY = scale
        transformOrigin = TransformOrigin(if (mine) 1f else 0f, 1f)
    }
}

/** Three dots in a bubble while [author] writes. */
@Composable
private fun TypingBubble(author: String, face: String?, look: ChatLook, showAuthor: Boolean) {
    val beat = rememberInfiniteTransition(label = "typing").animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "typingBeat")
    val words = stringResource(R.string.partner_typing, author)
    Row(Modifier.arrive(mine = false).padding(top = 10.dp).clearAndSetSemantics { contentDescription = words }, verticalAlignment = Alignment.Bottom) {
        if (showAuthor) Box(Modifier.width(36.dp).padding(bottom = 2.dp)) { Monogram(author, size = 28.dp, face = face) }
        Canvas(Modifier.clip(RoundedCornerShape(20.dp, 20.dp, 20.dp, 5.dp)).background(look.theirs).size(width = 64.dp, height = 38.dp)) {
            repeat(3) { dot ->
                val lift = sin(((beat.value - dot * 0.16f) * 2f * PI).toFloat()).coerceAtLeast(0f)
                drawCircle(look.theirsInk.copy(alpha = 0.45f + 0.45f * lift), radius = 3.6.dp.toPx(), center = Offset(center.x + (dot - 1) * 13.dp.toPx(), center.y - lift * 5.dp.toPx()))
            }
        }
    }
}

private fun sameDay(a: Long, b: Long): Boolean {
    val one = Calendar.getInstance().apply { timeInMillis = a }
    val two = Calendar.getInstance().apply { timeInMillis = b }
    return one[Calendar.YEAR] == two[Calendar.YEAR] && one[Calendar.DAY_OF_YEAR] == two[Calendar.DAY_OF_YEAR]
}

@Composable
private fun DayLabel(at: Long) {
    val context = LocalContext.current
    Text(
        when {
            DateUtils.isToday(at) -> stringResource(R.string.partner_today)
            DateUtils.isToday(at + DateUtils.DAY_IN_MILLIS) -> stringResource(R.string.partner_yesterday)
            else -> DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
        },
        style = LiquidTypography.caption1.copy(fontWeight = FontWeight.SemiBold),
        color = Color.White.copy(alpha = 0.75f),
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp),
    )
}

@Composable
private fun MessageRow(
    message: ChatItem,
    look: ChatLook,
    actions: ChatActions,
    showAuthors: Boolean,
    startsRun: Boolean,
    endsRun: Boolean,
    media: @Composable (ChatItem, Color) -> Unit,
    onDelete: () -> Unit,
    onQuote: (ChatQuote) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val mine = message.mine
    val pull = remember { Animatable(0f) }
    val reply by rememberUpdatedState { actions.onReply(message) }
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = if (startsRun) 10.dp else 3.dp)
            .pointerInput(message.answerable) {
                if (!message.answerable) return@pointerInput
                val far = 56.dp.toPx()
                fun release(answer: Boolean) {
                    if (answer && pull.value >= far) reply()
                    scope.launch { pull.animateTo(0f) }
                }
                // Pull a message to the right to answer it.
                detectHorizontalDragGestures(onDragEnd = { release(true) }, onDragCancel = { release(false) }) { change, amount ->
                    val next = (pull.value + amount * 0.7f).coerceIn(0f, far * 1.25f)
                    if (next > 0f) change.consume()
                    if (pull.value < far && next >= far) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    scope.launch { pull.snapTo(next) }
                }
            }
            .graphicsLayer { translationX = pull.value },
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (showAuthors && !mine) Box(Modifier.width(36.dp).padding(bottom = 2.dp)) { if (endsRun) Monogram(message.author, size = 28.dp, face = message.face) }
        Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
            if (showAuthors && !mine && startsRun) {
                Text(message.author, style = LiquidTypography.caption1.copy(fontWeight = FontWeight.SemiBold), color = Color.White.copy(alpha = 0.8f), maxLines = 1, modifier = Modifier.padding(start = 12.dp, bottom = 3.dp))
            }
            Box(
                Modifier.combinedClickable(
                    interactionSource = null,
                    indication = null,
                    onLongClickLabel = stringResource(R.string.more_options),
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        menu = true
                    },
                    onDoubleClick = if (message.answerable) ({
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        actions.onReact(message, if (message.reactions.any { it.mine && it.emoji == QuickReactions[0] }) null else QuickReactions[0])
                    }) else null,
                    onClick = {},
                ),
            ) {
                Content(message, look, startsRun, endsRun, media, onQuote)
                MessageMenu(message, menu, actions, onDismiss = { menu = false }, onDelete = onDelete)
            }
            if (message.reactions.isNotEmpty()) Reactions(message, look) { actions.onReact(message, it) }
        }
    }
}

@Composable
private fun Content(message: ChatItem, look: ChatLook, startsRun: Boolean, endsRun: Boolean, media: @Composable (ChatItem, Color) -> Unit, onQuote: (ChatQuote) -> Unit) {
    val big = if (!message.deleted && !message.media && message.quote == null && message.sticker == null) countEmoji(message.text) else 0
    val bare = !message.deleted && (message.sticker != null || message.bare || big in 1..3)
    if (bare) {
        Column(Modifier.padding(horizontal = 4.dp), horizontalAlignment = if (message.mine) Alignment.End else Alignment.Start) {
            message.quote?.let { QuoteLine(it, Color.White, Modifier.padding(bottom = 4.dp).clickable { onQuote(it) }) }
            when {
                message.sticker != null -> Sticker(message.sticker)
                message.bare -> media(message, Color.White)
                else -> Text(message.text, fontSize = if (big == 1) 60.sp else 44.sp, lineHeight = if (big == 1) 70.sp else 54.sp)
            }
            Stamp(message, Color.White, Modifier.padding(top = 1.dp))
        }
        return
    }
    val round = 20.dp
    val tail = 5.dp
    val shape = if (message.mine) {
        RoundedCornerShape(topStart = round, topEnd = if (startsRun) round else tail, bottomEnd = tail, bottomStart = round)
    } else {
        RoundedCornerShape(topStart = if (startsRun) round else tail, topEnd = round, bottomEnd = round, bottomStart = tail)
    }
    val ink = if (message.mine) look.mineInk else look.theirsInk
    Column(Modifier.widthIn(max = 292.dp).clip(shape).background(if (message.mine) look.mine else look.theirs).width(IntrinsicSize.Max)) {
        if (message.deleted) {
            Row(Modifier.padding(start = 13.dp, end = 14.dp, top = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Block, null, tint = ink.copy(alpha = 0.7f), modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.chat_deleted), style = LiquidTypography.callout.copy(fontStyle = FontStyle.Italic), color = ink.copy(alpha = 0.78f))
            }
        } else {
            message.quote?.let { QuoteLine(it, ink, Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp).clickable { onQuote(it) }) }
            if (message.media) media(message, ink)
            if (message.text.isNotEmpty()) Text(linked(message.text, ink), style = LiquidTypography.body, color = ink, modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp))
        }
        Stamp(message, ink, Modifier.align(Alignment.End).padding(start = 14.dp, end = 11.dp, bottom = 6.dp, top = 1.dp))
    }
}

/** When it was written, and for one's own how far it has got. */
@Composable
private fun Stamp(message: ChatItem, ink: Color, modifier: Modifier) {
    val context = LocalContext.current
    val time = remember(message.at) { DateFormat.getTimeFormat(context).format(Date(message.at)) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(time, style = LiquidTypography.caption2, color = ink.copy(alpha = 0.72f))
        if (message.mine && !message.deleted) {
            Spacer(Modifier.width(4.dp))
            // A tick turns into the next one when the server or the other phone says so.
            AnimatedContent(message.status, transitionSpec = { (scaleIn(initialScale = 0.4f) + fadeIn()) togetherWith fadeOut(tween(90)) }, label = "tick") { status -> when (status) {
                ChatStatus.Sending -> Icon(Icons.Rounded.Schedule, stringResource(R.string.partner_sending), tint = ink.copy(alpha = 0.72f), modifier = Modifier.size(13.dp))
                ChatStatus.Sent -> Icon(Icons.Rounded.Done, stringResource(R.string.partner_sent), tint = ink.copy(alpha = 0.72f), modifier = Modifier.size(15.dp))
                ChatStatus.Delivered -> Icon(Icons.Rounded.DoneAll, stringResource(R.string.partner_delivered), tint = ink.copy(alpha = 0.72f), modifier = Modifier.size(15.dp))
                ChatStatus.Seen -> Icon(Icons.Rounded.DoneAll, stringResource(R.string.partner_seen), tint = if (ink == Color.White) Color(0xFF8FD3FF) else Color(0xFF0B74C4), modifier = Modifier.size(15.dp))
            } }
        }
    }
}

@Composable
internal fun QuoteLine(quote: ChatQuote, ink: Color, modifier: Modifier = Modifier) {
    val accent = personColor(quote.author)
    Row(modifier.clip(RoundedCornerShape(12.dp)).background(ink.copy(alpha = 0.10f)).height(IntrinsicSize.Min)) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(accent))
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(quote.author, style = LiquidTypography.caption1.copy(fontWeight = FontWeight.SemiBold), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(quote.text.ifEmpty { stringResource(R.string.chat_deleted) }, style = LiquidTypography.footnote, color = ink.copy(alpha = 0.8f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The app's own sticker: its emoji, and its words with a white edge as if cut out of paper. */
@Composable
internal fun Sticker(text: String, modifier: Modifier = Modifier, size: Float = 64f) {
    val (emoji, words) = remember(text) { stickerParts(text) }
    Column(modifier.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(emoji, fontSize = size.sp, lineHeight = (size * 1.16f).sp, style = LiquidTypography.title1.copy(shadow = Shadow(Color(0x55000000), blurRadius = 10f)))
        if (words.isNotEmpty()) {
            val style = LiquidTypography.title3.copy(fontWeight = FontWeight.Black, fontSize = (size * 0.31f).sp, lineHeight = (size * 0.4f).sp)
            Box(Modifier.offset(y = (-6).dp).graphicsLayer { rotationZ = -3f }) {
                Text(words, style = style.copy(drawStyle = Stroke(width = size * 0.28f, join = StrokeJoin.Round)), color = Color.White, maxLines = 1, softWrap = false, modifier = Modifier.padding(horizontal = 6.dp).clearAndSetSemantics {})
                Text(words, style = style, color = Color(0xFFD42A5B), maxLines = 1, softWrap = false, modifier = Modifier.padding(horizontal = 6.dp))
            }
        }
    }
}

@Composable
private fun Reactions(message: ChatItem, look: ChatLook, onReact: (String?) -> Unit) {
    Row(Modifier.offset(y = (-6).dp).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        message.reactions.forEach { reaction ->
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(look.foot)
                    .padding(1.5.dp)
                    .clip(CircleShape)
                    .background(if (reaction.mine) Color.White.copy(alpha = 0.34f) else Color.White.copy(alpha = 0.18f))
                    .clickable { onReact(if (reaction.mine) null else reaction.emoji) }
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(reaction.emoji, fontSize = 15.sp, lineHeight = 19.sp)
                if (reaction.count > 1) Text(" ${reaction.count}", style = LiquidTypography.caption1.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
            }
        }
    }
}

@Composable
private fun MessageMenu(message: ChatItem, open: Boolean, actions: ChatActions, onDismiss: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val sheet = LocalMenuState.current
    LiquidMenuPopup(expanded = open, onDismiss = onDismiss, alignEnd = message.mine, width = 320.dp) {
        if (message.answerable) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                QuickReactions.forEach { emoji ->
                    val given = message.reactions.any { it.mine && it.emoji == emoji }
                    Box(
                        Modifier.size(44.dp).clip(CircleShape)
                            .background(if (given) Color(0x33FF375F) else Color.Transparent)
                            .clickable { onDismiss(); actions.onReact(message, if (given) null else emoji) },
                        contentAlignment = Alignment.Center,
                    ) { Text(emoji, fontSize = 26.sp, lineHeight = 32.sp) }
                }
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable {
                        onDismiss()
                        sheet.show {
                            EmojiGrid(Modifier.fillMaxWidth().height(380.dp)) { emoji ->
                                sheet.dismiss()
                                actions.onReact(message, emoji)
                            }
                        }
                    },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Add, stringResource(R.string.chat_more_emoji), tint = Color.Gray) }
            }
            Hairline()
            MenuRow(MenuAction(stringResource(R.string.partner_reply), Icons.AutoMirrored.Rounded.Reply) { actions.onReply(message) }, onDismiss)
        }
        if (message.text.isNotEmpty() && !message.deleted) {
            Hairline()
            MenuRow(MenuAction(stringResource(R.string.chat_copy), Icons.Rounded.ContentCopy) { copyText(context, message.text) }, onDismiss)
        }
        // One still on its way has only this phone to be deleted from.
        if (message.status != ChatStatus.Sending) {
            Hairline()
            MenuRow(MenuAction(stringResource(R.string.chat_delete_for_me), Icons.Rounded.DeleteOutline) { actions.onHide(message) }, onDismiss)
        }
        if (message.canDelete && !message.deleted) {
            Hairline()
            MenuRow(MenuAction(stringResource(R.string.chat_delete_for_all), Icons.Rounded.Delete, destructive = true) { onDelete() }, onDismiss)
        }
    }
}

/** Android 13 and later say themselves that something was copied. */
internal fun copyText(context: Context, text: String, said: Int = R.string.chat_copied) {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Sanayu", text))
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) Toast.makeText(context, said, Toast.LENGTH_SHORT).show()
}

private val LinkPattern = Regex("""https?://[^\s<>"]+[^\s<>".,!?)]""")

/** Links open; the ones this app understands open in it. */
@Composable
private fun linked(text: String, ink: Color): AnnotatedString {
    val context = LocalContext.current
    return remember(text, ink) {
        val matches = LinkPattern.findAll(text).toList()
        if (matches.isEmpty()) return@remember AnnotatedString(text)
        buildAnnotatedString {
            var last = 0
            matches.forEach { match ->
                append(text.substring(last, match.range.first))
                val styles = TextLinkStyles(SpanStyle(color = ink, textDecoration = TextDecoration.Underline, fontWeight = FontWeight.SemiBold))
                withLink(LinkAnnotation.Url(match.value, styles) {
                    val view = Intent(Intent.ACTION_VIEW, match.value.toUri())
                    runCatching { context.startActivity(Intent(view).setPackage(context.packageName)) }
                        .onFailure { runCatching { context.startActivity(view) } }
                }) { append(match.value) }
                last = match.range.last + 1
            }
            append(text.substring(last))
        }
    }
}
