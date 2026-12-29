package com.sanayu.music.ui.liquid.call

import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhonePaused
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sanayu.music.R
import com.sanayu.music.call.AudioRoute
import com.sanayu.music.call.callClock
import com.sanayu.music.call.text
import com.sanayu.music.sim.SimCall
import com.sanayu.music.sim.SimPhase
import com.sanayu.music.sim.SimPhone
import com.sanayu.music.sim.SimSound
import com.sanayu.music.ui.liquid.LiquidPullDownMenu
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.LocalLiquidColors
import com.sanayu.music.ui.liquid.MenuAction
import com.sanayu.music.ui.liquid.liquidDarkColors
import com.sanayu.music.ui.liquid.together.Monogram
import kotlinx.coroutines.delay

/** The SIM calls there are: the one being talked in, and what else is ringing or waiting. */
@RequiresApi(29)
@Composable
fun SimCallScreen(calls: List<SimCall>, sound: SimSound, madeWay: String?, phone: SimPhone, onAdd: () -> Unit) = CompositionLocalProvider(LocalLiquidColors provides liquidDarkColors()) {
    val ringing = calls.firstOrNull { it.phase == SimPhase.Ringing }
    val talking = calls.firstOrNull { it.phase == SimPhase.Active || it.phase == SimPhase.Dialing || it.phase == SimPhase.Other }
        ?: calls.firstOrNull { it.phase == SimPhase.Holding }
    val main = talking ?: ringing ?: calls.lastOrNull()
    var keypad by remember(main?.id) { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(Night)) {
        if (main != null) Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            val aside = calls.filter { it.id != main.id && it.phase != SimPhase.Ended }
            aside.forEach { Aside(it, main, phone) }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(if (keypad || aside.isNotEmpty()) 28.dp else 84.dp))
                val name = main.name ?: stringResource(R.string.sim_private_number)
                if (!keypad) Monogram(name, size = 128.dp)
                Spacer(Modifier.height(18.dp))
                Text(name, style = LiquidTypography.title1, color = Color.White, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                listOfNotNull(main.number, main.sim).takeIf { it.isNotEmpty() }?.let { Text(it.joinToString(" · "), style = LiquidTypography.subheadline, color = Color.White.copy(alpha = 0.74f), modifier = Modifier.padding(top = 4.dp)) }
                Spacer(Modifier.height(6.dp))
                SimStatus(main)
                if (madeWay != null && ringing != null) Note(stringResource(R.string.sim_made_way, madeWay))
            }
            when {
                main.phase == SimPhase.Ended -> Spacer(Modifier.height(120.dp))
                main.phase == SimPhase.Ringing -> Row(Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(bottom = 44.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Key(Icons.Rounded.CallEnd, stringResource(R.string.call_decline), on = false, ground = Red, size = 70.dp) { phone.hangUp(main.id) }
                    Key(Icons.Rounded.Call, stringResource(R.string.call_accept), on = false, ground = Green, size = 70.dp) { phone.answer(main.id) }
                }
                main.sims.isNotEmpty() -> Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    main.sims.forEach { sim -> Wide(sim.label) { phone.choose(main.id, sim) } }
                    Spacer(Modifier.height(16.dp))
                    Key(Icons.Rounded.CallEnd, stringResource(R.string.call_key_end), on = false, ground = Red, size = 70.dp, named = false) { phone.hangUp(main.id) }
                }
                else -> {
                    if (keypad) Pad(Modifier.padding(bottom = 14.dp), onHold = { digit, down -> phone.key(main.id, digit, down) })
                    main.waitingDigits?.let { digits ->
                        Text(stringResource(R.string.sim_send_digits, digits), style = LiquidTypography.footnote, color = Color.White, textAlign = TextAlign.Center)
                        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Pill(stringResource(R.string.call_not_now)) { phone.dialOn(main.id, false) }
                            Pill(stringResource(R.string.send)) { phone.dialOn(main.id, true) }
                        }
                    }
                    Keys(main, sound, keypad, alone = aside.isEmpty(), phone, onKeypad = { keypad = !keypad }, onAdd = onAdd)
                }
            }
        }
    }
}

@Composable
private fun SimStatus(call: SimCall) {
    val running = call.phase == SimPhase.Active && call.since > 0
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(running, call.since) {
        while (running) {
            now = System.currentTimeMillis()
            delay(1_000 - (now - call.since).mod(1_000L))
        }
    }
    val text = when (call.phase) {
        SimPhase.Active -> if (running) callClock((now - call.since).coerceAtLeast(0)) else stringResource(R.string.call_active)
        SimPhase.Ringing -> stringResource(if (call.bySim) R.string.sim_incoming else R.string.sim_incoming_other)
        SimPhase.Dialing -> stringResource(R.string.call_calling)
        SimPhase.Holding -> stringResource(R.string.sim_on_hold)
        SimPhase.Other -> if (call.sims.isNotEmpty()) stringResource(R.string.sim_choose) else stringResource(R.string.call_connecting)
        SimPhase.Ended -> call.ending ?: stringResource(R.string.call_ended)
    }
    // The clock isn't read out every second.
    val spoken = if (running) Modifier else Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    Text(text, style = LiquidTypography.body, color = Color.White.copy(alpha = 0.86f), textAlign = TextAlign.Center, modifier = spoken)
}

/** Another call than the main one: ringing in between, or on hold. */
@RequiresApi(29)
@Composable
private fun Aside(call: SimCall, main: SimCall, phone: SimPhone) {
    Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color.White.copy(alpha = 0.14f)).padding(16.dp)) {
        Text(call.name ?: stringResource(R.string.sim_private_number), style = LiquidTypography.headline, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        SimStatus(call)
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (call.phase == SimPhase.Ringing) {
                Pill(stringResource(R.string.call_decline), Red, Modifier.weight(1f)) { phone.hangUp(call.id) }
                Pill(stringResource(R.string.sim_end_and_answer), Color.White.copy(alpha = 0.18f), Modifier.weight(1f)) { phone.endAndAnswer(call.id) }
                if (main.canWait) Pill(stringResource(R.string.sim_hold_and_answer), Green, Modifier.weight(1f)) { phone.answer(call.id) }
            } else if (call.phase == SimPhase.Holding) {
                Pill(stringResource(R.string.sim_swap), modifier = Modifier.weight(1f)) { phone.hold(call.id, false) }
                Pill(stringResource(R.string.call_key_end), Red, Modifier.weight(1f)) { phone.hangUp(call.id) }
            }
        }
    }
}

@RequiresApi(29)
@Composable
private fun Keys(call: SimCall, sound: SimSound, keypad: Boolean, alone: Boolean, phone: SimPhone, onKeypad: () -> Unit, onAdd: () -> Unit) {
    var routes by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 460.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Key(if (sound.muted) Icons.Rounded.MicOff else Icons.Rounded.Mic, stringResource(R.string.call_key_mute), on = sound.muted, state = stringResource(if (sound.muted) R.string.call_on else R.string.call_off)) { phone.mute(!sound.muted) }
            Key(Icons.Rounded.Dialpad, stringResource(R.string.sim_keypad), on = keypad, onClick = onKeypad)
            Box {
                Key(sound.route.icon(), stringResource(if (sound.routes.size > 2) sound.route.text() else R.string.call_route_speaker), on = sound.route == AudioRoute.Speaker, state = stringResource(sound.route.text())) {
                    if (sound.routes.size > 2) routes = true
                    else phone.route(if (sound.route == AudioRoute.Speaker) sound.routes.firstOrNull { it != AudioRoute.Speaker } ?: AudioRoute.Speaker else AudioRoute.Speaker)
                }
                LiquidPullDownMenu(expanded = routes, onDismiss = { routes = false }, entries = sound.routes.sorted().map { route -> MenuAction(stringResource(route.text()), route.icon(), checked = route == sound.route) { phone.route(route) } }, alignEnd = false)
            }
        }
        if (!keypad) Row(Modifier.padding(top = 14.dp).widthIn(max = 460.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            if (call.canHold) Key(if (call.phase == SimPhase.Holding) Icons.Rounded.PhonePaused else Icons.Rounded.Pause, stringResource(R.string.sim_hold), on = call.phase == SimPhase.Holding) { phone.hold(call.id, call.phase != SimPhase.Holding) }
            if (call.canMerge) Key(Icons.AutoMirrored.Rounded.CallMerge, stringResource(R.string.sim_merge), on = false) { phone.merge(call.id) }
            if (alone && call.phase != SimPhase.Dialing) Key(Icons.Rounded.Add, stringResource(R.string.sim_add), on = false, onClick = onAdd)
        }
        Spacer(Modifier.height(22.dp))
        Key(Icons.Rounded.CallEnd, stringResource(R.string.call_key_end), on = false, ground = Red, size = 70.dp, named = false) { phone.hangUp(call.id) }
    }
}

@Composable
private fun Note(text: String) = Text(
    text, style = LiquidTypography.footnote, color = Color.White, textAlign = TextAlign.Center,
    modifier = Modifier.padding(top = 18.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.35f)).padding(horizontal = 14.dp, vertical = 8.dp),
)

@Composable
private fun Pill(text: String, ground: Color = Color.White.copy(alpha = 0.18f), modifier: Modifier = Modifier, onClick: () -> Unit) = Box(
    modifier.height(46.dp).clip(CircleShape).background(ground).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp), contentAlignment = Alignment.Center,
) { Text(text, style = LiquidTypography.subheadline, color = Color.White, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis) }

@Composable
private fun Wide(text: String, onClick: () -> Unit) = Pill(text, modifier = Modifier.padding(vertical = 5.dp).widthIn(max = 460.dp).fillMaxWidth(), onClick = onClick)

private val PAD = listOf("1" to "", "2" to "ABC", "3" to "DEF", "4" to "GHI", "5" to "JKL", "6" to "MNO", "7" to "PQRS", "8" to "TUV", "9" to "WXYZ", "*" to "", "0" to "+", "#" to "")

/** [onHold] hears a key go down and up, for the tones in a call; [onTap] and [onLong] are for dialling. */
@Composable
private fun Pad(modifier: Modifier = Modifier, onHold: ((Char, Boolean) -> Unit)? = null, onTap: (Char) -> Unit = {}, onLong: (Char) -> Unit = {}) {
    Column(modifier.widthIn(max = 340.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PAD.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                row.forEach { (digit, letters) ->
                    val key = digit[0]
                    val touch = if (onHold != null) Modifier.pointerInput(key) {
                        awaitEachGesture {
                            awaitFirstDown()
                            onHold(key, true)
                            waitForUpOrCancellation()
                            onHold(key, false)
                        }
                    } else Modifier.pointerInput(key) { detectTapGestures(onTap = { onTap(key) }, onLongPress = { onLong(key) }) }
                    Column(
                        Modifier.size(68.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f)).then(touch).semantics {
                            contentDescription = digit
                            role = Role.Button
                            onClick { if (onHold != null) { onHold(key, true); onHold(key, false) } else onTap(key); true }
                        },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        Text(digit, style = LiquidTypography.title2, color = Color.White)
                        if (letters.isNotEmpty()) Text(letters, style = LiquidTypography.caption2, color = Color.White.copy(alpha = 0.66f))
                    }
                }
            }
        }
    }
}

/** Dialling by hand, or a number tapped in another app. */
@Composable
fun SimDialScreen(number: String, onNumber: (String) -> Unit, onDial: () -> Unit, onVoicemail: () -> Unit, onClose: () -> Unit) = CompositionLocalProvider(LocalLiquidColors provides liquidDarkColors()) {
    Box(Modifier.fillMaxSize().background(Night)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(bottom = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) { Key(Icons.Rounded.Close, stringResource(R.string.call_close), on = false, size = 44.dp, named = false, onClick = onClose) }
            Text(number.ifEmpty { stringResource(R.string.sim_enter_number) }, style = LiquidTypography.title1, color = Color.White.copy(alpha = if (number.isEmpty()) 0.6f else 1f), textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp))
            Pad(onTap = { onNumber(number + it) }, onLong = {
                when {
                    it == '0' -> onNumber("$number+")
                    it == '1' && number.isEmpty() -> onVoicemail()
                    else -> onNumber(number + it)
                }
            })
            Spacer(Modifier.height(24.dp))
            Row(Modifier.widthIn(max = 340.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Spacer(Modifier.size(78.dp))
                Key(Icons.Rounded.Call, stringResource(R.string.sim_dial), on = false, ground = Green, size = 70.dp, named = false, onClick = onDial)
                Box(Modifier.size(78.dp), contentAlignment = Alignment.TopCenter) { if (number.isNotEmpty()) Key(Icons.AutoMirrored.Rounded.Backspace, stringResource(R.string.sim_delete), on = false, size = 70.dp, named = false) { onNumber(number.dropLast(1)) } }
            }
        }
    }
}
