package io.github.aedev.flow.ui.components.shorts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.media3.common.Player

/**
 * Holds the screen on until playback is paused. It follows the player's intent to play, not whether
 * frames are moving, so buffering and loop restarts never let the display time out.
 */
@Composable
internal fun Modifier.keepScreenOnWhilePlaying(player: Player?): Modifier {
    var wanted by remember(player) { mutableStateOf(player?.playWhenReady == true) }
    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onPlayWhenReadyChanged(
                    playWhenReady: Boolean,
                    reason: Int,
                ) {
                    wanted = playWhenReady
                }
            }
        player?.addListener(listener)
        wanted = player?.playWhenReady == true
        onDispose { player?.removeListener(listener) }
    }
    return if (wanted) this.keepScreenOn() else this
}
