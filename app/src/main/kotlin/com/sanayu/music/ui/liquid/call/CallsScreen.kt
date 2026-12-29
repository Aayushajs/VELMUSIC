package com.sanayu.music.ui.liquid.call

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallMissed
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.sanayu.music.R
import com.sanayu.music.call.CallActivity
import com.sanayu.music.call.CallManager
import com.sanayu.music.call.CallNotifications
import com.sanayu.music.call.CallPermissions
import com.sanayu.music.call.PastCall
import com.sanayu.music.call.callClock
import com.sanayu.music.partner.PartnerRepository
import com.sanayu.music.ui.liquid.ActivityIndicator
import com.sanayu.music.ui.liquid.ButtonTone
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidBackButton
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.ui.liquid.together.Monogram
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class CallsViewModel @Inject constructor(
    private val repository: PartnerRepository,
    private val notifications: CallNotifications,
    calls: CallManager,
) : ViewModel() {
    val ongoing = calls.state

    /** Null while it loads; a failure is told apart from there being none. */
    val past = MutableStateFlow<Result<List<PastCall>>?>(null)

    fun partner(pair: String) = repository.partners.map { all -> all.firstOrNull { it.id == pair } }

    fun load(pair: String) {
        notifications.clearMissed(pair)
        viewModelScope.launch {
            val now = repository.calls(pair)
            // What was there stays when it can't be fetched anew.
            if (now != null) past.value = Result.success(now)
            else if (past.value?.isSuccess != true) past.value = Result.failure(IllegalStateException())
        }
    }
}

/** The partner, a voice or a video call away, and the calls there have been. */
@Composable
fun CallsScreen(navController: NavController, pair: String, viewModel: CallsViewModel = hiltViewModel()) {
    val colors = Liquid.colors
    val context = LocalContext.current
    val partner by remember(pair) { viewModel.partner(pair) }.collectAsState(null)
    val past by viewModel.past.collectAsState()
    val ongoing by viewModel.ongoing.collectAsState()
    val name = partner?.name.orEmpty()
    // The server writes a call down when it ends.
    LaunchedEffect(pair, ongoing?.live) { if (ongoing?.live != true) viewModel.load(pair) }
    val askHow = rememberCallSheet(pair, name)
    var fullScreen by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        fullScreen = CallPermissions.fullScreen(context)
        onPauseOrDispose { }
    }

    Column(Modifier.fillMaxSize().background(colors.background).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            LiquidBackButton(onClick = { navController.navigateUp() })
            Text(stringResource(R.string.calls_title), style = LiquidTypography.headline, color = colors.label, modifier = Modifier.padding(start = 14.dp))
        }
        LazyColumn(contentPadding = PaddingValues(horizontal = PageMargin, vertical = 10.dp)) {
            item {
                Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Monogram(name.ifBlank { " " }, size = 92.dp, face = partner?.avatar)
                    Text(name, style = LiquidTypography.title2, color = colors.label, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp, bottom = 16.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val live = ongoing?.live == true
                        LiquidButton(stringResource(if (live) R.string.call_return else R.string.call_how), { if (live) call(context, pair, false) else askHow() }, Modifier.weight(1f), Icons.Rounded.Call, ButtonTone.Filled, enabled = partner?.joined == true)
                        if (!live) LiquidButton(stringResource(R.string.call_video), { call(context, pair, true) }, Modifier.weight(1f), Icons.Rounded.Videocam, enabled = partner?.joined == true)
                    }
                }
            }
            if (!fullScreen) item {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(RoundedCornerShape(18.dp)).background(colors.tertiaryFill)
                        .clickable { runCatching { context.startActivity(CallPermissions.fullScreenSettings(context)) } }.padding(16.dp)
                ) {
                    Text(stringResource(R.string.call_full_screen_title), style = LiquidTypography.headline, color = colors.label)
                    Text(stringResource(R.string.call_full_screen_message), style = LiquidTypography.subheadline, color = colors.secondaryLabel, modifier = Modifier.padding(top = 4.dp))
                }
            }
            val list = past?.getOrNull()
            if (list.isNullOrEmpty()) item {
                Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                    if (past == null) ActivityIndicator()
                    else Text(stringResource(if (list == null) R.string.partner_unreachable else R.string.calls_empty), style = LiquidTypography.body, color = colors.secondaryLabel, textAlign = TextAlign.Center)
                }
            } else items(list, key = { it.id }) { PastRow(it) { call(context, pair, it.video) } }
        }
    }
}

/** Starts a call, or goes back to the one that is on. */
internal fun call(context: Context, pair: String, video: Boolean) = context.startActivity(CallActivity.place(context, pair, video))

@Composable
private fun PastRow(call: PastCall, onClick: () -> Unit) {
    val colors = Liquid.colors
    val context = LocalContext.current
    val ink = if (call.missed) colors.destructive else colors.label
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            when { call.missed -> Icons.AutoMirrored.Rounded.CallMissed; call.mine -> Icons.AutoMirrored.Rounded.CallMade; else -> Icons.AutoMirrored.Rounded.CallReceived },
            null, tint = if (call.missed) colors.destructive else colors.secondaryLabel, modifier = Modifier.size(22.dp),
        )
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(stringResource(call.title()), style = LiquidTypography.body.copy(fontWeight = FontWeight.Medium), color = ink)
            Text(
                DateUtils.getRelativeDateTimeString(context, call.at, DateUtils.MINUTE_IN_MILLIS, DateUtils.WEEK_IN_MILLIS, 0).toString() +
                    if (call.durationMs > 0) " · " + callClock(call.durationMs) else "",
                style = LiquidTypography.footnote, color = colors.secondaryLabel,
            )
        }
        Icon(if (call.video) Icons.Rounded.Videocam else Icons.Rounded.Call, null, tint = colors.accent, modifier = Modifier.size(22.dp))
    }
    Spacer(Modifier.height(1.dp))
}

private fun PastCall.title(): Int = when {
    missed -> R.string.calls_missed
    outcome == "declined" -> R.string.call_end_declined
    outcome == "busy" -> R.string.call_end_busy
    outcome == "missed" -> R.string.call_end_no_answer
    outcome == "cancelled" -> R.string.call_end_cancelled
    outcome == "failed" -> R.string.calls_failed
    mine -> R.string.calls_outgoing
    else -> R.string.calls_incoming
}
