package io.github.aedev.flow.ui.screens.autoshorts

import android.net.Uri
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import io.github.aedev.flow.R
import io.github.aedev.flow.data.video.storage.DownloadFiles
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

private enum class ShortsFilter(
    @StringRes val label: Int,
) {
    ALL(R.string.neuro_filter_all),
    UNWATCHED(R.string.neuro_filter_unwatched),
    WATCHED(R.string.neuro_filter_watched),
    FAVOURITES(R.string.neuro_filter_favourites),
}

/** Full screen vertical player over the downloaded Shorts. One ExoPlayer, to stay light on 4 GB phones. */
@OptIn(UnstableApi::class)
@Composable
internal fun OfflineShortsScreen(
    onBack: () -> Unit,
    viewModel: AutoShortsViewModel = hiltViewModel(),
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(ShortsFilter.ALL) }
    var newestFirst by rememberSaveable { mutableStateOf(true) }
    var loop by rememberSaveable { mutableStateOf(true) }

    // The list is fixed when the viewer changes it, not when watching changes a row, so pages never jump.
    val ids =
        remember(ui.loaded, ui.shorts.map { it.id }.toSet(), query, filter, newestFirst) {
            ui.shorts
                .filter {
                    when (filter) {
                        ShortsFilter.ALL -> true
                        ShortsFilter.UNWATCHED -> !it.watched
                        ShortsFilter.WATCHED -> it.watched
                        ShortsFilter.FAVOURITES -> it.favourite
                    }
                }.filter { it.title.contains(query, ignoreCase = true) || it.channel.contains(query, ignoreCase = true) }
                .sortedBy { if (newestFirst) -it.createdAt else it.createdAt }
                .map { it.id }
        }
    val byId = ui.shorts.associateBy { it.id }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            !ui.loaded -> CircularProgressIndicator(Modifier.align(Alignment.Center))

            ids.isEmpty() ->
                Text(
                    stringResource(if (ui.shorts.isEmpty()) R.string.neuro_offline_empty else R.string.neuro_offline_no_match),
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center).padding(32.dp),
                )

            else ->
                key(query, filter, newestFirst) {
                    ReelPager(ids.mapNotNull { byId[it] }, loop, { loop = !loop }, viewModel)
                }
        }

        Column(Modifier.statusBarsPadding().padding(horizontal = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconAction(Icons.AutoMirrored.Filled.ArrowBack, R.string.neuro_back, onClick = onBack)
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.neuro_search), color = Color.White) },
                    singleLine = true,
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                        ),
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val colors =
                    FilterChipDefaults.filterChipColors(
                        containerColor = Color.Black.copy(alpha = 0.5f),
                        labelColor = Color.White,
                    )
                ShortsFilter.entries.forEach {
                    FilterChip(selected = it == filter, onClick = { filter = it }, label = { Text(stringResource(it.label)) }, colors = colors)
                }
                FilterChip(
                    selected = false,
                    onClick = { newestFirst = !newestFirst },
                    label = { Text(stringResource(if (newestFirst) R.string.neuro_sort_newest else R.string.neuro_sort_oldest)) },
                    colors = colors,
                )
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ReelPager(
    shorts: List<OfflineShort>,
    loop: Boolean,
    onToggleLoop: () -> Unit,
    viewModel: AutoShortsViewModel,
) {
    val context = LocalContext.current
    val pager = rememberPagerState { shorts.size }
    val current = shorts.getOrNull(pager.settledPage) ?: return
    var playing by remember { mutableStateOf(true) }
    var fraction by remember { mutableStateOf(0f) }
    var failed by remember { mutableStateOf(false) }
    var ended by remember { mutableStateOf(0) }
    var confirmDelete by remember { mutableStateOf(false) }
    val player =
        remember {
            ExoPlayer.Builder(context).build().apply {
                setAudioAttributes(
                    AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                    true,
                )
                setHandleAudioBecomingNoisy(true)
            }
        }
    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onPlayWhenReadyChanged(
                    playWhenReady: Boolean,
                    reason: Int,
                ) {
                    playing = playWhenReady
                }

                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_ENDED) ended++
                }

                override fun onPlayerError(error: PlaybackException) {
                    failed = true
                }
            }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    val latest by rememberUpdatedState(current)

    fun save(short: OfflineShort) {
        if (player.duration > 0) viewModel.saveProgress(short, player.currentPosition, player.duration)
    }

    LaunchedEffect(current.id) {
        failed = false
        fraction = 0f
        val uri = if (DownloadFiles.isDocument(current.path)) Uri.parse(current.path) else Uri.fromFile(File(current.path))
        player.setMediaItem(MediaItem.fromUri(uri), viewModel.savedPosition(current.id))
        player.prepare()
        player.play()
    }
    DisposableEffect(current.id) {
        val shown = current
        // Runs before the next item is set, so the position still belongs to this Short.
        onDispose { save(shown) }
    }
    LaunchedEffect(loop) { player.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF }
    LaunchedEffect(ended) {
        if (ended > 0) {
            save(current)
            if (pager.currentPage < shorts.lastIndex) launch { pager.animateScrollToPage(pager.currentPage + 1) }
        }
    }
    LaunchedEffect(current.id) {
        var ticks = 0
        while (true) {
            delay(250)
            val duration = player.duration
            if (duration > 0) fraction = player.currentPosition.toFloat() / duration
            // Every 2 seconds, so a looping Short is recorded as watched without swiping away.
            if (++ticks % 8 == 0 && player.isPlaying) save(latest)
        }
    }
    LifecycleResumeEffect(player) {
        onPauseOrDispose {
            save(latest)
            player.pause()
        }
    }

    VerticalPager(state = pager, modifier = Modifier.fillMaxSize(), key = { shorts[it].id }) { page ->
        val short = shorts[page]
        Box(
            Modifier.fillMaxSize().clickable { if (player.playWhenReady) player.pause() else player.play() },
            contentAlignment = Alignment.Center,
        ) {
            if (page == pager.settledPage && !failed) {
                AndroidView(
                    factory = { PlayerView(it).apply { useController = false } },
                    update = { it.player = player },
                    onRelease = { it.player = null },
                    modifier = Modifier.fillMaxSize(),
                )
                if (!playing) Icon(Icons.Filled.PlayArrow, stringResource(R.string.neuro_play), tint = Color.White)
            } else {
                AsyncImage(short.thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                if (failed && page == pager.settledPage) Text(stringResource(R.string.neuro_play_failed), color = Color.White)
            }
        }
    }

    Box(Modifier.fillMaxSize().navigationBarsPadding()) {
        Column(Modifier.align(Alignment.CenterEnd).padding(8.dp)) {
            IconAction(
                if (current.favourite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                R.string.neuro_favourite,
            ) { viewModel.toggleFavourite(current.id) }
            IconAction(
                if (current.liked == true) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                R.string.neuro_like,
            ) { viewModel.rate(current.id, true) }
            IconAction(
                if (current.liked == false) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown,
                R.string.neuro_dislike,
            ) { viewModel.rate(current.id, false) }
            IconAction(
                Icons.Filled.Loop,
                R.string.neuro_loop,
                tint = if (loop) MaterialTheme.colorScheme.primary else Color.White,
                onClick = onToggleLoop,
            )
            IconAction(Icons.Filled.Delete, R.string.neuro_delete) { confirmDelete = true }
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp)) {
            Text(current.title, color = Color.White, maxLines = 2)
            Text(current.channel, color = Color.White.copy(alpha = 0.7f), maxLines = 1)
            Text(stringResource(R.string.neuro_local_only), color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelSmall)
            LinearProgressIndicator(progress = { fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.neuro_delete)) },
            text = { Text(stringResource(R.string.neuro_delete_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        player.stop()
                        viewModel.delete(current.id)
                    },
                ) { Text(stringResource(R.string.neuro_delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun IconAction(
    icon: ImageVector,
    @StringRes description: Int,
    tint: Color = Color.White,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick) { Icon(icon, stringResource(description), tint = tint) }
}
