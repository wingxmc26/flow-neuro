@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.aedev.flow.ui.screens.autoshorts

import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import io.github.aedev.flow.data.local.PlayerPreferences
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.VisibilityOff
import io.github.aedev.flow.ui.components.shorts.ShortsDownloadProgress
import io.github.aedev.flow.ui.components.shared.defaultSheetExpandedHeight
import io.github.aedev.flow.ui.components.shared.FlowSwitchRow
import androidx.compose.material.icons.rounded.ThumbDownOffAlt
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.RemoveDone
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.shorts.queue.ShortsQueueSource
import io.github.aedev.flow.player.shorts.ShortsPlayerPool
import io.github.aedev.flow.ui.components.shared.FlowBottomSheet
import io.github.aedev.flow.ui.components.shared.FlowConfirmDialog
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.ui.components.shared.FlowRowGroup
import io.github.aedev.flow.ui.components.shared.FlowSheetHeader
import io.github.aedev.flow.ui.components.shared.flowRowGroupShape
import io.github.aedev.flow.ui.components.shared.rememberFlowBottomSheetState
import io.github.aedev.flow.ui.screens.shorts.ShortsScreen
import io.github.aedev.flow.ui.screens.shorts.ShortsViewModel
import io.github.aedev.flow.ui.theme.PlayerScrim
import io.github.aedev.flow.ui.theme.PlayerScrimContent

private enum class ClearRequest { CURRENT, WATCHED, DISLIKED, ALL }

private const val CLEAR_ROWS = 4

/**
 * The downloaded Shorts in the app's own Shorts player, so they look and behave like the online
 * feed. What only downloads need, deleting and clearing, sits in a menu on the top bar.
 */
@Composable
internal fun DownloadedShortsScreen(
    onBack: () -> Unit,
    onChannelClick: (String) -> Unit,
    onOpenSettings: (() -> Unit)? = null,
    onOnline: (() -> Unit)? = null,
    bottomPadding: Dp = 0.dp,
    viewModel: AutoShortsViewModel = hiltViewModel(),
) {
    // Its own player state, so switching to the online feed and back doesn't mix the two queues.
    val player: ShortsViewModel = hiltViewModel(key = "downloadedShorts")
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val queue by player.uiState.collectAsStateWithLifecycle()
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    var clearRequest by rememberSaveable { mutableStateOf<ClearRequest?>(null) }
    var managing by rememberSaveable { mutableStateOf(false) }
    // Opens on the Short that was on screen last time; null until that has been read.
    var anchor by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val preferences = remember(context) { PlayerPreferences(context) }
    val scope = rememberCoroutineScope()
    val unwatchedOnly = ui.state.settings.unwatchedOnly
    val source = ShortsQueueSource.Downloaded(anchor.orEmpty(), unwatchedOnly)

    LaunchedEffect(ui.loaded) {
        if (!ui.loaded || anchor != null) return@LaunchedEffect
        val last = preferences.lastShortId(downloaded = true).first()
        // Once watched to the end it may be filtered out; the next one down the list takes its place.
        val newestFirst = ui.shorts.sortedByDescending { it.createdAt }
        anchor =
            newestFirst
                .dropWhile { it.id != last }
                .firstOrNull { !unwatchedOnly || !it.watched }
                ?.id
                .orEmpty()
    }

    fun reload(removed: Set<String> = emptySet()) {
        // Carry on from the Short being watched, or the next one that survives the delete.
        val next = queue.shorts.drop(queue.currentIndex).firstOrNull { it.id !in removed }?.id.orEmpty()
        anchor = next
        player.retry(ShortsQueueSource.Downloaded(next, unwatchedOnly))
    }

    val autoDelete = ui.state.settings.deleteDisliked
    val autoDeletable = ui.shorts.filter { it.disliked && !it.kept }.map { it.id }.toSet()
    LaunchedEffect(autoDelete, autoDeletable) {
        if (autoDelete && autoDeletable.isNotEmpty()) viewModel.deleteDisliked(includeKept = false) { reload(autoDeletable) }
    }

    // The player's list follows the files on the phone, so both always count the same Shorts.
    val ids = ui.shorts.map { it.id }.toSet()
    val playable = ui.shorts.filter { !unwatchedOnly || !it.watched }.map { it.id }.toSet()
    LaunchedEffect(ui.loaded, ids, queue.isLoading) {
        if (!ui.loaded || queue.isLoading) return@LaunchedEffect
        val listed = queue.shorts.map { it.id }.toSet()
        val gone = listed - ids
        when {
            gone.isNotEmpty() -> reload(gone)

            (playable - listed).isNotEmpty() -> if (listed.isEmpty()) reload() else player.appendDownloaded(unwatchedOnly)
        }
    }
    LaunchedEffect(menuOpen, clearRequest, managing) {
        val pool = ShortsPlayerPool.getInstance()
        if (menuOpen || clearRequest != null || managing) pool.pause()
    }

    // Which Shorts to skip is a stored choice, so nothing plays until it has been read.
    if (!ui.loaded || anchor == null) {
        Box(Modifier.fillMaxSize().background(PlayerScrim))
        return
    }
    if (managing) {
        ManageShortsScreen(
            shorts = ui.shorts.sortedByDescending { it.createdAt },
            viewModel = viewModel,
            onDeleted = { reload(it) },
            onBack = { managing = false },
        )
        return
    }

    Box(Modifier.fillMaxSize().background(PlayerScrim)) {
        ShortsScreen(
            source = source,
            onBack = onBack,
            onChannelClick = onChannelClick,
            bottomNavOverlayPadding = bottomPadding,
            onOnline = onOnline,
            onMore = { menuOpen = true },
            onShortSettled = { id -> scope.launch { preferences.setLastShortId(downloaded = true, videoId = id) } },
            isTabRoot = true,
            viewModel = player,
        )

        ShortsDownloadProgress(
            done = ui.batchDone,
            total = ui.batchTotal, busy = ui.batchBusy, paused = ui.paused,
            color = PlayerScrimContent,
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(start = 16.dp, top = 52.dp, end = 16.dp),
        )

        if (ui.shorts.isNotEmpty() && playable.isEmpty() && queue.shorts.isEmpty()) {
            Column(
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.neuro_all_watched), color = PlayerScrimContent, textAlign = TextAlign.Center)
                Button(
                    onClick = { viewModel.change { it.copy(unwatchedOnly = false) } },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.neuro_show_watched))
                }
            }
        }

        if (ui.shorts.isEmpty()) {
            Column(
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(R.string.neuro_offline_empty),
                    color = PlayerScrimContent,
                    textAlign = TextAlign.Center,
                )
                if (onOpenSettings != null) {
                    Button(onClick = onOpenSettings, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(R.string.neuro_download_shorts))
                    }
                }
                if (onOnline != null) {
                    FilledTonalButton(onClick = onOnline, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(R.string.neuro_watch_online))
                    }
                }
            }
        }

        if (menuOpen) {
            val sheet = rememberFlowBottomSheetState()
            FlowBottomSheet(
                onDismiss = {
                    menuOpen = false
                    if (clearRequest == null) ShortsPlayerPool.getInstance().play()
                },
                state = sheet,
                containerColor = MaterialTheme.colorScheme.surface,
                header = { drag ->
                    FlowSheetHeader(
                        title = stringResource(R.string.neuro_offline_title),
                        onClose = { sheet.dismiss() },
                        modifier = drag,
                        subtitle =
                            stringResource(R.string.neuro_downloading, ui.active, ui.pending, ui.failed)
                                .takeIf { ui.active + ui.pending + ui.failed > 0 },
                    )
                },
            ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = defaultSheetExpandedHeight())
                            .verticalScroll(rememberScrollState())
                            .padding(top = 8.dp, bottom = 16.dp + bottomPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (onOpenSettings != null) {
                        FlowRowGroup {
                            FlowNavRow(
                                leadingIcon = Icons.Rounded.Download,
                                title = stringResource(R.string.neuro_download_shorts),
                                shape = flowRowGroupShape(0, 1),
                                onClick = { sheet.dismiss(onOpenSettings) },
                            )
                        }
                    }
                    ShortsDownloadProgress(
                        done = ui.batchDone,
                        total = ui.batchTotal, busy = ui.batchBusy, paused = ui.paused,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    FlowRowGroup {
                        FlowSwitchRow(
                            leadingIcon = Icons.Rounded.VisibilityOff,
                            title = stringResource(R.string.neuro_unwatched_only),
                            checked = unwatchedOnly,
                            shape = flowRowGroupShape(0, 2),
                            onCheckedChange = { v -> viewModel.change { it.copy(unwatchedOnly = v) } },
                        )
                        FlowNavRow(
                            leadingIcon = Icons.Rounded.Checklist,
                            title = stringResource(R.string.neuro_select),
                            enabled = ui.shorts.isNotEmpty(),
                            shape = flowRowGroupShape(1, 2),
                            onClick = {
                                managing = true
                                menuOpen = false
                            },
                        )
                    }
                    if (ui.paused || ui.batchBusy) {
                        FlowRowGroup {
                            FlowNavRow(
                                leadingIcon = if (ui.paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                title = stringResource(if (ui.paused) R.string.neuro_resume else R.string.neuro_pause),
                                showChevron = false,
                                shape = flowRowGroupShape(0, 1),
                                onClick = { if (ui.paused) viewModel.resume() else viewModel.pause() },
                            )
                        }
                    }
                    FlowRowGroup {
                        FlowSwitchRow(
                            leadingIcon = Icons.Rounded.ThumbDown,
                            title = stringResource(R.string.neuro_auto_delete_disliked),
                            supportingText = stringResource(R.string.neuro_auto_delete_disliked_help),
                            checked = autoDelete,
                            shape = flowRowGroupShape(0, 1),
                            onCheckedChange = { v -> viewModel.change { it.copy(deleteDisliked = v) } },
                        )
                    }
                    FlowRowGroup {
                        FlowNavRow(
                            leadingIcon = Icons.Rounded.Delete,
                            title = stringResource(R.string.neuro_delete_current),
                            enabled = ui.shorts.isNotEmpty(),
                            showChevron = false,
                            shape = flowRowGroupShape(0, CLEAR_ROWS),
                            onClick = {
                                clearRequest = ClearRequest.CURRENT
                                sheet.dismiss()
                            },
                        )
                        FlowNavRow(
                            leadingIcon = Icons.Rounded.RemoveDone,
                            title = stringResource(R.string.neuro_clear_watched),
                            supportingText = stringResource(R.string.neuro_count_shorts, ui.shorts.count { it.watched }),
                            enabled = ui.shorts.any { it.watched },
                            showChevron = false,
                            shape = flowRowGroupShape(1, CLEAR_ROWS),
                            onClick = {
                                clearRequest = ClearRequest.WATCHED
                                sheet.dismiss()
                            },
                        )
                        FlowNavRow(
                            leadingIcon = Icons.Rounded.ThumbDownOffAlt,
                            title = stringResource(R.string.neuro_clear_disliked),
                            supportingText = stringResource(R.string.neuro_count_shorts, ui.shorts.count { it.disliked }),
                            enabled = ui.shorts.any { it.disliked },
                            showChevron = false,
                            shape = flowRowGroupShape(2, CLEAR_ROWS),
                            onClick = {
                                clearRequest = ClearRequest.DISLIKED
                                sheet.dismiss()
                            },
                        )
                        FlowNavRow(
                            leadingIcon = Icons.Rounded.DeleteSweep,
                            title = stringResource(R.string.neuro_clear_all),
                            supportingText = stringResource(R.string.neuro_count_shorts, ui.shorts.size),
                            enabled = ui.shorts.size + ui.active + ui.pending + ui.failed > 0,
                            showChevron = false,
                            destructive = true,
                            shape = flowRowGroupShape(3, CLEAR_ROWS),
                            onClick = {
                                clearRequest = ClearRequest.ALL
                                sheet.dismiss()
                            },
                        )
                    }
                }
            }
        }
    }

    clearRequest?.let { request ->
        val title =
            when (request) {
                ClearRequest.CURRENT -> R.string.neuro_delete_current
                ClearRequest.WATCHED -> R.string.neuro_clear_watched
                ClearRequest.DISLIKED -> R.string.neuro_clear_disliked
                ClearRequest.ALL -> R.string.neuro_clear_all
            }
        val message =
            when (request) {
                ClearRequest.CURRENT -> R.string.neuro_delete_confirm
                ClearRequest.WATCHED -> R.string.neuro_clear_watched_confirm
                ClearRequest.DISLIKED -> R.string.neuro_clear_disliked_confirm
                ClearRequest.ALL -> R.string.neuro_clear_all_confirm
            }
        FlowConfirmDialog(
            title = stringResource(title),
            text = stringResource(message),
            confirmLabel = stringResource(R.string.neuro_delete),
            onConfirm = {
                clearRequest = null
                when (request) {
                    ClearRequest.CURRENT ->
                        queue.shorts.getOrNull(queue.currentIndex)?.let { short ->
                            viewModel.delete(short.id) { reload(setOf(short.id)) }
                        }
                    ClearRequest.WATCHED -> {
                        val removed = ui.shorts.filter { it.watched }.map { it.id }.toSet()
                        viewModel.clearWatched { reload(removed) }
                    }
                    ClearRequest.DISLIKED -> {
                        val removed = ui.shorts.filter { it.disliked }.map { it.id }.toSet()
                        viewModel.deleteDisliked(includeKept = true) { reload(removed) }
                    }
                    ClearRequest.ALL -> viewModel.clearAll { reload() }
                }
            },
            onDismiss = {
                clearRequest = null
                ShortsPlayerPool.getInstance().play()
            },
        )
    }
}
