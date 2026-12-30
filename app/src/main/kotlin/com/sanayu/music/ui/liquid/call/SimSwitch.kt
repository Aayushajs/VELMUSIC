package com.sanayu.music.ui.liquid.call

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.sanayu.music.R
import com.sanayu.music.ui.liquid.LiquidAlert
import kotlinx.coroutines.delay

private enum class Question { Role, Closed, Denied }

/**
 * What the phone allows for SIM Call Priority at the moment. [turnOn] asks for what is missing, one thing after the
 * other, and turns it on once all is there; [explain] starts with the words that go before it.
 */
internal class SimSwitch(val held: Boolean, val phoneApp: Boolean, val turnOn: () -> Unit, val explain: () -> Unit)

/** The one way to turn SIM Call Priority on for [pair], wherever its switch is. */
@Composable
internal fun rememberSimSwitch(pair: String, viewModel: SimPriorityViewModel): SimSwitch {
    val context = LocalContext.current
    val app = stringResource(R.string.app_name)
    val role = viewModel.role
    var held by remember { mutableStateOf(role.held) }
    var phoneApp by remember { mutableStateOf(role.isPhoneApp) }
    fun look() { held = role.held; phoneApp = role.isPhoneApp }
    // The owner went to Android's settings to choose this app there.
    var choosing by rememberSaveable { mutableStateOf(false) }
    var question by rememberSaveable { mutableStateOf<Question?>(null) }
    fun denied() { viewModel.refused(); question = Question.Denied }
    val askPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        look()
        if (role.missing.isEmpty()) viewModel.turnOn(pair) else denied()
    }
    // Caller ID first, then the permissions; what there is already isn't asked for again.
    fun afterRole() {
        val missing = role.missing
        if (!role.answered) denied() else if (missing.isEmpty()) viewModel.turnOn(pair) else askPermissions.launch(missing.toTypedArray())
    }
    LifecycleResumeEffect(Unit) {
        look()
        if (choosing) {
            choosing = false
            afterRole()
        }
        onPauseOrDispose { }
    }
    LaunchedEffect(Unit) { while (true) { look(); delay(5_000) } }

    var askedAt by rememberSaveable { mutableStateOf(0L) }
    val askRole = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        look()
        when {
            role.answered -> afterRole()
            // Nobody says no this fast: Android was told not to ask again.
            SystemClock.elapsedRealtime() - askedAt < 700 -> question = Question.Closed
            else -> denied()
        }
    }

    fun askForRole() {
        val ask = if (Build.VERSION.SDK_INT >= 29) role.request() else null
        askedAt = SystemClock.elapsedRealtime()
        if (ask != null) askRole.launch(ask)
    }

    // An alert is dismissed first, also when it is confirmed.
    when (question) {
        Question.Role -> LiquidAlert(
            title = stringResource(if (phoneApp) R.string.sim_keep_own else if (role.answered) R.string.sim_finish_title else R.string.sim_role_title),
            message = stringResource(if (phoneApp) R.string.sim_role_message_back else if (role.answered) R.string.sim_role_message_rest else R.string.sim_role_message, app),
            confirmLabel = stringResource(R.string.sim_role_go),
            dismissLabel = stringResource(R.string.call_not_now),
            onConfirm = { if (role.answered) afterRole() else askForRole() },
            onDismiss = { question = null },
        )
        Question.Closed -> LiquidAlert(
            title = stringResource(R.string.sim_denied_title),
            message = stringResource(R.string.sim_role_closed, app),
            confirmLabel = stringResource(R.string.sim_left_go),
            dismissLabel = stringResource(R.string.call_not_now),
            onConfirm = { choosing = true; role.offer(); context.open(role.chooser()) },
            onDismiss = { question = null; viewModel.refused() },
        )
        Question.Denied -> LiquidAlert(
            title = stringResource(R.string.sim_denied_title),
            message = stringResource(R.string.sim_denied_message, app),
            confirmLabel = stringResource(R.string.sim_denied_go),
            dismissLabel = stringResource(R.string.call_not_now),
            onConfirm = { context.open(role.aboutApp()) },
            onDismiss = { question = null },
        )
        null -> Unit
    }
    fun turnOn() = when {
        role.held -> viewModel.turnOn(pair)
        // It was on before, so all that is left is Android's own question, which says enough.
        !role.answered && !role.isPhoneApp && role.missing.isEmpty() -> askForRole()
        else -> question = Question.Role
    }
    return SimSwitch(held, phoneApp, turnOn = ::turnOn, explain = { question = Question.Role })
}

/** One of Android's own pages, or the settings it is in on a phone that hasn't got it. */
internal fun Context.open(what: Intent) = try {
    startActivity(what)
} catch (e: ActivityNotFoundException) {
    startActivity(Intent(Settings.ACTION_SETTINGS))
}
