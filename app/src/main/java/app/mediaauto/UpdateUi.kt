@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package app.mediaauto

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

private const val SITE = "https://dcdie.github.io/mediateka-auto/"
private const val REPO = "https://github.com/DCDie/mediateka-auto"

@Composable
fun UpdatePrompt() {
    if (Updater.prompt == null) return
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = { Updater.prompt = null }) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            UpdatePanel(onLater = { Updater.later(context) })
        }
    }
}

@Composable
private fun Action(text: Int, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) {
        Text(stringResource(text))
    }
}

/** The found release and whatever is happening to it. */
@Composable
private fun UpdatePanel(onLater: (() -> Unit)? = null) {
    val context = LocalContext.current
    val release = Updater.release
    val step = Updater.step
    if (release != null) {
        Text(stringResource(R.string.update_available), style = MaterialTheme.typography.headlineSmallEmphasized)
        val size = Formatter.formatShortFileSize(context, release.size)
        Text(
            stringResource(R.string.update_version, release.version, size),
            style = MaterialTheme.typography.titleMedium,
        )
        if (release.notes.isNotBlank()) Text(release.notes)
    }
    when (step) {
        Step.Available -> Action(R.string.update_now) { Updater.update(context) }
        Step.NeedsPermission -> {
            Text(stringResource(R.string.update_permission))
            Action(R.string.update_settings) { Updater.openPermissionSettings(context) }
        }
        Step.Downloading -> {
            Text(stringResource(R.string.update_downloading, (Updater.progress * 100).toInt()))
            LinearWavyProgressIndicator(progress = { Updater.progress }, modifier = Modifier.fillMaxWidth())
            TextButton(onClick = { Updater.cancel(context) }) { Text(stringResource(R.string.cancel)) }
        }
        Step.Installing -> Text(stringResource(R.string.update_installing))
        is Step.Confirm -> {
            Text(stringResource(R.string.update_confirm))
            Action(R.string.update_confirm_button) {
                runCatching { context.startActivity(step.intent) }
                    .onFailure { Updater.step = Step.Failed(R.string.update_failed) }
            }
            TextButton(onClick = { Updater.cancel(context) }) { Text(stringResource(R.string.cancel)) }
        }
        is Step.Failed -> {
            Text(stringResource(step.message), color = MaterialTheme.colorScheme.error)
            if (release != null) Action(R.string.retry) { Updater.update(context) }
        }
        Step.Installed -> Text(stringResource(R.string.update_installed))
        else -> {}
    }
    if (onLater != null && (step == Step.Available || step == Step.NeedsPermission || step is Step.Failed)) {
        TextButton(onClick = onLater, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.update_later))
        }
    }
}

@Composable
fun AboutScreen(back: () -> Unit) {
    val context = LocalContext.current
    val uris = LocalUriHandler.current
    var auto by remember { mutableStateOf(Updater.isAuto(context)) }
    val step = Updater.step
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackButton(back)
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(painterResource(R.drawable.ic_logo), null, Modifier.size(96.dp), tint = Color.Unspecified)
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmallEmphasized)
            Text(stringResource(R.string.version, remember { Updater.installedVersion(context) }))
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(auto, role = Role.Switch) {
                    auto = it
                    Updater.setAuto(context, it)
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.update_auto), Modifier.weight(1f))
                Switch(checked = auto, onCheckedChange = null)
            }
            Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (step) {
                        Step.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                            LoadingIndicator(Modifier.padding(end = 12.dp))
                            Text(stringResource(R.string.update_checking))
                        }
                        Step.Idle -> Action(R.string.update_check) { Updater.check(context) }
                        Step.Latest, Step.NoRelease -> {
                            val result = if (step == Step.Latest) R.string.update_latest else R.string.update_none
                            Text(stringResource(result))
                            Action(R.string.update_check) { Updater.check(context) }
                        }
                        Step.CheckFailed -> {
                            Text(stringResource(R.string.update_check_failed), color = MaterialTheme.colorScheme.error)
                            Action(R.string.retry) { Updater.check(context) }
                        }
                        else -> {
                            UpdatePanel()
                            if (step == Step.Available || step is Step.Failed) {
                                TextButton(onClick = { Updater.check(context) }) {
                                    Text(stringResource(R.string.update_check))
                                }
                            }
                        }
                    }
                }
            }
            TextButton(onClick = { runCatching { uris.openUri(SITE) } }) { Text(stringResource(R.string.site)) }
            TextButton(onClick = { runCatching { uris.openUri(REPO) } }) { Text(stringResource(R.string.source)) }
            Text(
                stringResource(R.string.unofficial),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
