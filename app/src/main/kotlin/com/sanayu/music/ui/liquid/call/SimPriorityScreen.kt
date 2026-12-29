package com.sanayu.music.ui.liquid.call

import android.app.Activity
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.ContactsContract
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.sanayu.music.R
import com.sanayu.music.partner.PartnerRepository
import com.sanayu.music.sim.SimDialActivity
import com.sanayu.music.sim.SimHours
import com.sanayu.music.sim.SimNumbers
import com.sanayu.music.sim.SimRole
import com.sanayu.music.sim.SimSight
import com.sanayu.music.sim.e164
import com.sanayu.music.sim.masked
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidAlert
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.settings.SettingsActionRow
import com.sanayu.music.ui.liquid.settings.SettingsPage
import com.sanayu.music.ui.liquid.settings.SettingsRow
import com.sanayu.music.ui.liquid.settings.SettingsSection
import com.sanayu.music.ui.liquid.settings.SettingsToggleRow
import com.sanayu.music.ui.liquid.settings.SettingsValueRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject

@HiltViewModel
class SimPriorityViewModel @Inject constructor(private val repository: PartnerRepository, private val numbers: SimNumbers, val role: SimRole) : ViewModel() {
    fun partner(pair: String) = repository.partners.map { all -> all.firstOrNull { it.id == pair } }
    fun saved(pair: String) = numbers.saved.map { it?.get(pair) }
    fun save(pair: String, number: String, then: () -> Unit) { viewModelScope.launch { numbers.save(pair, number); then() } }

    /** Android may close the app when it stops being the Phone app, so that comes last. */
    fun turnOn(pair: String) { viewModelScope.launch { numbers.setOn(pair, true); if (role.answered && role.missing.isEmpty()) role.leavePhoneApp(staying = pair) } }

    fun turnOff(pair: String) { viewModelScope.launch { numbers.setOn(pair, false) } }
    fun setHours(pair: String, hours: SimHours?) { viewModelScope.launch { numbers.setHours(pair, hours) } }
    fun remove(pair: String) { viewModelScope.launch { numbers.remove(pair) } }

    /** Without this pair there is no reason left to be the Phone app. */
    fun isLast(pair: String) = role.isPhoneApp && numbers.saved.value.orEmpty().none { (id, saved) -> id != pair && saved.on }

    /**
     * Asks the server whether the two are still linked, before anything is built on it. Without a quick answer it goes by
     * what this phone knows: the question stays open, and if they turn out not to be linked, that ends this as well.
     */
    fun ifLinked(pair: String, then: () -> Unit) {
        viewModelScope.launch {
            val asked = viewModelScope.launch { repository.refresh(pair) }
            withTimeoutOrNull(1_500) { asked.join() }
            if (repository.partners.first().any { it.id == pair && it.joined }) then()
        }
    }

    /** Android's question was turned down. */
    fun refused() = numbers.settle()
}

private enum class Step { Setup, Typing, Sure, Role, Closed, Denied, Off, Remove }

/** SIM Call Priority for one pair: on or off, the partner's number, and what the phone allows. */
@Composable
fun SimPriorityScreen(navController: NavController, pair: String, viewModel: SimPriorityViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val app = stringResource(R.string.app_name)
    val partner by remember(pair) { viewModel.partner(pair) }.collectAsState(null)
    val saved by remember(pair) { viewModel.saved(pair) }.collectAsState(null)
    val name = partner?.name.orEmpty()
    val supported = remember { viewModel.role.supported }
    var held by remember { mutableStateOf(viewModel.role.held) }
    var phoneApp by remember { mutableStateOf(viewModel.role.isPhoneApp) }
    var sight by remember { mutableStateOf(viewModel.role.sight()) }
    // The owner went to Android's settings to choose this app there.
    var choosing by rememberSaveable { mutableStateOf(false) }
    var step by rememberSaveable { mutableStateOf<Step?>(null) }
    fun denied() { viewModel.refused(); step = Step.Denied }
    val askPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        held = viewModel.role.held
        if (viewModel.role.missing.isEmpty()) viewModel.turnOn(pair) else denied()
    }
    // Caller ID first, then the permissions; what there is already isn't asked for again.
    fun afterRole() {
        val missing = viewModel.role.missing
        if (!viewModel.role.answered) denied() else if (missing.isEmpty()) viewModel.turnOn(pair) else askPermissions.launch(missing.toTypedArray())
    }
    LifecycleResumeEffect(Unit) {
        held = viewModel.role.held
        phoneApp = viewModel.role.isPhoneApp
        sight = viewModel.role.sight()
        if (choosing) {
            choosing = false
            afterRole()
        }
        onPauseOrDispose { }
    }
    var minute by remember { mutableStateOf(minuteNow()) }
    LaunchedEffect(Unit) { while (true) { minute = minuteNow(); held = viewModel.role.held; phoneApp = viewModel.role.isPhoneApp; delay(5_000) } }
    // Only the permissions are missing: they went when Android gave the calls back to the own Phone app.
    LaunchedEffect(saved?.on == true) { if (saved?.on == true && step == null && !phoneApp && viewModel.role.answered && viewModel.role.missing.isNotEmpty()) step = Step.Role }
    // The number is being chosen because the switch was turned, not only to change it.
    var turningOn by rememberSaveable { mutableStateOf(false) }
    // Not saved with the page: it's a phone number.
    var found by remember { mutableStateOf<String?>(null) }
    var wrong by rememberSaveable { mutableStateOf(false) }

    var askedAt by rememberSaveable { mutableStateOf(0L) }
    val askRole = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        held = viewModel.role.held
        when {
            viewModel.role.answered -> afterRole()
            // Nobody says no this fast: Android was told not to ask again.
            SystemClock.elapsedRealtime() - askedAt < 700 -> step = Step.Closed
            else -> denied()
        }
    }
    fun turnOn() {
        turningOn = false
        if (viewModel.role.held) viewModel.turnOn(pair) else step = Step.Role
    }
    fun check(raw: String?) {
        found = e164(context, raw)
        wrong = found == null
        step = if (wrong) Step.Typing else Step.Sure
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val chosen = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && chosen != null) check(numberOf(context, chosen)) else turningOn = false
    }
    fun contacts() {
        step = null
        try {
            pick.launch(Intent(Intent.ACTION_PICK).setType(ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE))
        } catch (e: ActivityNotFoundException) {
            step = Step.Typing
        }
    }
    fun open(what: Intent) {
        try {
            context.startActivity(what)
        } catch (e: ActivityNotFoundException) {
            context.startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
    fun type() { wrong = false; step = Step.Typing }

    SettingsPage(stringResource(R.string.sim_title), navController) {
        item {
            val on = saved?.on == true
            SettingsSection(footer = stringResource(R.string.sim_footer, name, app)) {
                SettingsToggleRow(
                    title = stringResource(R.string.sim_title),
                    subtitle = saved?.hours.let { hours ->
                        when {
                            !supported -> stringResource(R.string.sim_state_unsupported)
                            on && !held -> stringResource(R.string.sim_state_no_role)
                            on && hours != null && hours.from != hours.to ->
                                if (minute in hours) stringResource(R.string.sim_on_until, clock(context, hours.to)) else stringResource(R.string.sim_on_again, clock(context, hours.from))
                            on -> stringResource(R.string.sim_state_on)
                            else -> stringResource(R.string.sim_state_off)
                        }
                    },
                    checked = on && held,
                    enabled = supported && partner?.joined == true,
                    divider = false,
                    onCheckedChange = { want ->
                        if (!want) { if (viewModel.isLast(pair)) step = Step.Off else viewModel.turnOff(pair) }
                        else viewModel.ifLinked(pair) {
                            if (saved == null) { turningOn = true; step = Step.Setup } else turnOn()
                        }
                    },
                )
            }
        }
        saved?.takeIf { supported }?.let { now -> item {
            val hours = now.hours
            SettingsSection(footer = stringResource(R.string.sim_timer_footer, app)) {
                SettingsToggleRow(
                    title = stringResource(R.string.sim_timer),
                    subtitle = stringResource(when { hours == null -> R.string.sim_timer_always; hours.from == hours.to -> R.string.sim_timer_whole_day; else -> R.string.sim_timer_daily }),
                    checked = hours != null,
                    divider = hours != null,
                    onCheckedChange = { viewModel.setHours(pair, if (it) SimHours.USUAL else null) },
                )
                if (hours != null) {
                    SettingsRow(stringResource(R.string.sim_timer_from), value = clock(context, hours.from), onClick = { pickTime(context, hours.from) { viewModel.setHours(pair, hours.copy(from = it)) } })
                    SettingsRow(stringResource(R.string.sim_timer_to), value = clock(context, hours.to), onClick = { pickTime(context, hours.to) { viewModel.setHours(pair, hours.copy(to = it)) } }, divider = false)
                }
            }
        } }
        if (supported && phoneApp) item {
            SettingsSection(footer = stringResource(R.string.sim_keep_own_footer, app)) {
                SettingsActionRow(stringResource(R.string.sim_keep_own), { step = Step.Role }, divider = false)
            }
        }
        if (supported && phoneApp && sight != SimSight.Full) item {
            SettingsSection(footer = stringResource(if (sight == SimSight.NotOverLock) R.string.sim_sight_lock_message else R.string.sim_sight_off_message, app)) {
                SettingsActionRow(
                    stringResource(when (sight) { SimSight.AllOff -> R.string.sim_sight_all_off; SimSight.CallsOff -> R.string.sim_sight_calls_off; else -> R.string.sim_sight_lock }),
                    { open(viewModel.role.sightSettings()) }, destructive = sight != SimSight.NotOverLock, divider = false,
                )
            }
        }
        item {
            SettingsSection(stringResource(R.string.sim_status)) {
                SettingsRow(stringResource(R.string.sim_number), value = saved?.let { masked(it.number) } ?: stringResource(R.string.sim_not_set))
                SettingsValueRow(stringResource(R.string.sim_phone_app), stringResource(if (phoneApp) R.string.sim_yes else R.string.sim_your_own, app))
                if (supported && !phoneApp) {
                    SettingsValueRow(stringResource(R.string.sim_caller_id), stringResource(if (viewModel.role.answered) R.string.sim_yes else R.string.sim_no, app))
                    SettingsValueRow(stringResource(R.string.sim_permissions), stringResource(if (viewModel.role.missing.isEmpty()) R.string.sim_allowed else R.string.sim_not_allowed))
                }
                SettingsValueRow(stringResource(R.string.sim_control), stringResource(if (supported) R.string.sim_supported else R.string.sim_unsupported), divider = false)
            }
        }
        if (supported && partner?.joined == true) item {
            SettingsSection(footer = stringResource(R.string.sim_privacy)) {
                SettingsActionRow(stringResource(if (saved == null) R.string.sim_choose_contact else R.string.sim_change_contact), { turningOn = false; contacts() })
                SettingsActionRow(stringResource(R.string.sim_type_number), { turningOn = false; type() }, divider = saved != null)
                if (saved != null) SettingsActionRow(stringResource(R.string.sim_remove), { if (viewModel.isLast(pair)) step = Step.Remove else viewModel.remove(pair) }, destructive = true, divider = false)
            }
        }
        if (supported) item {
            SettingsSection(footer = stringResource(R.string.sim_phone_app_footer, app)) {
                if (phoneApp) SettingsActionRow(stringResource(R.string.sim_open_keypad), { open(Intent(context, SimDialActivity::class.java)) })
                SettingsActionRow(stringResource(R.string.sim_choose_phone_app), { open(viewModel.role.chooser()) }, divider = false)
            }
        }
    }

    // An alert is dismissed first, also when it is confirmed.
    when (step) {
        Step.Setup -> LiquidAlert(
            title = stringResource(R.string.sim_setup_title),
            message = stringResource(R.string.sim_setup_message, app),
            confirmLabel = stringResource(R.string.sim_choose_contact),
            dismissLabel = stringResource(R.string.call_not_now),
            onConfirm = ::contacts,
            onDismiss = { step = null },
        ) {
            LiquidButton(stringResource(R.string.sim_type_number), ::type, Modifier.fillMaxWidth().padding(top = 16.dp))
        }
        Step.Typing -> TypeNumber(wrong, onDone = ::check) { step = null }
        Step.Sure -> when (val number = found) {
            // Gone with the page, if that was made anew.
            null -> step = null
            else -> LiquidAlert(
                title = stringResource(R.string.sim_sure),
                message = masked(number),
                confirmLabel = stringResource(R.string.sim_sure_yes),
                onConfirm = { viewModel.save(pair, number) { if (turningOn) turnOn() } },
                onDismiss = { step = null; found = null },
            )
        }
        Step.Role -> LiquidAlert(
            title = stringResource(if (phoneApp) R.string.sim_keep_own else if (viewModel.role.answered) R.string.sim_finish_title else R.string.sim_role_title),
            message = stringResource(if (phoneApp) R.string.sim_role_message_back else if (viewModel.role.answered) R.string.sim_role_message_rest else R.string.sim_role_message, app),
            confirmLabel = stringResource(R.string.sim_role_go),
            dismissLabel = stringResource(R.string.call_not_now),
            onConfirm = {
                step = null
                if (viewModel.role.answered) afterRole() else {
                    val ask = if (Build.VERSION.SDK_INT >= 29) viewModel.role.request() else null
                    askedAt = SystemClock.elapsedRealtime()
                    if (ask != null) askRole.launch(ask)
                }
            },
            onDismiss = { step = null },
        )
        Step.Closed -> LiquidAlert(
            title = stringResource(R.string.sim_denied_title),
            message = stringResource(R.string.sim_role_closed, app),
            confirmLabel = stringResource(R.string.sim_left_go),
            dismissLabel = stringResource(R.string.call_not_now),
            onConfirm = { choosing = true; viewModel.role.offer(); open(viewModel.role.chooser()) },
            onDismiss = { step = null; viewModel.refused() },
        )
        Step.Denied -> LiquidAlert(
            title = stringResource(R.string.sim_denied_title),
            message = stringResource(R.string.sim_denied_message, app),
            confirmLabel = stringResource(R.string.sim_denied_go),
            dismissLabel = stringResource(R.string.call_not_now),
            onConfirm = { open(viewModel.role.aboutApp()) },
            onDismiss = { step = null },
        )
        // Said before, because Android may close the app the moment it stops being the Phone app.
        Step.Off, Step.Remove -> {
            val remove = step == Step.Remove
            LiquidAlert(
                title = stringResource(if (remove) R.string.sim_leave_remove else R.string.sim_leave_off),
                message = stringResource(R.string.sim_leave_message, app),
                confirmLabel = stringResource(if (remove) R.string.sim_leave_remove_go else R.string.sim_leave_off_go),
                dismissLabel = stringResource(R.string.call_not_now),
                onConfirm = { if (remove) viewModel.remove(pair) else viewModel.turnOff(pair) },
                onDismiss = { step = null },
            )
        }
        null -> Unit
    }
}

private fun minuteNow() = LocalTime.now().let { it.hour * 60 + it.minute }

/** A time of day the way this phone writes it. */
internal fun clock(context: Context, minute: Int): String =
    LocalTime.of(minute / 60, minute % 60).format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"))

/** Android's own dialog: a dial to turn, or keys to type the time with. */
private fun pickTime(context: Context, minute: Int, onPicked: (Int) -> Unit) =
    TimePickerDialog(context, { _, hour, min -> onPicked(hour * 60 + min) }, minute / 60, minute % 60, DateFormat.is24HourFormat(context)).show()

/** The one row that was picked: the picker lends the right to read it, so the contacts themselves stay closed. */
private fun numberOf(context: Context, row: Uri): String? = runCatching {
    val phone = ContactsContract.CommonDataKinds.Phone.NUMBER
    val world = ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER
    context.contentResolver.query(row, arrayOf(world, phone), null, null, null)?.use { if (it.moveToFirst()) it.getString(0)?.ifBlank { null } ?: it.getString(1) else null }
}.getOrNull()

@Composable
private fun TypeNumber(wrong: Boolean, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    val colors = Liquid.colors
    var number by remember { mutableStateOf("") }
    LiquidAlert(
        title = stringResource(R.string.sim_type_title),
        message = stringResource(if (wrong) R.string.sim_type_wrong else R.string.sim_type_message),
        confirmLabel = stringResource(R.string.sim_next),
        onConfirm = { onDone(number) },
        onDismiss = onDismiss,
    ) {
        BasicTextField(
            value = number,
            onValueChange = { number = it.filter { key -> key.isDigit() || key in "+ -()" }.take(24) },
            singleLine = true,
            textStyle = LiquidTypography.body.copy(color = colors.label, textAlign = TextAlign.Center),
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
            decorationBox = { inner ->
                Box(Modifier.fillMaxWidth().padding(top = 16.dp).height(50.dp).background(colors.tertiaryFill, CircleShape).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                    if (number.isEmpty()) Text(stringResource(R.string.sim_type_hint), style = LiquidTypography.body, color = colors.secondaryLabel)
                    inner()
                }
            },
        )
    }
}
