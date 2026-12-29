@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.aedev.flow.ui.screens.linkdownloader

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import coil3.compose.AsyncImage
import io.github.aedev.flow.R
import io.github.aedev.flow.ui.components.settings.SettingsPage
import io.github.aedev.flow.ui.components.shared.FlowFilterChip
import io.github.aedev.flow.ui.components.shared.FlowLoadingIndicator

@Composable
internal fun LinkDownloaderScreen(viewModel: LinkDownloaderViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    // Before Android 10, writing to the gallery needs the storage permission.
    val storage =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) viewModel.download()
        }

    fun download() {
        val needsPermission =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                PackageManager.PERMISSION_GRANTED
        if (needsPermission) storage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else viewModel.download()
    }

    SettingsPage(title = stringResource(R.string.neuro_link_title), onBack = null) {
        item("link.input") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                OutlinedTextField(
                    value = ui.input,
                    onValueChange = viewModel::onInput,
                    label = { Text(stringResource(R.string.neuro_link_field)) },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { clipboardText(context)?.let(viewModel::onInput) }, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(R.string.neuro_link_paste))
                    }
                    Button(onClick = viewModel::check, enabled = !ui.checking, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(R.string.neuro_link_check))
                    }
                }
                if (ui.checking) {
                    FlowLoadingIndicator()
                    Text(stringResource(R.string.neuro_link_checking), style = MaterialTheme.typography.bodySmall)
                }
                ui.message?.let { Text(stringResource(messageText(it)), style = MaterialTheme.typography.bodyMedium) }
                ui.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
        ui.info?.let { info ->
            item("link.result") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 16.dp)) {
                    info.thumbnail?.let {
                        AsyncImage(
                            model = it,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .clip(MaterialTheme.shapes.large),
                        )
                    }
                    Text(info.title, style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.neuro_quality), style = MaterialTheme.typography.titleSmall)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        (listOf(0) + info.qualities).forEach { quality ->
                            FlowFilterChip(
                                label =
                                    if (quality == 0) stringResource(R.string.neuro_link_best) else "${quality}p",
                                selected = ui.quality == quality,
                                onClick = { viewModel.chooseQuality(quality) },
                            )
                        }
                    }
                    Button(onClick = ::download, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.neuro_link_download))
                    }
                }
            }
        }
        if (downloads.isNotEmpty()) header("link.downloads", R.string.neuro_link_list)
        downloads.forEach { download ->
            item("link.download.${download.id}") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    Text(download.title, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        when (download.state) {
                            WorkInfo.State.RUNNING -> stringResource(R.string.neuro_link_running, download.percent)
                            WorkInfo.State.SUCCEEDED -> stringResource(R.string.neuro_link_done)
                            WorkInfo.State.FAILED -> stringResource(R.string.neuro_link_failed)
                            WorkInfo.State.CANCELLED -> stringResource(R.string.neuro_link_cancelled)
                            else -> stringResource(R.string.neuro_link_waiting)
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (download.state == WorkInfo.State.RUNNING) {
                        LinearWavyProgressIndicator(progress = { download.percent / 100f }, modifier = Modifier.fillMaxWidth())
                    }
                    if (!download.state.isFinished) {
                        TextButton(onClick = { viewModel.cancel(download.id) }, shapes = ButtonDefaults.shapes()) {
                            Text(stringResource(R.string.neuro_link_cancel))
                        }
                    }
                }
            }
        }
        item("link.about") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 16.dp)) {
                Text(stringResource(R.string.neuro_link_about), style = MaterialTheme.typography.bodySmall)
                FilledTonalButton(onClick = viewModel::updateEngine, enabled = !ui.updating, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(if (ui.updating) R.string.neuro_link_updating else R.string.neuro_link_update))
                }
            }
        }
    }
}

private fun clipboardText(context: Context): String? =
    context
        .getSystemService(ClipboardManager::class.java)
        ?.primaryClip
        ?.getItemAt(0)
        ?.coerceToText(context)
        ?.toString()

private fun messageText(message: LinkMessage): Int =
    when (message) {
        LinkMessage.NOT_A_LINK -> R.string.neuro_link_not_a_link
        LinkMessage.FAILED -> R.string.neuro_link_unreadable
        LinkMessage.QUEUED -> R.string.neuro_link_queued
        LinkMessage.UPDATED -> R.string.neuro_link_updated
        LinkMessage.UPDATE_FAILED -> R.string.neuro_link_update_failed
    }
