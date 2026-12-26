package io.github.aedev.flow.ui.screens.autoshorts

import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.video.autoshorts.AutoShortsBlock
import io.github.aedev.flow.data.video.autoshorts.AutoShortsMode
import io.github.aedev.flow.ui.components.layout.topbar.FlowTopBar
import java.text.DateFormat
import java.util.Date

@Composable
internal fun AutoShortsScreen(
    onBack: () -> Unit,
    onOpenOffline: () -> Unit,
    viewModel: AutoShortsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val settings = ui.state.settings

    fun size(bytes: Long) = Formatter.formatFileSize(context, bytes)

    // Text fields copy their first value, so wait for the stored settings.
    if (!ui.loaded) return

    Scaffold(
        contentWindowInsets = WindowInsets(0.dp),
        topBar = { FlowTopBar(title = stringResource(R.string.neuro_auto_title), onBack = onBack) },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Choices(
                label = R.string.neuro_mode,
                options = AutoShortsMode.entries,
                selected = settings.mode,
                text = { stringResource(modeLabel(it)) },
                onSelect = { mode -> viewModel.change { it.copy(mode = mode) } },
            )
            Text(stringResource(modeHelp(settings.mode)), style = MaterialTheme.typography.bodySmall)

            if (settings.mode != AutoShortsMode.MANUAL) {
                Toggle(R.string.neuro_paused, settings.paused) { on -> viewModel.change { it.copy(paused = on) } }
            }

            if (settings.mode == AutoShortsMode.CUSTOM) {
                NumberField(R.string.neuro_per_hour, settings.maxPerHour) { v -> viewModel.change { it.copy(maxPerHour = v) } }
                NumberField(R.string.neuro_per_day, settings.maxPerDay) { v -> viewModel.change { it.copy(maxPerDay = v) } }
                NumberField(R.string.neuro_max_total, settings.maxOnDevice) { v -> viewModel.change { it.copy(maxOnDevice = v) } }
                Numbers(R.string.neuro_interval, listOf(15, 30, 60, 180, 360, 720), settings.intervalMinutes) { v ->
                    viewModel.change { it.copy(intervalMinutes = v) }
                }
                Numbers(R.string.neuro_quality, listOf(144, 240, 360, 480, 720, 1080), settings.height) { v ->
                    viewModel.change { it.copy(height = v) }
                }
                Toggle(R.string.neuro_data_saver, settings.dataSaver) { on -> viewModel.change { it.copy(dataSaver = on) } }
                Toggle(R.string.neuro_window, settings.windowEnabled) { on -> viewModel.change { it.copy(windowEnabled = on) } }
                if (settings.windowEnabled) {
                    NumberField(R.string.neuro_start_hour, settings.startHour) { v ->
                        viewModel.change { it.copy(startHour = v.coerceIn(0, 23)) }
                    }
                    NumberField(R.string.neuro_end_hour, settings.endHour) { v ->
                        viewModel.change { it.copy(endHour = v.coerceIn(0, 23)) }
                    }
                }
                Toggle(R.string.neuro_mobile, settings.allowMobileData) { on -> viewModel.change { it.copy(allowMobileData = on) } }
                Toggle(R.string.neuro_charging, settings.chargingOnly) { on -> viewModel.change { it.copy(chargingOnly = on) } }
                Numbers(R.string.neuro_battery, listOf(0, 15, 30, 50, 80), settings.minBatteryPercent, zeroIsUnlimited = false) { v ->
                    viewModel.change { it.copy(minBatteryPercent = v) }
                }
                Numbers(R.string.neuro_free_space, listOf(512, 1024, 2048, 5120), settings.minFreeMb) { v ->
                    viewModel.change { it.copy(minFreeMb = v) }
                }
                var keywords by rememberSaveable { mutableStateOf(settings.keywords) }
                OutlinedTextField(
                    value = keywords,
                    onValueChange = { text ->
                        keywords = text
                        viewModel.change { it.copy(keywords = text) }
                    },
                    label = { Text(stringResource(R.string.neuro_keywords)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Toggle(R.string.neuro_cleanup, settings.cleanupEnabled) { on -> viewModel.change { it.copy(cleanupEnabled = on) } }
                if (settings.cleanupEnabled) {
                    Numbers(R.string.neuro_cleanup_days, listOf(1, 3, 7, 30), settings.cleanupAfterDays) { v ->
                        viewModel.change { it.copy(cleanupAfterDays = v) }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = viewModel::downloadNow) { Text(stringResource(R.string.neuro_download_now)) }
                OutlinedButton(onClick = onOpenOffline) { Text(stringResource(R.string.neuro_offline_title)) }
            }
            if (ui.failed > 0) {
                OutlinedButton(onClick = viewModel::retryFailed) { Text(stringResource(R.string.neuro_retry_failed)) }
            }

            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.neuro_stats), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.neuro_stats_queue, ui.active, ui.pending, ui.failed, ui.shorts.size))
            Text(stringResource(R.string.neuro_stats_usage, ui.queuedLastHour, ui.queuedLastDay))
            Text(stringResource(R.string.neuro_stats_storage, size(ui.autoBytes), size(ui.freeBytes)))
            if (ui.state.lastRunAt > 0L) {
                val time = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(ui.state.lastRunAt))
                Text(stringResource(R.string.neuro_last_run, time))
                ui.state.lastBlock?.let { Text(stringResource(blockLabel(it))) }
            }
            Text(stringResource(R.string.neuro_background_note), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun <T> Choices(
    @StringRes label: Int,
    options: List<T>,
    selected: T,
    text: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    Column {
        Text(stringResource(label), style = MaterialTheme.typography.titleSmall)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { option ->
                FilterChip(selected = option == selected, onClick = { onSelect(option) }, label = { Text(text(option)) })
            }
        }
    }
}

@Composable
private fun Numbers(
    @StringRes label: Int,
    options: List<Int>,
    selected: Int,
    zeroIsUnlimited: Boolean = true,
    onSelect: (Int) -> Unit,
) {
    val unlimited = stringResource(R.string.neuro_unlimited)
    Choices(label, options, selected, { if (it == 0 && zeroIsUnlimited) unlimited else it.toString() }, onSelect)
}

@Composable
private fun NumberField(
    @StringRes label: Int,
    value: Int,
    onChange: (Int) -> Unit,
) {
    var typed by rememberSaveable { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = typed,
        onValueChange = { text ->
            typed = text.filter(Char::isDigit).take(5)
            typed.toIntOrNull()?.let(onChange)
        },
        label = { Text(stringResource(label)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun Toggle(
    @StringRes label: Int,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(stringResource(label), modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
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
