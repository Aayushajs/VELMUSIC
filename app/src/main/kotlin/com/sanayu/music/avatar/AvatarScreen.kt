package com.sanayu.music.avatar

import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.sanayu.music.R
import com.sanayu.music.partner.Partner
import com.sanayu.music.partner.PartnerChat
import com.sanayu.music.partner.PartnerRepository
import com.sanayu.music.ui.component.LocalMenuState
import com.sanayu.music.ui.liquid.ActivityIndicator
import com.sanayu.music.ui.liquid.ButtonTone
import com.sanayu.music.ui.liquid.GlassIconButton
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidAlert
import com.sanayu.music.ui.liquid.LiquidBackButton
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.ModeBackHandler
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.ui.liquid.ScopeCapsule
import com.sanayu.music.ui.liquid.liquidBottomPadding
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject

@HiltViewModel
class AvatarViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: PartnerRepository,
    private val chat: PartnerChat,
    private val state: SavedStateHandle,
) : ViewModel() {
    /** Null until the one kept has been read. */
    var draft by mutableStateOf(Avatar.of(state["draft"]))
        private set
    var kept by mutableStateOf<Avatar?>(null)
        private set
    /** The sticker on its way. */
    var sending by mutableStateOf<Mood?>(null)
        private set
    val partners = repository.partners.map { all -> all.filter { it.joined } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch {
            kept = Avatar.of(context.myAvatar.first())
            if (draft == null) draft = kept ?: Avatar.Default
        }
    }

    fun change(to: Avatar) {
        draft = to
        state["draft"] = to.code
    }

    fun save(done: () -> Unit) {
        val now = draft ?: return
        viewModelScope.launch {
            context.keepMyAvatar(now)
            kept = now
            done()
        }
    }

    fun send(partner: Partner, mood: Mood, done: (Boolean) -> Unit) {
        val now = draft ?: return
        if (sending != null) return
        sending = mood
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.Default) { ByteArrayOutputStream().also { avatarSticker(now, mood).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray() }
            val photo = repository.savePhoto(partner.id, bytes)
            if (photo != null) chat.leave(partner.id, photo, null, sticker = true)
            sending = null
            done(photo != null)
        }
    }
}

private val Tabs = listOf(
    R.string.avatar_face to listOf(Part.Skin, Part.Shape, Part.Cheeks),
    R.string.avatar_hair to listOf(Part.HairColor, Part.Hair, Part.Beard),
    R.string.avatar_eyes to listOf(Part.Eyes, Part.Brows, Part.Glasses),
    R.string.avatar_mouth to listOf(Part.Mouth),
    R.string.avatar_clothes to listOf(Part.ClothesColor, Part.Clothes, Part.Extra),
    R.string.avatar_background to listOf(Part.Ground),
    R.string.avatar_mood to listOf(Part.Mood),
)

internal val Mood.label: Int
    get() = when (this) {
        Mood.Own -> R.string.avatar_mood_none
        Mood.Happy -> R.string.avatar_mood_happy
        Mood.Laughing -> R.string.avatar_mood_laughing
        Mood.InLove -> R.string.avatar_mood_love
        Mood.Sad -> R.string.avatar_mood_sad
        Mood.Surprised -> R.string.avatar_mood_surprised
        Mood.Angry -> R.string.avatar_mood_angry
        Mood.Kiss -> R.string.avatar_mood_kiss
        Mood.Sleepy -> R.string.avatar_mood_sleepy
        Mood.Wink -> R.string.avatar_mood_wink
    }

/** Where one makes one's own face. */
@Composable
fun AvatarScreen(navController: NavController, viewModel: AvatarViewModel = hiltViewModel()) {
    val colors = Liquid.colors
    val context = LocalContext.current
    val partners by viewModel.partners.collectAsStateWithLifecycle()
    val avatar = viewModel.draft
    var tab by rememberSaveable { mutableStateOf(0) }
    var leaving by remember { mutableStateOf(false) }
    val changed = avatar != null && avatar != viewModel.kept
    fun back() { if (changed) leaving = true else navController.popBackStack() }

    ModeBackHandler(changed) { leaving = true }
    if (leaving) LiquidAlert(
        title = stringResource(R.string.avatar_discard),
        message = stringResource(R.string.avatar_discard_message),
        confirmLabel = stringResource(R.string.avatar_discard_confirm),
        destructive = true,
        onConfirm = { navController.popBackStack() },
        onDismiss = { leaving = false },
    )

    Column(Modifier.fillMaxSize().background(colors.background).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            LiquidBackButton(onClick = ::back)
            Text(stringResource(R.string.avatar_title), style = LiquidTypography.headline, color = colors.label, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
            GlassIconButton(Icons.Rounded.Casino, onClick = { viewModel.change(Avatar.random()) }, contentDescription = stringResource(R.string.avatar_random))
        }
        if (avatar == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ActivityIndicator() }
            return@Column
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            val description = stringResource(R.string.avatar_preview)
            LivingAvatar(avatar, Modifier.size(148.dp).clip(RoundedCornerShape(40.dp)).semantics { contentDescription = description })
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LiquidButton(
                    stringResource(if (changed || viewModel.kept == null) R.string.avatar_save else R.string.avatar_saved), tone = ButtonTone.Filled, enabled = changed || viewModel.kept == null,
                    onClick = { viewModel.save { Toast.makeText(context, R.string.avatar_saved, Toast.LENGTH_SHORT).show() } }, modifier = Modifier.fillMaxWidth(),
                )
                partners.firstNotNullOfOrNull { one -> Avatar.of(one.avatar)?.let { one to it } }?.let { (partner, theirs) ->
                    LiquidButton(stringResource(R.string.avatar_match, partner.name.orEmpty()), icon = Icons.Rounded.Favorite, height = 44.dp, onClick = { viewModel.change(avatar.matching(theirs)) }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        if (partners.isNotEmpty()) Stickers(avatar, partners, viewModel)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = PageMargin, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tabs.forEachIndexed { index, (name, _) -> ScopeCapsule(stringResource(name), selected = tab == index, onClick = { tab = index }) }
        }
        LazyVerticalGrid(
            GridCells.Adaptive(76.dp), Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = PageMargin, end = PageMargin, top = 4.dp, bottom = liquidBottomPadding()),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Tabs[tab].second.forEach { part ->
                val swatches = swatches(part)
                if (swatches != null) item(key = part.name, span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        swatches.forEachIndexed { index, brush ->
                            val on = avatar[part] == index
                            Box(
                                Modifier.size(44.dp).border(if (on) 2.5.dp else 0.dp, if (on) colors.label else Color.Transparent, CircleShape).padding(4.dp).clip(CircleShape).background(brush)
                                    .clickable { viewModel.change(avatar.with(part, index)) }.semantics { selected = on; contentDescription = "${part.name} ${index + 1}" },
                            )
                        }
                    }
                } else items(part.choices, key = { "${part.name}$it" }) { index ->
                    // Each choice is shown on this very face.
                    val on = avatar[part] == index
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        AvatarFace(
                            remember(avatar, part, index) { avatar.with(part, index) },
                            Modifier.fillMaxWidth().aspectRatio(1f).border(if (on) 3.dp else 0.dp, if (on) colors.accent else Color.Transparent, RoundedCornerShape(22.dp)).padding(if (on) 4.dp else 0.dp).clip(RoundedCornerShape(19.dp))
                                .clickable { viewModel.change(avatar.with(part, index)) }.semantics { selected = on; contentDescription = "${part.name} ${index + 1}" },
                        )
                        if (part == Part.Mood) Text(stringResource(Mood.entries[index].label), style = LiquidTypography.caption1, color = colors.secondaryLabel, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }
}

/** One's own face with a feeling on it, sent to a partner with one tap. */
@Composable
private fun Stickers(avatar: Avatar, partners: List<Partner>, viewModel: AvatarViewModel) {
    val context = LocalContext.current
    val sheet = LocalMenuState.current
    fun send(to: Partner, mood: Mood) = viewModel.send(to, mood) { sent ->
        Toast.makeText(context, if (sent) context.getString(R.string.avatar_sent, to.name.orEmpty()) else context.getString(R.string.chat_offline), Toast.LENGTH_SHORT).show()
    }
    Text(stringResource(R.string.avatar_stickers), style = LiquidTypography.footnote, color = Liquid.colors.secondaryLabel, modifier = Modifier.padding(horizontal = PageMargin, vertical = 4.dp))
    LazyRow(contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(Mood.entries.drop(1), key = { it.name }) { mood ->
            val name = stringResource(mood.label)
            Box(
                Modifier.size(62.dp).clip(RoundedCornerShape(18.dp)).background(Liquid.colors.tertiaryFill).clickable(enabled = viewModel.sending == null) {
                    if (partners.size == 1) send(partners.single(), mood) else sheet.show {
                        partners.forEach { one ->
                            Text(one.name.orEmpty(), style = LiquidTypography.body, color = Liquid.colors.label, modifier = Modifier.fillMaxWidth().clickable { sheet.dismiss(); send(one, mood) }.padding(horizontal = PageMargin, vertical = 15.dp))
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                }.semantics { contentDescription = name },
                contentAlignment = Alignment.Center,
            ) {
                AvatarFace(avatar, Modifier.fillMaxSize(), mood)
                if (viewModel.sending == mood) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) { ActivityIndicator(color = Color.White, size = 22.dp) }
            }
        }
    }
}

private fun swatches(part: Part): List<Brush>? = when (part) {
    Part.Skin -> SkinColors.map { Brush.linearGradient(listOf(it, it)) }
    Part.HairColor -> HairColors.map { Brush.linearGradient(listOf(it, it)) }
    Part.ClothesColor -> ClothesColors.map { Brush.linearGradient(listOf(it, it)) }
    Part.Ground -> Grounds.map { (top, foot) -> Brush.verticalGradient(listOf(top, foot)) }
    else -> null
}
