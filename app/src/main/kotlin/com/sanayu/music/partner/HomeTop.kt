package com.sanayu.music.partner

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.sanayu.music.LocalPlayerConnection
import com.sanayu.music.R
import com.sanayu.music.constants.ListenTogetherUsernameKey
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.LocalPageCovered
import com.sanayu.music.ui.liquid.customize.CustomizeLook
import com.sanayu.music.ui.liquid.home.HomeInset
import com.sanayu.music.ui.liquid.rememberArtworkTones
import com.sanayu.music.ui.liquid.statusBarHeight
import com.sanayu.music.ui.liquid.together.LocalTogether
import com.sanayu.music.ui.liquid.together.openPartner
import com.sanayu.music.ui.utils.resize
import com.sanayu.music.utils.rememberPreference
import java.time.LocalDate
import java.time.LocalTime

/**
 * The head of Home: today's weather in the colour of the song that's on, a greeting by name, and
 * the two birds, who are the way into the couple's own page.
 */
@Composable
internal fun HomeTop(navController: NavController, viewModel: PartnerViewModel = hiltViewModel()) {
    val partner = viewModel.partner.collectAsState().value
    val connection = LocalPlayerConnection.current
    val song = connection?.mediaMetadata?.collectAsState()?.value
    val playing = connection?.isPlaying?.collectAsState()?.value == true
    val room = LocalTogether.current?.state?.collectAsState()?.value
    val together = room?.isLive == true && room.pairId != null && room.pairId == partner?.id && room.listeners > 1
    val (myName) = rememberPreference(ListenTogetherUsernameKey, "")
    val covered by LocalPageCovered.current
    val today = remember { LocalDate.now() }
    val month = today.monthValue
    val hour = remember { LocalTime.now().hour }
    val season = if (partner?.weather == false) null else partner?.season ?: seasonFor(song?.title.takeIf { playing }, month)
    val tones = rememberArtworkTones(song?.thumbnailUrl?.resize(120, 120), (season ?: Season.Fireflies).tones())
    // Still under the open player: nobody sees it there.
    val time = rememberSceneTime(moving = CustomizeLook.animations && !covered)

    Box(Modifier.fillMaxWidth()) {
        SkyScene(
            season, tones, time,
            Modifier
                .matchParentSize()
                // Melts into the page instead of ending on a line.
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(Brush.verticalGradient(0.55f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
                },
            ground = false,
        )
        Column(Modifier.fillMaxWidth()) {
            Spacer(Modifier.height(statusBarHeight() + 66.dp))
            Text(
                greeting(hour, myName),
                style = LiquidTypography.title1,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = HomeInset),
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .clickable(interactionSource = null, indication = null, onClickLabel = stringResource(R.string.home_our_room)) { navController.openPartner(partner?.id?.ifEmpty { null }) },
            ) {
                BirdsOnWire(
                    me = Bird(MyBird, Color.White, awake = true),
                    partner = if (partner?.joined == true) Bird(PartnerBird, Color(0xFFFFE1DA), awake = together) else null,
                    season = season,
                    playing = playing,
                    time = time,
                    modifier = Modifier.fillMaxWidth().height(158.dp),
                )
            }
            partner?.takeIf { it.joined }?.let { datesLine(it, today) }?.let { line ->
                Text(
                    line,
                    style = LiquidTypography.footnote.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(horizontal = HomeInset).padding(bottom = 10.dp),
                )
            }
            Row(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(horizontal = HomeInset)
                    .padding(bottom = 20.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.26f))
                    .clickable { navController.openPartner(partner?.id?.ifEmpty { null }) }
                    .padding(start = 18.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val name = partner?.name.orEmpty()
                Text(
                    when {
                        partner?.joined != true -> stringResource(R.string.partner_row_unpaired)
                        together && playing -> stringResource(R.string.home_hearing_together, name)
                        partner.room != null -> partner.room
                        else -> stringResource(R.string.partner_open_room, name)
                    },
                    style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                val unread = partner?.unread ?: 0
                if (unread > 0) Text(
                    unread.toString(),
                    style = LiquidTypography.caption1.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    modifier = Modifier.padding(start = 8.dp).background(Color(0xFFD81B4A), CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
                )
                Icon(Icons.Rounded.ChevronRight, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun greeting(hour: Int, name: String): String {
    val hello = stringResource(
        when (hour) {
            in 5..11 -> R.string.home_good_morning
            in 12..16 -> R.string.home_good_afternoon
            else -> R.string.home_good_evening
        }
    )
    return if (name.isBlank()) hello else stringResource(R.string.home_greeting_name, hello, name.trim())
}
