@file:kotlin.OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package io.github.aedev.flow.ui.screens.autoshorts

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.aedev.flow.R
import io.github.aedev.flow.ui.components.shared.FlowConfirmDialog
import io.github.aedev.flow.ui.components.shared.FlowSelectionAction
import io.github.aedev.flow.ui.components.shared.FlowSelectionToolbar

private const val POSTER_RATIO = 9f / 16f

/** The downloaded Shorts as a grid, to delete or save several at once. */
@Composable
internal fun ManageShortsScreen(
    shorts: List<OfflineShort>,
    viewModel: AutoShortsViewModel,
    onDeleted: (Set<String>) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    var confirming by remember { mutableStateOf(false) }
    // Anything deleted elsewhere drops out of the selection.
    val selected = chosen.intersect(shorts.map { it.id }.toSet())
    BackHandler { if (selected.isEmpty()) onBack() else chosen = emptySet() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.neuro_select)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.btn_back))
                    }
                },
                actions = {
                    IconButton(onClick = { chosen = shorts.map { it.id }.toSet() }) {
                        Icon(Icons.Rounded.SelectAll, contentDescription = stringResource(R.string.neuro_select_all))
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(104.dp),
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 120.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(shorts, key = { it.id }) { short ->
                    val on = short.id in selected
                    Box(
                        Modifier
                            .aspectRatio(POSTER_RATIO)
                            .clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .toggleable(value = on, role = Role.Checkbox) {
                                chosen = if (it) selected + short.id else selected - short.id
                            },
                    ) {
                        AsyncImage(short.thumbnail, short.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        if (on) {
                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)))
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                            )
                        }
                    }
                }
            }
            FlowSelectionToolbar(
                visible = selected.isNotEmpty(),
                summary = stringResource(R.string.neuro_count_shorts, selected.size),
                actions =
                    listOf(
                        FlowSelectionAction(Icons.Rounded.PhotoLibrary, stringResource(R.string.neuro_save_gallery)) {
                            viewModel.saveToGallery(selected) { saved ->
                                Toast
                                    .makeText(context, context.getString(R.string.neuro_gallery_count, saved), Toast.LENGTH_SHORT)
                                    .show()
                            }
                            chosen = emptySet()
                        },
                        FlowSelectionAction(Icons.Rounded.Delete, stringResource(R.string.neuro_delete)) { confirming = true },
                    ),
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    if (confirming) {
        FlowConfirmDialog(
            title = stringResource(R.string.neuro_delete),
            text = stringResource(R.string.neuro_delete_selected_confirm, selected.size),
            confirmLabel = stringResource(R.string.neuro_delete),
            onConfirm = {
                val removed = selected
                confirming = false
                chosen = emptySet()
                viewModel.deleteSelected(removed) { onDeleted(removed) }
            },
            onDismiss = { confirming = false },
        )
    }
}
