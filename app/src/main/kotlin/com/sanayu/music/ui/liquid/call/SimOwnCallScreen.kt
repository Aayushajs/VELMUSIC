package com.sanayu.music.ui.liquid.call

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sanayu.music.R
import com.sanayu.music.sim.SimPhase
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.LocalLiquidColors
import com.sanayu.music.ui.liquid.liquidDarkColors
import com.sanayu.music.ui.liquid.together.Monogram

/** A normal call made from here. What only the Phone app can do is one tap away in the Phone app. */
@Composable
internal fun SimOwnCallScreen(name: String, face: String?, phase: SimPhase, forAnother: Boolean, onPhoneApp: () -> Unit, onEnd: () -> Unit) = CompositionLocalProvider(LocalLiquidColors provides liquidDarkColors()) {
    Box(Modifier.fillMaxSize().background(Night)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(84.dp))
                Monogram(name.ifBlank { " " }, size = 128.dp, face = face)
                Text(name, style = LiquidTypography.title1, color = Color.White, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 18.dp))
                Text(
                    stringResource(when (phase) { SimPhase.Dialing -> R.string.call_calling; SimPhase.Ended -> if (forAnother) R.string.sim_own_for_another else R.string.call_ended; else -> R.string.call_way_sim }),
                    style = LiquidTypography.body, color = Color.White.copy(alpha = 0.86f), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            if (phase != SimPhase.Ended) Column(Modifier.padding(horizontal = 28.dp).padding(bottom = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.sim_own_more), style = LiquidTypography.footnote, color = Color.White.copy(alpha = 0.74f), textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 22.dp))
                Row(Modifier.widthIn(max = 460.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Key(Icons.Rounded.Dialpad, stringResource(R.string.sim_phone_app), on = false, size = 70.dp, onClick = onPhoneApp)
                    Key(Icons.Rounded.CallEnd, stringResource(R.string.call_key_end), on = false, ground = Red, size = 70.dp, onClick = onEnd)
                }
            }
        }
    }
}
