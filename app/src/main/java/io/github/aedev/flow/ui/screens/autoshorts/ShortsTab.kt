package io.github.aedev.flow.ui.screens.autoshorts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** The Shorts tab: opens on the downloaded Shorts when there are any, else on the online feed. */
@Composable
internal fun ShortsTab(
    bottomPadding: Dp,
    onOpenSettings: () -> Unit,
    onChannelClick: (String) -> Unit,
    online: @Composable (onShowDownloads: () -> Unit) -> Unit,
    viewModel: AutoShortsViewModel = hiltViewModel(),
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    var downloaded by rememberSaveable { mutableStateOf<Boolean?>(null) }
    // Decided once, so a download finishing while watching online doesn't switch the screen.
    LaunchedEffect(ui.loaded) {
        if (ui.loaded && downloaded == null) downloaded = ui.shorts.isNotEmpty()
    }
    when (downloaded) {
        true ->
            DownloadedShortsScreen(
                onBack = { downloaded = false },
                onChannelClick = onChannelClick,
                onOpenSettings = onOpenSettings,
                onOnline = { downloaded = false },
                bottomPadding = bottomPadding,
                viewModel = viewModel,
            )

        false -> online { downloaded = true }

        null -> Unit
    }
}
