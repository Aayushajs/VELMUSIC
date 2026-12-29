package com.sanayu.music.ui.liquid.call

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.PhoneAccount
import android.telecom.TelecomManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.WifiCalling3
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.sanayu.music.R
import com.sanayu.music.call.InternetCallsKey
import com.sanayu.music.sim.masked
import com.sanayu.music.ui.component.LocalMenuState
import com.sanayu.music.ui.liquid.Liquid
import com.sanayu.music.ui.liquid.LiquidTypography
import com.sanayu.music.ui.liquid.PageMargin
import com.sanayu.music.utils.rememberPreference
import timber.log.Timber

/** Whether this phone can make a normal call at all. */
internal fun hasSim(context: Context) = context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)

/**
 * The sheet that asks how to call the partner of [pair]: over the SIM, like any phone call, or over the internet.
 * It returns what opens it. The first SIM call asks for the number, which stays on this phone.
 */
@Composable
internal fun rememberCallSheet(pair: String, name: String, viewModel: SimPriorityViewModel = hiltViewModel()): () -> Unit {
    val context = LocalContext.current
    val sheet = LocalMenuState.current
    val focus = LocalFocusManager.current
    val sim = remember { hasSim(context) }
    val internet by rememberPreference(InternetCallsKey, true)
    // The number is being asked for to call it, not only to change it.
    var dialling by rememberSaveable { mutableStateOf(false) }
    val askToCall = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Also after a no: the Phone app then opens with the number in it.
        viewModel.withNumber(pair) { number -> number?.let { dial(context, it) } }
    }
    fun callSim(number: String) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) dial(context, number)
        else askToCall.launch(Manifest.permission.CALL_PHONE)
    }
    val asking = rememberPartnerNumber(
        message = stringResource(R.string.call_sim_setup),
        yes = stringResource(if (dialling) R.string.call_sim_save_and_call else R.string.sim_sure_yes),
    ) { number -> viewModel.save(pair, number) { if (dialling) callSim(number) } }

    return {
        focus.clearFocus()
        sheet.show {
            val saved by remember(pair) { viewModel.saved(pair) }.collectAsState(null)
            val colors = Liquid.colors
            Column(Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 6.dp, bottom = 24.dp)) {
                Text(stringResource(R.string.call_sheet_title, name), style = LiquidTypography.title3, color = colors.label, modifier = Modifier.padding(bottom = 10.dp))
                if (sim) Way(
                    Icons.Rounded.Call, colors.green, stringResource(R.string.call_way_sim),
                    saved?.let { stringResource(R.string.call_way_sim_to, masked(it.number)) } ?: stringResource(R.string.call_way_sim_no_number),
                    onEdit = saved?.let { { sheet.dismiss(); dialling = false; asking.setup() } },
                ) {
                    sheet.dismiss()
                    viewModel.withNumber(pair) { number ->
                        if (number != null) callSim(number) else { dialling = true; asking.setup() }
                    }
                }
                if (internet) {
                    Way(Icons.Rounded.WifiCalling3, Color(0xFF0A84FF), stringResource(R.string.call_way_net), stringResource(R.string.call_way_net_about, stringResource(R.string.app_name))) {
                        sheet.dismiss()
                        call(context, pair, video = false)
                    }
                    Way(Icons.Rounded.Videocam, Color(0xFFAF52DE), stringResource(R.string.call_way_video), stringResource(R.string.call_way_net_about, stringResource(R.string.app_name))) {
                        sheet.dismiss()
                        call(context, pair, video = true)
                    }
                }
            }
        }
    }
}

@Composable
private fun Way(icon: ImageVector, tint: Color, title: String, about: String, onEdit: (() -> Unit)? = null, onClick: () -> Unit) {
    val colors = Liquid.colors
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(20.dp)).background(colors.tertiaryFill).clickable(role = Role.Button, onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(46.dp).background(tint, CircleShape), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(24.dp)) }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(title, style = LiquidTypography.body.copy(fontWeight = FontWeight.SemiBold), color = colors.label)
            Text(about, style = LiquidTypography.footnote, color = colors.secondaryLabel, modifier = Modifier.padding(top = 2.dp))
        }
        if (onEdit != null) Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onEdit), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Edit, stringResource(R.string.sim_change_contact), tint = colors.secondaryLabel, modifier = Modifier.size(20.dp))
        }
    }
}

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
