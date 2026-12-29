package com.sanayu.music.ui.liquid.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import com.sanayu.music.R
import com.sanayu.music.call.InternetCallsKey
import com.sanayu.music.partner.PartnerRepository
import com.sanayu.music.sim.SimNumbers
import com.sanayu.music.sim.SimRole
import com.sanayu.music.ui.liquid.call.clock
import com.sanayu.music.utils.rememberPreference
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.map
import javax.inject.Inject

@HiltViewModel
class CallsSettingsViewModel @Inject constructor(repository: PartnerRepository, numbers: SimNumbers, val role: SimRole) : ViewModel() {
    val partners = repository.partners.map { all -> all.filter { it.joined } }
    val saved = numbers.saved
}

/** The two kinds of calls, each to be used or left alone: over the internet, and what happens to SIM calls. */
@Composable
fun CallsSettingsScreen(navController: NavController, viewModel: CallsSettingsViewModel = hiltViewModel()) {
    val context = LocalContext.current
    var internet by rememberPreference(InternetCallsKey, true)
    val partners by remember { viewModel.partners }.collectAsState(null)
    val saved by viewModel.saved.collectAsState()
    var held by remember { mutableStateOf(viewModel.role.held) }
    LifecycleResumeEffect(Unit) {
        held = viewModel.role.held
        onPauseOrDispose { }
    }

    SettingsPage(title = stringResource(R.string.calls_title), navController = navController) {
        item(key = "internet") {
            SettingsSection(title = stringResource(R.string.calls_internet_section), footer = stringResource(R.string.calls_internet_footer)) {
                SettingsToggleRow(
                    title = stringResource(R.string.calls_internet),
                    subtitle = stringResource(R.string.calls_internet_desc),
                    checked = internet,
                    onCheckedChange = { internet = it },
                    divider = false,
                )
            }
        }
        item(key = "sim") {
            val all = partners.orEmpty()
            SettingsSection(title = stringResource(R.string.sim_section), footer = stringResource(R.string.sim_section_footer, stringResource(R.string.app_name))) {
                if (all.isEmpty()) SettingsRow(stringResource(R.string.sim_title), subtitle = stringResource(R.string.sim_no_partner), enabled = false, divider = false)
                all.forEachIndexed { at, partner ->
                    val on = saved?.get(partner.id)?.on == true
                    SettingsNavRow(
                        title = stringResource(R.string.sim_title),
                        subtitle = saved?.get(partner.id)?.hours?.takeIf { on }?.let { stringResource(R.string.sim_hours, partner.name.orEmpty(), clock(context, it.from), clock(context, it.to)) } ?: partner.name.orEmpty(),
                        value = stringResource(if (!on) R.string.sim_state_off else if (held) R.string.sim_state_on else R.string.sim_paused),
                        onClick = { navController.navigate("partner/sim?id=${partner.id}") },
                        divider = at < all.lastIndex,
                    )
                }
            }
        }
        item(key = "tail") { SettingsTailSpace() }
    }
}
