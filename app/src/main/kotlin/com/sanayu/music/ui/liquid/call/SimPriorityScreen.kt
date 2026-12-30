package com.sanayu.music.ui.liquid.call

import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.sanayu.music.R
import com.sanayu.music.partner.PartnerRepository
import com.sanayu.music.sim.MadeWay
import com.sanayu.music.sim.SimBeside
import com.sanayu.music.sim.SimDialActivity
import com.sanayu.music.sim.SimHours
import com.sanayu.music.sim.SimNumbers
import com.sanayu.music.sim.SimRole
import com.sanayu.music.sim.SimSight
import com.sanayu.music.sim.masked
import com.sanayu.music.ui.liquid.LiquidAlert
import com.sanayu.music.ui.liquid.settings.SettingsActionRow
import com.sanayu.music.ui.liquid.settings.SettingsPage
import com.sanayu.music.ui.liquid.settings.SettingsRow
import com.sanayu.music.ui.liquid.settings.SettingsSection
import com.sanayu.music.ui.liquid.settings.SettingsToggleRow
import com.sanayu.music.ui.liquid.settings.SettingsValueRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject

@HiltViewModel
class SimPriorityViewModel @Inject constructor(private val repository: PartnerRepository, private val numbers: SimNumbers, val role: SimRole, beside: SimBeside) : ViewModel() {
    val last = beside.last
    fun partner(pair: String) = repository.partners.map { all -> all.firstOrNull { it.id == pair } }
    fun saved(pair: String) = numbers.saved.map { it?.get(pair) }

    /** Once the numbers have been read; null without one. */
    fun withNumber(pair: String, then: (String?) -> Unit) { viewModelScope.launch { then(numbers.saved.filterNotNull().first()[pair]?.number) } }
    /** Whose number this already is, in another room; null when it is free. */
    suspend fun takenBy(pair: String, number: String): String? = numbers.elsewhere(pair, number)?.let { other -> repository.partners.first().firstOrNull { it.id == other }?.name.orEmpty() }
    fun save(pair: String, number: String, then: () -> Unit) { viewModelScope.launch { numbers.save(pair, number); then() } }

    /**
     * Turned off a moment ago, this may still be the caller ID app with its parts already off: Android would notice only
     * then and take the role away after all. Android may close the app when it stops being the Phone app, so that comes last.
     */
    fun turnOn(pair: String) {
        viewModelScope.launch {
            numbers.setOn(pair, true)
            if (role.answered && role.missing.isEmpty()) { role.offer(); role.leavePhoneApp(staying = pair) }
        }
    }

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

private enum class Step { Off, Remove }

/** SIM Call Priority for one pair: on or off, the partner's number, and what the phone allows. */
@Composable
fun SimPriorityScreen(navController: NavController, pair: String, viewModel: SimPriorityViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val app = stringResource(R.string.app_name)
    val partner by remember(pair) { viewModel.partner(pair) }.collectAsState(null)
    val saved by remember(pair) { viewModel.saved(pair) }.collectAsState(null)
    val last by viewModel.last.collectAsState()
    val name = partner?.name.orEmpty()
    val supported = remember { viewModel.role.supported }
    val switch = rememberSimSwitch(pair, viewModel)
    val held = switch.held
    val phoneApp = switch.phoneApp
    var sight by remember { mutableStateOf(viewModel.role.sight()) }
    var step by rememberSaveable { mutableStateOf<Step?>(null) }
    LifecycleResumeEffect(Unit) {
        sight = viewModel.role.sight()
        onPauseOrDispose { }
    }
    var minute by remember { mutableStateOf(minuteNow()) }
    LaunchedEffect(Unit) { while (true) { minute = minuteNow(); delay(5_000) } }
    // Only the permissions are missing: they went when Android gave the calls back to the own Phone app.
    LaunchedEffect(saved?.on == true) { if (saved?.on == true && step == null && !phoneApp && viewModel.role.answered && viewModel.role.missing.isNotEmpty()) switch.explain() }
    // The number is being chosen because the switch was turned, not only to change it.
    var turningOn by rememberSaveable { mutableStateOf(false) }
    val number = rememberPartnerNumber(
        message = stringResource(R.string.sim_setup_message, app),
        yes = stringResource(R.string.sim_sure_yes),
        onGivenUp = { turningOn = false },
        takenBy = { viewModel.takenBy(pair, it) },
    ) { viewModel.save(pair, it) { if (turningOn) switch.turnOn(); turningOn = false } }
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
                            if (saved == null) { turningOn = true; number.setup() } else switch.turnOn()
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
                SettingsActionRow(stringResource(R.string.sim_keep_own), switch.explain, divider = false)
            }
        }
        if (supported && phoneApp && sight != SimSight.Full) item {
            SettingsSection(footer = stringResource(if (sight == SimSight.NotOverLock) R.string.sim_sight_lock_message else R.string.sim_sight_off_message, app)) {
                SettingsActionRow(
                    stringResource(when (sight) { SimSight.AllOff -> R.string.sim_sight_all_off; SimSight.CallsOff -> R.string.sim_sight_calls_off; else -> R.string.sim_sight_lock }),
                    { context.open(viewModel.role.sightSettings()) }, destructive = sight != SimSight.NotOverLock, divider = false,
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
                SettingsValueRow(stringResource(R.string.sim_control), stringResource(if (supported) R.string.sim_supported else R.string.sim_unsupported), divider = !phoneApp && last != null)
                last?.takeIf { !phoneApp }?.let {
                    SettingsRow(stringResource(R.string.sim_last_at, DateUtils.formatDateTime(context, it.at, DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)), subtitle = stringResource(it.how.text()), divider = false)
                }
            }
        }
        if (supported && partner?.joined == true) item {
            SettingsSection(footer = stringResource(R.string.sim_privacy)) {
                SettingsActionRow(stringResource(if (saved == null) R.string.sim_choose_contact else R.string.sim_change_contact), { turningOn = false; number.contacts() })
                SettingsActionRow(stringResource(R.string.sim_type_number), { turningOn = false; number.type() }, divider = saved != null)
                if (saved != null) SettingsActionRow(stringResource(R.string.sim_remove), { if (viewModel.isLast(pair)) step = Step.Remove else viewModel.remove(pair) }, destructive = true, divider = false)
            }
        }
        if (supported) item {
            SettingsSection(footer = stringResource(R.string.sim_phone_app_footer, app)) {
                if (phoneApp) SettingsActionRow(stringResource(R.string.sim_open_keypad), { context.open(Intent(context, SimDialActivity::class.java)) })
                SettingsActionRow(stringResource(R.string.sim_choose_phone_app), { context.open(viewModel.role.chooser()) }, divider = false)
            }
        }
    }

    // An alert is dismissed first, also when it is confirmed.
    when (step) {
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

private fun MadeWay.text() = when (this) {
    MadeWay.BeforeRinging -> R.string.sim_last_before
    MadeWay.WhileRinging -> R.string.sim_last_ringing
    MadeWay.OverBefore -> R.string.sim_last_over
    MadeWay.Off -> R.string.sim_last_off
    MadeWay.Timer -> R.string.sim_last_timer
    MadeWay.NotTheirs -> R.string.sim_last_not_theirs
    MadeWay.OtherSound -> R.string.sim_last_other_sound
    MadeWay.Refused -> R.string.sim_last_refused
    MadeWay.StillThere -> R.string.sim_last_still_there
}

internal fun minuteNow() = LocalTime.now().let { it.hour * 60 + it.minute }

/** A time of day the way this phone writes it. */
internal fun clock(context: Context, minute: Int): String =
    LocalTime.of(minute / 60, minute % 60).format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"))

/** Android's own dialog: a dial to turn, or keys to type the time with. */
private fun pickTime(context: Context, minute: Int, onPicked: (Int) -> Unit) =
    TimePickerDialog(context, { _, hour, min -> onPicked(hour * 60 + min) }, minute / 60, minute % 60, DateFormat.is24HourFormat(context)).show()
