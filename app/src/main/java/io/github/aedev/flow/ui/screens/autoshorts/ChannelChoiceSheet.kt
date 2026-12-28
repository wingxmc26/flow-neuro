package io.github.aedev.flow.ui.screens.autoshorts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.local.ChannelSubscription
import io.github.aedev.flow.ui.components.shared.FlowBottomSheet
import io.github.aedev.flow.ui.components.shared.FlowSheetHeader
import io.github.aedev.flow.ui.components.shared.FlowSwitchRow
import io.github.aedev.flow.ui.components.shared.defaultSheetExpandedHeight
import io.github.aedev.flow.ui.components.shared.flowRowGroupShape
import io.github.aedev.flow.ui.components.shared.rememberFlowBottomSheetState

/** Which subscribed channels to download Shorts from; none chosen means the recommendation feed. */
@Composable
internal fun ChannelChoiceSheet(
    channels: List<ChannelSubscription>,
    selected: Set<String>,
    onSelected: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberFlowBottomSheetState()
    FlowBottomSheet(
        onDismiss = onDismiss,
        state = sheet,
        containerColor = MaterialTheme.colorScheme.surface,
        header = { drag ->
            FlowSheetHeader(
                title = stringResource(R.string.neuro_channels),
                onClose = { sheet.dismiss() },
                modifier = drag,
            )
        },
    ) {
        LazyColumn(
            modifier = Modifier.heightIn(max = defaultSheetExpandedHeight()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (channels.isEmpty()) {
                item { Text(stringResource(R.string.neuro_channels_none), Modifier.padding(vertical = 24.dp)) }
            }
            if (selected.isNotEmpty()) {
                item { TextButton(onClick = { onSelected(emptySet()) }) { Text(stringResource(R.string.neuro_channels_clear)) } }
            }
            itemsIndexed(channels, key = { _, channel -> channel.channelId }) { index, channel ->
                FlowSwitchRow(
                    title = channel.channelName,
                    checked = channel.channelId in selected,
                    shape = flowRowGroupShape(index, channels.size),
                    onCheckedChange = { on -> onSelected(if (on) selected + channel.channelId else selected - channel.channelId) },
                )
            }
        }
    }
}
