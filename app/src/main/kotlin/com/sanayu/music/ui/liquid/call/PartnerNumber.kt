package com.sanayu.music.ui.liquid.call

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import com.sanayu.music.R
import com.sanayu.music.sim.e164
import com.sanayu.music.sim.masked
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidAlert
import com.sanayu.music.ui.liquid.LiquidButton
import com.sanayu.music.ui.liquid.LiquidTypography

private enum class Asking { Setup, Typing, Sure }

/** The ways to say which number is the partner's. */
@Stable
internal class PartnerNumber(val setup: () -> Unit, val contacts: () -> Unit, val type: () -> Unit)

/**
 * Asks for the partner's SIM number: one contact, or typed, and always looked at before [onNumber] gets it.
 * [message] is what it is for, [yes] what happens next.
 */
@Composable
internal fun rememberPartnerNumber(message: String, yes: String, onGivenUp: () -> Unit = {}, takenBy: suspend (String) -> String? = { null }, onNumber: (String) -> Unit): PartnerNumber {
    val context = LocalContext.current
    var step by rememberSaveable { mutableStateOf<Asking?>(null) }
    var wrong by rememberSaveable { mutableStateOf(false) }
    // Not saved with the page: it's a phone number.
    var found by remember { mutableStateOf<String?>(null) }
    fun check(raw: String?) {
        found = e164(context, raw)
        wrong = found == null
        step = if (wrong) Asking.Typing else Asking.Sure
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val chosen = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && chosen != null) check(numberOf(context, chosen)) else onGivenUp()
    }
    fun type() { wrong = false; step = Asking.Typing }
    fun contacts() {
        step = null
        try {
            pick.launch(Intent(Intent.ACTION_PICK).setType(ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE))
        } catch (e: ActivityNotFoundException) {
            type()
        }
    }

    // An alert is dismissed first, also when it is confirmed.
    when (step) {
        Asking.Setup -> LiquidAlert(
            title = stringResource(R.string.sim_setup_title),
            message = message,
            confirmLabel = stringResource(R.string.sim_choose_contact),
            dismissLabel = stringResource(R.string.call_not_now),
            onConfirm = ::contacts,
            onDismiss = { step = null },
        ) {
            LiquidButton(stringResource(R.string.sim_type_number), ::type, Modifier.fillMaxWidth().padding(top = 16.dp))
        }
        Asking.Typing -> TypeNumber(wrong, onDone = ::check) { step = null }
        Asking.Sure -> when (val number = found) {
            // Gone with the page, if that was made anew.
            null -> step = null
            else -> { val other by produceState<String?>(null, number) { value = takenBy(number) }; LiquidAlert(
                title = stringResource(R.string.sim_sure),
                message = other?.let { stringResource(R.string.sim_taken_moves, masked(number), it) } ?: masked(number),
                confirmLabel = yes,
                onConfirm = { onNumber(number) },
                onDismiss = { step = null; found = null },
            ) }
        }
        null -> Unit
    }
    return remember(pick) { PartnerNumber({ step = Asking.Setup }, ::contacts, ::type) }
}

/** The one row that was picked: the picker lends the right to read it, so the contacts themselves stay closed. */
internal fun numberOf(context: Context, row: Uri): String? = runCatching {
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
