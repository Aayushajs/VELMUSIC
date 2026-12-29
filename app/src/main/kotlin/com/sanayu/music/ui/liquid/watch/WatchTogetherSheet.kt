package com.sanayu.music.ui.liquid.watch

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sanayu.music.R
import com.sanayu.music.partner.Partner
import com.sanayu.music.partner.PartnerRepository
import com.sanayu.music.together.SavedRoom
import com.sanayu.music.together.TogetherRooms
import com.sanayu.music.together.WatchMedia
import com.sanayu.music.together.title
import com.sanayu.music.ui.liquid.ActivityIndicator
import com.sanayu.music.ui.liquid.Artwork
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.watch.CinemaPlayerActivity
import com.sanayu.music.watch.Place
import com.sanayu.music.watch.RoomErrand
import com.sanayu.music.watch.titleId
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class WatchTogetherViewModel @Inject constructor(partners: PartnerRepository, rooms: TogetherRooms, private val errand: RoomErrand) : ViewModel() {
    /** Where the film is being put on the list right now. */
    var adding by mutableStateOf<Place?>(null)
        private set

    fun add(to: Place, film: WatchMedia, done: (Boolean) -> Unit) {
        if (adding != null) return
        adding = to
        viewModelScope.launch {
            val added = errand.addFilm(to, film)
            adding = null
            done(added)
        }
    }

    /** Null until they have been read. */
    val people = combine(partners.partners, rooms.rooms) { linked, saved -> linked.filter { it.joined } to saved }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

/** With whom: one of the linked people, or one of the rooms. */
@Composable
internal fun ColumnScope.WatchTogetherSheet(film: WatchMedia, onDone: () -> Unit, viewModel: WatchTogetherViewModel = hiltViewModel()) {
    val colors = Liquid.colors
    val context = LocalContext.current
    val people by viewModel.people.collectAsStateWithLifecycle()
    fun go(with: Place) {
        onDone()
        context.startActivity(CinemaPlayerActivity.intent(context, film.titleId, film.episode, with))
    }
    fun add(to: Place) = viewModel.add(to, film) { added -> Toast.makeText(context, if (added) R.string.cinema_listed else R.string.cinema_not_listed, Toast.LENGTH_SHORT).show() }
    Text(stringResource(R.string.cinema_together), style = LiquidTypography.title3, color = colors.label, modifier = Modifier.padding(horizontal = PageMargin, vertical = 4.dp))
    val (partners: List<Partner>, rooms: List<SavedRoom>) = people ?: return
    Text(
        stringResource(if (partners.isEmpty() && rooms.isEmpty()) R.string.cinema_nobody_yet else R.string.cinema_together_hint),
        style = LiquidTypography.footnote, color = colors.secondaryLabel, modifier = Modifier.padding(horizontal = PageMargin).padding(bottom = 8.dp),
    )
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
        items(partners, key = { "p" + it.id }) { Who(it.name.orEmpty(), stringResource(R.string.cinema_partner), Icons.Rounded.Favorite, viewModel.adding == Place.Pair(it.id), { add(Place.Pair(it.id)) }) { go(Place.Pair(it.id)) } }
        items(rooms, key = { "r" + it.code }) { Who(it.title(context), stringResource(R.string.cinema_room), Icons.Rounded.Group, viewModel.adding == Place.Room(it.code), { add(Place.Room(it.code)) }) { go(Place.Room(it.code)) } }
    }
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun Who(name: String, kind: String, icon: ImageVector, adding: Boolean, onAdd: () -> Unit, onClick: () -> Unit) {
    val colors = Liquid.colors
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = PageMargin, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(colors.tertiaryFill), contentAlignment = Alignment.Center) { Icon(icon, null, tint = colors.accent, modifier = Modifier.size(21.dp)) }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(name, style = LiquidTypography.body, color = colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(kind, style = LiquidTypography.footnote, color = colors.secondaryLabel)
        }
        Box(Modifier.size(42.dp).clip(CircleShape).clickable(enabled = !adding, onClick = onAdd), contentAlignment = Alignment.Center) {
            if (adding) ActivityIndicator(size = 20.dp) else Icon(Icons.Rounded.PlaylistAdd, stringResource(R.string.cinema_list_add), tint = colors.secondaryLabel, modifier = Modifier.size(24.dp))
        }
        Icon(Icons.Rounded.PlayArrow, null, tint = colors.accent, modifier = Modifier.padding(start = 6.dp).size(26.dp))
    }
}

/** An invitation in a chat. */
@Composable
internal fun FilmInChat(film: WatchMedia, ink: Color, onWatch: () -> Unit) {
    Row(Modifier.width(272.dp).clickable(onClick = onWatch).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(film.poster, Modifier.size(width = 52.dp, height = 72.dp), shape = RoundedCornerShape(10.dp), placeholder = Icons.Rounded.Movie, hairline = false)
        Column(Modifier.weight(1f).padding(horizontal = 11.dp)) {
            Text(film.title, style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold), color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            film.name?.let { Text(it, style = LiquidTypography.caption1, color = ink.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text(stringResource(R.string.cinema_watch_with_me), style = LiquidTypography.caption1.copy(fontWeight = FontWeight.SemiBold), color = ink, modifier = Modifier.padding(top = 3.dp))
        }
        Box(Modifier.size(38.dp).clip(CircleShape).background(ink.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.PlayArrow, stringResource(R.string.play), tint = ink, modifier = Modifier.size(25.dp)) }
    }
}
