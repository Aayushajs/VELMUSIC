package com.sanayu.music.ui.liquid.call

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.telecom.PhoneAccount
import android.telecom.TelecomManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.WifiCalling3
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.sanayu.music.R
import com.sanayu.music.call.InternetCallsKey
import com.sanayu.music.sim.SimOwnCallActivity
import com.sanayu.music.sim.SimPartner
import com.sanayu.music.sim.SimRole
import com.sanayu.music.sim.e164
import com.sanayu.music.sim.masked
import com.sanayu.music.ui.component.menuSurface
import com.sanayu.music.ui.liquid.ButtonTone
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidSwitch
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.ui.liquid.liquidPanel
import com.sanayu.music.ui.liquid.together.Monogram
import com.sanayu.music.utils.rememberPreference
import kotlinx.coroutines.launch
import timber.log.Timber

/** Whether this phone can make a normal call at all. */
internal fun hasSim(context: Context) = context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)

/**
 * How to call the partner of [pair]: a normal call over the SIM, or one over the internet, with or without a picture.
 * It looks like the call it leads to: the same face, the same round buttons. Returns what opens it.
 *
 * Everything a normal call needs is asked for in here: the number, once, and whether that call makes way for others.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberCallSheet(pair: String, name: String, viewModel: SimPriorityViewModel = hiltViewModel()): () -> Unit {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    var open by rememberSaveable { mutableStateOf(false) }
    val askToCall = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // Also after a no: the Phone app then opens with the number in it.
        viewModel.withNumber(pair) { number -> number?.let { callSim(context, pair, it, viewModel.role) } }
    }
    fun callSim(number: String) {
        if (SimOwnCallActivity.allowed(context)) callSim(context, pair, number, viewModel.role)
        else askToCall.launch(SimOwnCallActivity.PERMISSIONS)
    }

    if (open) {
        val scope = rememberCoroutineScope()
        val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val partner by remember(pair) { viewModel.partner(pair) }.collectAsState(null)
        val saved by remember(pair) { viewModel.saved(pair) }.collectAsState(null)
        val internet by rememberPreference(InternetCallsKey, true)
        val sim = remember { hasSim(context) }
        val switch = rememberSimSwitch(pair, viewModel)
        // Null while the number isn't being asked for; otherwise whether it is to be called right after.
        var entering by rememberSaveable { mutableStateOf<Boolean?>(null) }
        fun leave(then: () -> Unit) {
            scope.launch { state.hide() }.invokeOnCompletion { open = false; then() }
        }
        ModalBottomSheet(
            onDismissRequest = { open = false },
            sheetState = state,
            shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
            containerColor = menuSurface(),
            contentColor = Liquid.colors.label,
        ) {
            Column(
                Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).animateContentSize().padding(horizontal = PageMargin).padding(bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when (val callAfter = entering) {
                    null -> {
                        Who(name, partner?.avatar)
                        Row(Modifier.fillMaxWidth().padding(top = 22.dp)) {
                            // The colour a phone's own call button has: this one leaves the app for it.
                            if (sim) Way(Icons.Rounded.Call, stringResource(R.string.call_way_sim), Liquid.colors.green, Color.White) {
                                viewModel.withNumber(pair) { number -> if (number == null) entering = true else leave { callSim(number) } }
                            }
                            if (internet) {
                                Way(Icons.Rounded.WifiCalling3, stringResource(R.string.call_way_net)) { leave { call(context, pair, video = false) } }
                                Way(Icons.Rounded.Videocam, stringResource(R.string.call_way_video)) { leave { call(context, pair, video = true) } }
                            }
                        }
                        // Only about the normal call, and only once it has been made: a call over the internet needs no number.
                        saved?.takeIf { sim }?.let { now ->
                            Column(Modifier.padding(top = 20.dp).fillMaxWidth().liquidPanel()) {
                                Number(now) { entering = false }
                                // While Sanayu still is the Phone app itself, its page has more to say than fits here.
                                if (viewModel.role.supported && !switch.phoneApp) MakeWay(now, switch.held) { want ->
                                    if (want) viewModel.ifLinked(pair, switch.turnOn) else viewModel.turnOff(pair)
                                }
                            }
                        }
                    }
                    else -> NumberForm(name, stringResource(if (callAfter) R.string.call_sim_save_and_call else R.string.call_sim_save), { viewModel.takenBy(pair, it) }) { number ->
                        viewModel.save(pair, number) { if (callAfter) leave { callSim(number) } else entering = null }
                    }
                }
            }
        }
    }
    return { focus.clearFocus(); open = true }
}

@Composable
private fun Who(name: String, face: String?) {
    Monogram(name.ifBlank { " " }, size = 72.dp, face = face)
    Text(name, style = LiquidTypography.title2, color = Liquid.colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 12.dp))
}

/** Which number a normal call from this room goes to. */
@Composable
private fun Number(saved: SimPartner, onChange: () -> Unit) {
    val colors = Liquid.colors
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = stringResource(R.string.sim_change_contact), onClick = onChange).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 14.dp)) {
            Text(stringResource(R.string.call_number_for), style = LiquidTypography.body, color = colors.label)
            Text(masked(saved.number), style = LiquidTypography.footnote, color = colors.secondaryLabel, modifier = Modifier.padding(top = 3.dp))
        }
        Text(stringResource(R.string.call_number_change), style = LiquidTypography.subheadline.copy(fontWeight = FontWeight.Medium), color = colors.accent)
    }
}

@Composable
private fun RowScope.Way(icon: ImageVector, label: String, ground: Color = Liquid.colors.fill, ink: Color = Liquid.colors.label, onClick: () -> Unit) {
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(64.dp).background(ground, CircleShape), contentAlignment = Alignment.Center) { Icon(icon, null, tint = ink, modifier = Modifier.size(28.dp)) }
        Text(label, style = LiquidTypography.footnote, color = Liquid.colors.label, maxLines = 1, modifier = Modifier.padding(top = 8.dp))
    }
}

/** SIM Call Priority, where it matters: next to the call it ends. */
@Composable
private fun MakeWay(saved: SimPartner, allowed: Boolean, onChange: (Boolean) -> Unit) {
    val colors = Liquid.colors
    val on = saved.on && allowed
    val hours = saved.hours
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 14.dp)) {
            Text(stringResource(R.string.call_make_way), style = LiquidTypography.body, color = colors.label)
            Text(
                when {
                    saved.on && !allowed -> stringResource(R.string.sim_state_no_role)
                    on && hours != null && minuteNow() !in hours -> stringResource(R.string.sim_on_again, clock(LocalContext.current, hours.from))
                    else -> stringResource(R.string.call_make_way_about)
                },
                style = LiquidTypography.footnote, color = if (saved.on && !allowed) colors.destructive else colors.secondaryLabel, modifier = Modifier.padding(top = 3.dp),
            )
        }
        LiquidSwitch(on, onCheckedChange = null)
    }
}

/** The partner's number, typed or taken from one contact, and looked at in full before it is kept. */
@Composable
private fun NumberForm(name: String, action: String, takenBy: suspend (String) -> String?, onNumber: (String) -> Unit) {
    val colors = Liquid.colors
    val context = LocalContext.current
    // Not saved with the page: it's a phone number.
    var text by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    val field = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    // Another room's number, and whose; said once before it is taken from there.
    var taken by remember { mutableStateOf<Pair<String, String>?>(null) }
    fun done() {
        val number = e164(context, text)
        if (number == null) { wrong = true; return }
        scope.launch {
            val whose = if (taken?.first == number) null else takenBy(number)
            if (whose == null) onNumber(number) else taken = number to whose
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.data?.takeIf { result.resultCode == Activity.RESULT_OK }?.let { text = numberOf(context, it).orEmpty(); wrong = false; taken = null }
    }
    LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
    Text(stringResource(R.string.call_number_title, name), style = LiquidTypography.title3, color = colors.label, textAlign = TextAlign.Center)
    Row(Modifier.padding(top = 18.dp).fillMaxWidth().height(56.dp).liquidPanel(CircleShape).padding(start = 20.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            value = text,
            onValueChange = { new -> text = new.filter { it.isDigit() || it in "+ -()" }.take(24); wrong = false; taken = null },
            singleLine = true,
            textStyle = LiquidTypography.body.copy(color = colors.label),
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { done() }),
            modifier = Modifier.weight(1f).focusRequester(field),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) Text(stringResource(R.string.sim_type_hint), style = LiquidTypography.body, color = colors.secondaryLabel)
                    inner()
                }
            },
        )
        Box(
            Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) {
                try {
                    pick.launch(Intent(Intent.ACTION_PICK).setType(ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE))
                } catch (e: ActivityNotFoundException) {
                    Timber.tag("Sim").w("no contacts to pick from")
                }
            },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Contacts, stringResource(R.string.sim_choose_contact), tint = colors.accent, modifier = Modifier.size(22.dp)) }
    }
    Text(
        taken?.takeIf { !wrong }?.let { stringResource(R.string.sim_taken, it.second) } ?: stringResource(if (wrong) R.string.sim_type_wrong else R.string.call_number_stays),
        style = LiquidTypography.footnote, color = if (wrong || taken != null) colors.destructive else colors.secondaryLabel, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp, bottom = 18.dp),
    )
    LiquidButton(action, ::done, Modifier.fillMaxWidth(), tone = ButtonTone.Filled, enabled = text.isNotBlank())
}

/** With this app's own page, unless this is the Phone app and has one for every call, or may not know about calls. */
private fun callSim(context: Context, pair: String, number: String, role: SimRole) =
    if (SimOwnCallActivity.allowed(context) && !role.isPhoneApp) SimOwnCallActivity.call(context, pair) else dial(context, number)

/** Android places the call and the owner's own Phone app shows it. Where that isn't allowed, that app opens with the number in it. */
private fun dial(context: Context, number: String) {
    val to = Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null)
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
        try {
            return context.getSystemService(TelecomManager::class.java).placeCall(to, Bundle())
        } catch (e: SecurityException) {
            Timber.tag("Sim").w("not allowed to dial")
        }
    }
    try {
        context.startActivity(Intent(Intent.ACTION_DIAL, to))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, R.string.sim_cannot_dial, Toast.LENGTH_LONG).show()
    }
}
