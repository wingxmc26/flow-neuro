@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.aedev.flow.ui.screens.autoshorts

import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.data.video.autoshorts.AutoShortsPolicy
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.Icons
import io.github.aedev.flow.ui.components.shorts.ShortsDownloadProgress
import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.video.autoshorts.AutoShortsBlock
import io.github.aedev.flow.data.video.autoshorts.AutoShortsMode
import io.github.aedev.flow.data.video.autoshorts.AutoShortsNetwork
import io.github.aedev.flow.ui.components.settings.SettingsPage
import io.github.aedev.flow.ui.components.settings.SettingsToggleGroupRow
import io.github.aedev.flow.ui.components.shared.FlowFilterChip
import io.github.aedev.flow.ui.components.shared.FlowLoadingIndicator
import io.github.aedev.flow.ui.components.shared.FlowSwitchRow
import io.github.aedev.flow.ui.components.shared.FlowToggleOption

@Composable
internal fun AutoShortsScreen(
    onBack: () -> Unit,
    onOpenOffline: () -> Unit,
    viewModel: AutoShortsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val settings = ui.state.settings

    // Text fields copy their first value, so wait for the stored settings.
    if (!ui.loaded) {
        FlowLoadingIndicator()
        return
    }

    fun size(bytes: Long) = Formatter.formatFileSize(context, bytes)

    var choosingChannels by rememberSaveable { mutableStateOf(false) }
    // The sheet is drawn in place rather than in its own window, so it has to come after the page to cover it.
    Box(Modifier.fillMaxSize()) {
        SettingsPage(title = stringResource(R.string.neuro_auto_title), onBack = onBack) {
            header("neuro.now", R.string.neuro_download_now)
            group(key = "neuro.now.rows") {
                row("neuro.count") { shape ->
                    NumberRow(R.string.neuro_count, settings.manualCount, shape) { v -> viewModel.change { it.copy(manualCount = v) } }
                }
                row("neuro.network") { shape ->
                    SettingsToggleGroupRow(
                        title = stringResource(R.string.neuro_network),
                        options =
                            listOf(
                                FlowToggleOption(AutoShortsNetwork.AUTO, stringResource(R.string.neuro_auto)),
                                FlowToggleOption(AutoShortsNetwork.WIFI, stringResource(R.string.neuro_network_wifi)),
                                FlowToggleOption(AutoShortsNetwork.ANY, stringResource(R.string.neuro_network_any)),
                            ),
                        selected = settings.manualNetwork,
                        onSelected = { v -> viewModel.change { it.copy(manualNetwork = v) } },
                        shape = shape,
                        summary = stringResource(R.string.neuro_network_help),
                    )
                }
                row("neuro.manual_quality") { shape ->
                    ChipsRow(R.string.neuro_quality, listOf(0) + QUALITIES, settings.manualHeight, shape, ::qualityLabel) { v ->
                        viewModel.change { it.copy(manualHeight = v) }
                    }
                }
            }
            item("neuro.now.actions") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(
                            R.string.neuro_estimate,
                            size(AutoShortsPolicy.estimatedBytes(settings.manualCount, settings.manualHeight)),
                            size(ui.freeBytes),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (ui.paused) {
                        Button(onClick = viewModel::resume, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.neuro_resume))
                        }
                    } else if (ui.batchBusy) {
                        FilledTonalButton(onClick = viewModel::pause, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.neuro_pause))
                        }
                    }
                    Button(onClick = viewModel::downloadNow, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.neuro_download_now))
                    }
                    ShortsDownloadProgress(done = ui.batchDone, total = ui.batchTotal, busy = ui.batchBusy, paused = ui.paused)
                    if (!ui.batchBusy && !ui.paused && ui.batchFound in 1 until ui.batchTotal) {
                        Text(
                            stringResource(R.string.neuro_found_only, ui.batchFound, ui.batchTotal),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    ui.state.lastBlock?.let { Text(stringResource(blockLabel(it)), style = MaterialTheme.typography.bodySmall) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = onOpenOffline, shapes = ButtonDefaults.shapes()) {
                            Text(stringResource(R.string.neuro_offline_title))
                        }
                        if (ui.active + ui.pending + ui.failed > 0) {
                            OutlinedButton(onClick = viewModel::cancelUnfinished, shapes = ButtonDefaults.shapes()) {
                                Text(stringResource(R.string.neuro_stop))
                            }
                        }
                        if (ui.failed > 0) {
                            OutlinedButton(onClick = viewModel::retryFailed, shapes = ButtonDefaults.shapes()) {
                                Text(stringResource(R.string.action_retry))
                            }
                        }
                    }
                }
            }

            group(key = "neuro.channels.rows") {
                row("neuro.channels") { shape ->
                    FlowNavRow(
                        title = stringResource(R.string.neuro_channels),
                        supportingText =
                            if (settings.channelIds.isEmpty()) {
                                stringResource(R.string.neuro_channels_all)
                            } else {
                                stringResource(R.string.neuro_channels_count, settings.channelIds.size)
                            },
                        leadingIcon = Icons.Rounded.Subscriptions,
                        shape = shape,
                        onClick = { choosingChannels = true },
                    )
                }
            }

            header("neuro.auto", R.string.neuro_automatic)
            group(key = "neuro.auto.mode") {
                row("neuro.mode") { shape ->
                    SettingsToggleGroupRow(
                        title = stringResource(R.string.neuro_mode),
                        options = AutoShortsMode.entries.map { FlowToggleOption(it, stringResource(modeLabel(it))) },
                        selected = settings.mode,
                        onSelected = { mode -> viewModel.change { it.copy(mode = mode) } },
                        shape = shape,
                        summary = stringResource(modeHelp(settings.mode)),
                    )
                }
                if (settings.mode != AutoShortsMode.MANUAL) {
                    row("neuro.paused") { shape ->
                        Toggle(R.string.neuro_paused, settings.paused, shape) { on -> viewModel.change { it.copy(paused = on) } }
                    }
                }
            }

            if (settings.mode == AutoShortsMode.CUSTOM) {
                header("neuro.limits", R.string.neuro_limits)
                group(key = "neuro.limits.rows") {
                    row("neuro.hour_limit") { shape ->
                        NumberRow(R.string.neuro_per_hour, settings.maxPerHour, shape) { v -> viewModel.change { it.copy(maxPerHour = v) } }
                    }
                    row("neuro.day_limit") { shape ->
                        NumberRow(R.string.neuro_per_day, settings.maxPerDay, shape) { v -> viewModel.change { it.copy(maxPerDay = v) } }
                    }
                    row("neuro.total_limit") { shape ->
                        NumberRow(R.string.neuro_max_total, settings.maxOnDevice, shape) { v ->
                            viewModel.change { it.copy(maxOnDevice = v) }
                        }
                    }
                    row("neuro.interval") { shape ->
                        ChipsRow(R.string.neuro_interval, listOf(15, 30, 60, 180, 360, 720), settings.intervalMinutes, shape) { v ->
                            viewModel.change { it.copy(intervalMinutes = v) }
                        }
                    }
                    row("neuro.quality") { shape ->
                        ChipsRow(R.string.neuro_quality, QUALITIES, settings.height, shape, ::qualityLabel) { v ->
                            viewModel.change { it.copy(height = v) }
                        }
                    }
                    row("neuro.keywords") { shape -> KeywordsRow(settings.keywords, shape) { v -> viewModel.change { it.copy(keywords = v) } } }
                }
                header("neuro.conditions", R.string.neuro_conditions)
                group(key = "neuro.conditions.rows") {
                    row("neuro.data_saver") { shape ->
                        Toggle(R.string.neuro_data_saver, settings.dataSaver, shape) { on -> viewModel.change { it.copy(dataSaver = on) } }
                    }
                    row("neuro.mobile") { shape ->
                        Toggle(R.string.neuro_mobile, settings.allowMobileData, shape) { on ->
                            viewModel.change { it.copy(allowMobileData = on) }
                        }
                    }
                    row("neuro.charging") { shape ->
                        Toggle(R.string.neuro_charging, settings.chargingOnly, shape) { on -> viewModel.change { it.copy(chargingOnly = on) } }
                    }
                    row("neuro.battery") { shape ->
                        ChipsRow(R.string.neuro_battery, listOf(0, 15, 30, 50, 80), settings.minBatteryPercent, shape) { v ->
                            viewModel.change { it.copy(minBatteryPercent = v) }
                        }
                    }
                    row("neuro.free") { shape ->
                        ChipsRow(R.string.neuro_free_space, listOf(512, 1024, 2048, 5120), settings.minFreeMb, shape) { v ->
                            viewModel.change { it.copy(minFreeMb = v) }
                        }
                    }
                    row("neuro.window") { shape ->
                        Toggle(R.string.neuro_window, settings.windowEnabled, shape) { on ->
                            viewModel.change { it.copy(windowEnabled = on) }
                        }
                    }
                    if (settings.windowEnabled) {
                        row("neuro.start") { shape ->
                            NumberRow(R.string.neuro_start_hour, settings.startHour, shape) { v ->
                                viewModel.change { it.copy(startHour = v.coerceIn(0, 23)) }
                            }
                        }
                        row("neuro.end") { shape ->
                            NumberRow(R.string.neuro_end_hour, settings.endHour, shape) { v ->
                                viewModel.change { it.copy(endHour = v.coerceIn(0, 23)) }
                            }
                        }
                    }
                    row("neuro.cleanup") { shape ->
                        Toggle(R.string.neuro_cleanup, settings.cleanupEnabled, shape) { on ->
                            viewModel.change { it.copy(cleanupEnabled = on) }
                        }
                    }
                    if (settings.cleanupEnabled) {
                        row("neuro.cleanup_days") { shape ->
                            ChipsRow(R.string.neuro_cleanup_days, listOf(1, 3, 7, 30), settings.cleanupAfterDays, shape) { v ->
                                viewModel.change { it.copy(cleanupAfterDays = v) }
                            }
                        }
                    }
                }
            }

            group(key = "neuro.disliked.rows") {
                row("neuro.delete_disliked") { shape ->
                    FlowSwitchRow(
                        title = stringResource(R.string.neuro_auto_delete_disliked),
                        supportingText = stringResource(R.string.neuro_auto_delete_disliked_help),
                        checked = settings.deleteDisliked,
                        shape = shape,
                        onCheckedChange = { v -> viewModel.change { it.copy(deleteDisliked = v) } },
                    )
                }
            }

            header("neuro.stats", R.string.neuro_stats)
            item("neuro.stats.text") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.neuro_stats_queue, ui.active, ui.pending, ui.failed, ui.shorts.size))
                    Text(stringResource(R.string.neuro_stats_storage, size(ui.bytes), size(ui.freeBytes)))
                    Text(stringResource(R.string.neuro_background_note), style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        if (choosingChannels) {
            ChannelChoiceSheet(
                channels = ui.channels,
                selected = settings.channelIds,
                onSelected = { ids -> viewModel.change { it.copy(channelIds = ids) } },
                onDismiss = { choosingChannels = false },
            )
        }
    }
}

private val QUALITIES = listOf(144, 240, 360, 480, 720, 1080)
private val RowPadding = 16.dp

@Composable
private fun qualityLabel(height: Int): String = if (height == 0) stringResource(R.string.neuro_auto) else "${height}p"

/** The surface of a row the settings components have no ready-made shape for. */
@Composable
private fun RowSurface(
    shape: Shape,
    content: @Composable () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(RowPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        content()
    }
}

@Composable
private fun ChipsRow(
    @StringRes title: Int,
    options: List<Int>,
    selected: Int,
    shape: Shape,
    label: @Composable (Int) -> String = { it.toString() },
    onSelect: (Int) -> Unit,
) {
    RowSurface(shape) {
        Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { option ->
                FlowFilterChip(label = label(option), selected = option == selected, onClick = { onSelect(option) })
            }
        }
    }
}

/** A typed number; 0 is shown as an empty field, and the label says what that means. */
@Composable
private fun NumberRow(
    @StringRes title: Int,
    value: Int,
    shape: Shape,
    onChange: (Int) -> Unit,
) {
    var typed by rememberSaveable { mutableStateOf(if (value == 0) "" else value.toString()) }
    RowSurface(shape) {
        OutlinedTextField(
            value = typed,
            onValueChange = { text ->
                typed = text.filter(Char::isDigit).take(5)
                onChange(typed.toIntOrNull() ?: 0)
            },
            label = { Text(stringResource(title)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun KeywordsRow(
    value: String,
    shape: Shape,
    onChange: (String) -> Unit,
) {
    var typed by rememberSaveable { mutableStateOf(value) }
    RowSurface(shape) {
        OutlinedTextField(
            value = typed,
            onValueChange = {
                typed = it
                onChange(it)
            },
            label = { Text(stringResource(R.string.neuro_keywords)) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun Toggle(
    @StringRes title: Int,
    checked: Boolean,
    shape: Shape,
    onChange: (Boolean) -> Unit,
) {
    FlowSwitchRow(title = stringResource(title), checked = checked, onCheckedChange = onChange, shape = shape)
}

@StringRes
private fun modeLabel(mode: AutoShortsMode): Int =
    when (mode) {
        AutoShortsMode.MANUAL -> R.string.neuro_mode_manual
        AutoShortsMode.AUTO -> R.string.neuro_mode_auto
        AutoShortsMode.CUSTOM -> R.string.neuro_mode_custom
    }

@StringRes
private fun modeHelp(mode: AutoShortsMode): Int =
    when (mode) {
        AutoShortsMode.MANUAL -> R.string.neuro_mode_manual_help
        AutoShortsMode.AUTO -> R.string.neuro_mode_auto_help
        AutoShortsMode.CUSTOM -> R.string.neuro_mode_custom_help
    }

@StringRes
private fun blockLabel(block: AutoShortsBlock): Int =
    when (block) {
        AutoShortsBlock.MANUAL -> R.string.neuro_block_manual
        AutoShortsBlock.PAUSED -> R.string.neuro_block_paused
        AutoShortsBlock.OUTSIDE_WINDOW -> R.string.neuro_block_window
        AutoShortsBlock.MOBILE_DATA -> R.string.neuro_block_mobile
        AutoShortsBlock.NOT_CHARGING -> R.string.neuro_block_charging
        AutoShortsBlock.LOW_BATTERY -> R.string.neuro_block_battery
        AutoShortsBlock.LOW_STORAGE -> R.string.neuro_block_storage
        AutoShortsBlock.HOURLY_LIMIT -> R.string.neuro_block_hourly
        AutoShortsBlock.DAILY_LIMIT -> R.string.neuro_block_daily
        AutoShortsBlock.DEVICE_FULL -> R.string.neuro_block_full
    }
