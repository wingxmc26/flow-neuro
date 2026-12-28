package io.github.aedev.flow.ui.components.shorts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R

/** "12 / 500" over a bar, while a batch of Shorts is downloading. Draws nothing otherwise. */
@Composable
internal fun ShortsDownloadProgress(
    done: Int,
    total: Int,
    busy: Boolean,
    modifier: Modifier = Modifier,
    paused: Boolean = false,
    color: Color = LocalContentColor.current,
) {
    if ((!busy && !paused) || total <= 0) return
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(if (paused) R.string.neuro_progress_paused else R.string.neuro_progress, done, total),
            style = MaterialTheme.typography.labelMedium,
            color = color,
        )
        LinearProgressIndicator(
            progress = { (done.toFloat() / total).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
