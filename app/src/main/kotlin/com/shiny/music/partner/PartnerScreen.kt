package com.shiny.music.partner

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.shiny.music.R
import com.shiny.music.ui.liquid.ButtonTone
import com.shiny.music.ui.liquid.Liquid
import com.shiny.music.ui.liquid.LiquidAlert
import com.shiny.music.ui.liquid.LiquidButton
import com.shiny.music.ui.liquid.LiquidTypography
import com.shiny.music.ui.liquid.settings.SettingsGutter
import com.shiny.music.ui.liquid.settings.SettingsIntro
import com.shiny.music.ui.liquid.settings.SettingsPage
import com.shiny.music.ui.liquid.settings.SettingsSection
import com.shiny.music.ui.liquid.settings.SettingsToggleRow
import com.shiny.music.ui.liquid.settings.SettingsValueRow
import com.shiny.music.ui.liquid.together.CodeCells
import com.shiny.music.ui.liquid.together.LocalTogether
import com.shiny.music.ui.liquid.together.spacedCode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PartnerViewModel @Inject constructor(private val repository: PartnerRepository) : ViewModel() {
    /** Null until the stored link has been read. */
    val partner = repository.partner.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val busy = MutableStateFlow(false)
    val result = MutableStateFlow(PartnerResult.Ok)

    fun create(name: String) = run { repository.create(name) }
    fun join(code: String, name: String) = run { repository.join(code, name) }
    fun unlink() = run { repository.unlink() }
    fun setShareListening(on: Boolean) { viewModelScope.launch { repository.setShareListening(on) } }
    fun setAlerts(on: Boolean) { viewModelScope.launch { repository.setAlerts(on) } }
    suspend fun refresh() = repository.refresh()

    private fun run(block: suspend () -> PartnerResult) {
        if (!busy.compareAndSet(expect = false, update = true)) return
        result.value = PartnerResult.Ok
        viewModelScope.launch {
            try {
                result.value = block()
            } finally {
                busy.value = false
            }
        }
    }
}

@Composable
fun PartnerScreen(navController: NavController, viewModel: PartnerViewModel = hiltViewModel()) {
    val partner = viewModel.partner.collectAsState().value
    val busy by viewModel.busy.collectAsState()
    val result by viewModel.result.collectAsState()
    val myName = LocalTogether.current?.displayName.orEmpty()
    val context = LocalContext.current
    var joining by rememberSaveable { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }
    var confirmUnlink by remember { mutableStateOf(false) }

    // Notifications are the point of linking, so this is where they are asked for.
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(partner?.joined) {
        if (partner?.joined == true && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    // While the code is out, watch for the partner using it.
    LaunchedEffect(partner?.linked, partner?.joined) {
        if (partner?.linked != true) return@LaunchedEffect
        viewModel.refresh()
        while (!partner.joined) {
            delay(4_000)
            viewModel.refresh()
        }
    }

    if (confirmUnlink) {
        LiquidAlert(
            title = stringResource(R.string.partner_unlink_confirm, partner?.name.orEmpty()),
            message = stringResource(R.string.partner_unlink_message),
            confirmLabel = stringResource(R.string.partner_unlink),
            destructive = true,
            onConfirm = { confirmUnlink = false; viewModel.unlink() },
            onDismiss = { confirmUnlink = false },
        )
    }

    SettingsPage(title = stringResource(R.string.partner_title), navController = navController) {
        if (partner == null) return@SettingsPage
        item(key = "intro") { SettingsIntro(stringResource(R.string.partner_intro)) }

        if (result != PartnerResult.Ok) {
            item(key = "problem") {
                Text(
                    text = stringResource(
                        when (result) {
                            PartnerResult.BadCode -> R.string.partner_bad_code
                            PartnerResult.AlreadyPaired -> R.string.partner_taken
                            else -> R.string.partner_unreachable
                        }
                    ),
                    style = LiquidTypography.subheadline,
                    color = Liquid.colors.destructive,
                    modifier = Modifier.padding(horizontal = SettingsGutter, vertical = 8.dp),
                )
            }
        }

        when {
            partner.joined -> {
                val name = partner.name.orEmpty()
                item(key = "linked") {
                    SettingsSection(footer = if (PartnerPush.CAN_RECEIVE) null else stringResource(R.string.partner_no_push)) {
                        SettingsValueRow(title = stringResource(R.string.partner_linked_with), value = name)
                        SettingsToggleRow(
                            title = stringResource(R.string.partner_share_listening, name),
                            subtitle = stringResource(R.string.partner_share_listening_desc),
                            checked = partner.shareListening,
                            onCheckedChange = viewModel::setShareListening,
                            divider = PartnerPush.CAN_RECEIVE,
                        )
                        if (PartnerPush.CAN_RECEIVE) {
                            SettingsToggleRow(
                                title = stringResource(R.string.partner_alerts, name),
                                checked = partner.alerts,
                                onCheckedChange = viewModel::setAlerts,
                                divider = false,
                            )
                        }
                    }
                }
                item(key = "unlink") {
                    PartnerButtons {
                        LiquidButton(
                            text = stringResource(R.string.partner_unlink),
                            contentColor = Liquid.colors.destructive,
                            enabled = !busy,
                            onClick = { confirmUnlink = true },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            partner.linked -> item(key = "waiting") {
                PartnerButtons {
                    val shown = partner.code.orEmpty()
                    Text(
                        text = spacedCode(shown),
                        style = LiquidTypography.largeTitle,
                        color = Liquid.colors.label,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = stringResource(R.string.partner_waiting),
                        style = LiquidTypography.subheadline,
                        color = Liquid.colors.secondaryLabel,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 20.dp),
                    )
                    LiquidButton(
                        text = stringResource(R.string.partner_send_code),
                        tone = ButtonTone.Filled,
                        height = 52.dp,
                        onClick = {
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_TEXT, context.getString(R.string.partner_share_message, shown))
                            context.startActivity(Intent.createChooser(send, null))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    LiquidButton(
                        text = stringResource(R.string.partner_cancel_code),
                        enabled = !busy,
                        height = 52.dp,
                        onClick = viewModel::unlink,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            else -> item(key = "link") {
                PartnerButtons {
                    LiquidButton(
                        text = stringResource(R.string.partner_create),
                        tone = ButtonTone.Filled,
                        enabled = !busy,
                        height = 52.dp,
                        onClick = { viewModel.create(myName) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    if (!joining) {
                        LiquidButton(
                            text = stringResource(R.string.partner_have_code),
                            height = 52.dp,
                            onClick = { joining = true },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        CodeCells(
                            code = code,
                            onCode = { code = it },
                            error = result == PartnerResult.BadCode,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        )
                        LiquidButton(
                            text = stringResource(R.string.partner_link),
                            enabled = !busy && code.length == 6,
                            height = 52.dp,
                            onClick = { viewModel.join(code, myName) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PartnerButtons(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = SettingsGutter, vertical = 20.dp)) { content() }
}
