package com.sanayu.music.ui.liquid.share

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.sanayu.music.R
import com.sanayu.music.models.MediaMetadata
import com.sanayu.music.partner.Partner
import com.sanayu.music.partner.PartnerChat
import com.sanayu.music.partner.PartnerRepository
import com.sanayu.music.partner.asPartnerSong
import com.sanayu.music.partner.shrinkPhoto
import com.sanayu.music.together.NoLine
import com.sanayu.music.together.SavedRoom
import com.sanayu.music.together.TogetherChatMessage
import com.sanayu.music.together.TogetherPerson
import com.sanayu.music.together.TogetherRooms
import com.sanayu.music.together.TogetherSession
import com.sanayu.music.together.title
import com.sanayu.music.together.toTogetherTrack
import com.sanayu.music.ui.liquid.ActivityIndicator
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.ui.liquid.together.CouplePicture
import com.sanayu.music.ui.liquid.together.GroupPicture
import com.sanayu.music.ui.liquid.together.RoomRow
import com.sanayu.music.ui.liquid.together.openPartner
import com.sanayu.music.ui.liquid.together.openRoom
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/** Puts a card made in the app into one of the person's own conversations. */
@HiltViewModel
class InAppShareViewModel @Inject constructor(
    private val repository: PartnerRepository,
    private val chat: PartnerChat,
    private val rooms: TogetherRooms,
    private val session: TogetherSession,
) : ViewModel() {
    val partners = repository.partners.map { all -> all.filter { it.joined }.sortedByDescending { it.lastAt } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val groups = rooms.rooms.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** A song goes as itself; one nobody else could play goes as [words]. */
    suspend fun toPartner(partner: Partner, words: String, song: MediaMetadata?, scanned: Boolean) {
        val sent = song?.asPartnerSong()?.copy(scan = scanned)
        chat.leave(partner.id, null, sent, if (sent == null) words else "")
    }

    /** False when the picture didn't reach the server. */
    suspend fun toPartner(context: Context, partner: Partner, picture: File, song: MediaMetadata?): Boolean {
        val bytes = shrinkPhoto(context.applicationContext, Uri.fromFile(picture)) ?: return false
        val photo = repository.savePhoto(partner.id, bytes) ?: return false
        chat.leave(partner.id, photo, song?.asPartnerSong())
        return true
    }

    /** The server keeps no pictures for groups, so theirs is the words and the song. */
    fun toGroup(room: SavedRoom, words: String, song: MediaMetadata?, scanned: Boolean = false) {
        val live = session.state.value.let { it.isLive && it.code == room.code }
        val me = TogetherPerson(room.meId.orEmpty(), session.displayName)
        val line = if (live) session else NoLine
        if (words.isNotBlank()) rooms.say(room.code, me, line, words)
        if (song != null && TogetherSession.isShareable(song.id)) {
            rooms.say(room.code, me, line, "", TogetherChatMessage.KIND_SONG, song.toTogetherTrack(), scan = scanned)
        }
    }
}

/**
 * Whom in the app to send a card, or a song without one, to. What was sent is shown by opening that conversation.
 * [scanned] says the song was found by listening.
 */
@Composable
internal fun InAppShareSheet(viewModel: InAppShareViewModel, navController: NavController, picture: File?, words: String, song: MediaMetadata?, scanned: Boolean = false, onDismiss: () -> Unit) {
    val colors = Liquid.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val partners = viewModel.partners.collectAsState().value
    val groups = viewModel.groups.collectAsState().value
    var sending by remember { mutableStateOf(false) }
    val forGroups = words.isNotBlank() || song != null

    Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 20.dp)) {
        Text(stringResource(R.string.share_in_app_title), style = LiquidTypography.title3, color = colors.label, modifier = Modifier.padding(horizontal = PageMargin, vertical = 6.dp))
        val shown = groups.orEmpty().takeIf { forGroups }.orEmpty()
        when {
            sending || partners == null || groups == null ->
                Box(Modifier.fillMaxWidth().padding(36.dp), contentAlignment = Alignment.Center) { ActivityIndicator() }
            partners.isEmpty() && shown.isEmpty() -> Text(
                stringResource(R.string.share_in_app_empty), style = LiquidTypography.subheadline, color = colors.secondaryLabel, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = PageMargin + 12.dp, vertical = 28.dp),
            )
            else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
                items(partners, key = { it.id }) { partner ->
                    RoomRow(
                        title = partner.room ?: partner.name.orEmpty(), line = picture?.let { stringResource(R.string.share_in_app_picture) }.orEmpty(),
                        at = 0, unread = 0, playing = false, picture = { CouplePicture(partner) },
                        onClick = {
                            sending = true
                            scope.launch {
                                val sent = if (picture != null) viewModel.toPartner(context, partner, picture, song) else {
                                    viewModel.toPartner(partner, words, song, scanned)
                                    true
                                }
                                if (sent) {
                                    onDismiss()
                                    navController.openPartner(partner.id)
                                } else {
                                    sending = false
                                    Toast.makeText(context, R.string.share_in_app_failed, Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                    )
                }
                items(shown, key = { "room_${it.code}" }) { room ->
                    RoomRow(
                        title = room.title(context), line = picture?.let { stringResource(R.string.share_in_app_words) }.orEmpty(),
                        at = 0, unread = 0, playing = false, picture = { GroupPicture(room) },
                        onClick = {
                            // A song on its own needs no words beside it.
                            viewModel.toGroup(room, if (picture == null && song != null) "" else words, song, scanned)
                            onDismiss()
                            navController.openRoom(room.code)
                        },
                    )
                }
            }
        }
    }
}
