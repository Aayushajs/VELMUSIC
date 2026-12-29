package com.sanayu.music.ui.liquid

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.sanayu.music.R
import com.sanayu.music.extras.updater.ChangelogSection
import com.sanayu.music.extras.updater.InAppUpdate
import com.sanayu.music.social.SanayuLinks
import java.io.File

/**
 * Tells the listener a newer version is out: its number, what the release says about itself and its
 * changelog. "Update now" downloads it right here and hands it to Android's installer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateSheet(
    version: String,
    description: String?,
    changelog: List<ChangelogSection>,
    onDismiss: () -> Unit,
    apkUrl: String? = null,
    size: String = "",
) {
    val colors = Liquid.colors
    val context = LocalContext.current
    val open: (String) -> Unit = { url ->
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    var attempt by rememberSaveable { mutableIntStateOf(0) }
    var step by remember { mutableStateOf<InAppUpdate.Step?>(null) }
    var waitingForPermission by remember { mutableStateOf<File?>(null) }
    val scope = rememberCoroutineScope()
    val outcome by InAppUpdate.result.collectAsState()
    LaunchedEffect(Unit) { InAppUpdate.forget() }
    fun install(file: File) {
        when {
            !InAppUpdate.canEverInstall(context) -> open(SanayuLinks.DOWNLOAD)
            InAppUpdate.mayInstall(context) -> scope.launch { InAppUpdate.install(context, file) }
            else -> {
                waitingForPermission = file
                InAppUpdate.askToInstall(context)
            }
        }
    }
    LaunchedEffect(attempt) {
        if (attempt == 0 || apkUrl == null) return@LaunchedEffect
        InAppUpdate.download(context.applicationContext, apkUrl, version, size).collect { next ->
            // Straight on to the installer, without another tap.
            if (next is InAppUpdate.Step.Ready && step !is InAppUpdate.Step.Ready) install(next.file)
            step = next
        }
    }
    // Back from Android's settings with permission given: carry on where it stopped.
    LifecycleResumeEffect(Unit) {
        waitingForPermission?.takeIf { InAppUpdate.mayInstall(context) }?.let {
            waitingForPermission = null
            scope.launch { InAppUpdate.install(context, it) }
        }
        onPauseOrDispose { }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = if (colors.isDark) Color(0xFF1C1C1E) else colors.groupedBackground,
        shape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp),
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 8.dp)
                    .size(width = 36.dp, height = 5.dp)
                    .clip(CircleShape)
                    .background(colors.tertiaryLabel)
            )
        },
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = PageMargin)
                    .padding(top = 14.dp, bottom = 8.dp),
            ) {
                Text(stringResource(R.string.update_available_title), style = LiquidTypography.title2, color = colors.label)
                if (version.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text("Sanayu $version", style = LiquidTypography.subheadline, color = colors.secondaryLabel)
                }
                if (!description.isNullOrBlank()) {
                    Spacer(Modifier.height(14.dp))
                    LinkedText(
                        markdownToAnnotatedString(description.trim()),
                        LiquidTypography.subheadline.copy(color = colors.label),
                        open,
                    )
                }
                changelog.filter { it.items.isNotEmpty() }.forEachIndexed { index, section ->
                    Spacer(Modifier.height(if (index == 0 && description.isNullOrBlank()) 14.dp else 20.dp))
                    Text(
                        section.title.ifBlank { stringResource(R.string.changelog) },
                        style = LiquidTypography.headline,
                        color = colors.label,
                    )
                    section.items.forEach { item ->
                        Spacer(Modifier.height(8.dp))
                        Row {
                            Text("•", style = LiquidTypography.subheadline, color = colors.secondaryLabel)
                            Spacer(Modifier.size(10.dp))
                            LinkedText(
                                markdownToAnnotatedString(item),
                                LiquidTypography.subheadline.copy(color = colors.label),
                                open,
                            )
                        }
                    }
                }
            }
            outcome?.let { com.sanayu.music.extras.updater.updateProblem(context, it) }?.let { problem ->
                Text(problem, style = LiquidTypography.footnote, color = Color(0xFFFF3B30), modifier = Modifier.padding(horizontal = PageMargin).padding(top = 10.dp))
                Text(
                    stringResource(R.string.update_download_page), style = LiquidTypography.footnote.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = colors.accent,
                    modifier = Modifier.padding(horizontal = PageMargin).padding(top = 4.dp).clickable { open(SanayuLinks.DOWNLOAD) },
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PageMargin)
                    .padding(top = 12.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LiquidButton(text = "Next time", onClick = onDismiss, modifier = Modifier.weight(1f))
                val now = step
                LiquidButton(
                    text = when (now) {
                        null -> stringResource(R.string.update_now)
                        is InAppUpdate.Step.Downloading -> "${(now.fraction * 100).toInt()}%"
                        is InAppUpdate.Step.Ready -> stringResource(R.string.install)
                        InAppUpdate.Step.Failed -> stringResource(R.string.retry)
                    },
                    enabled = now !is InAppUpdate.Step.Downloading,
                    onClick = {
                        when {
                            now is InAppUpdate.Step.Ready -> install(now.file)
                            apkUrl == null -> open(SanayuLinks.DOWNLOAD)
                            else -> attempt++
                        }
                    },
                    modifier = Modifier.weight(1f),
                    tone = ButtonTone.Filled,
                )
            }
        }
    }
}

/** Text whose links ([MARKDOWN_URL_TAG] annotations) open when tapped. */
@Composable
private fun LinkedText(text: AnnotatedString, style: TextStyle, open: (String) -> Unit) {
    @Suppress("DEPRECATION")
    ClickableText(
        text = text,
        style = style,
        onClick = { offset ->
            text.getStringAnnotations(MARKDOWN_URL_TAG, offset, offset).firstOrNull()?.let { open(it.item) }
        },
    )
}
