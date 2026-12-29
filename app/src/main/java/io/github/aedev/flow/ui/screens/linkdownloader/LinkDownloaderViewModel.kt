package io.github.aedev.flow.ui.screens.linkdownloader

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.linkdownloader.LinkDownloadEngine
import io.github.aedev.flow.data.linkdownloader.LinkDownloadWorker
import io.github.aedev.flow.data.linkdownloader.LinkInfo
import io.github.aedev.flow.data.linkdownloader.LinkRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

enum class LinkMessage { NOT_A_LINK, FAILED, QUEUED, UPDATED, UPDATE_FAILED }

data class LinkUi(
    val input: String = "",
    val info: LinkInfo? = null,
    val quality: Int = 0,
    val checking: Boolean = false,
    val updating: Boolean = false,
    val message: LinkMessage? = null,
    /** The engine's own words about a failure, which say more than ours can. */
    val detail: String? = null,
)

@HiltViewModel
class LinkDownloaderViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val engine: LinkDownloadEngine,
    ) : ViewModel() {
        private val state = MutableStateFlow(LinkUi())
        val ui = state.asStateFlow()

        val downloads =
            LinkDownloadWorker.downloads(context).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

        init {
            viewModelScope.launch {
                try {
                    engine.updateIfStale()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Could not refresh the engine", e)
                }
            }
        }

        fun onInput(text: String) = state.update { it.copy(input = text, info = null, message = null, detail = null) }

        fun chooseQuality(quality: Int) = state.update { it.copy(quality = quality) }

        fun check() {
            val url = LinkRules.firstUrl(state.value.input)
            if (url == null) {
                state.update { it.copy(message = LinkMessage.NOT_A_LINK) }
                return
            }
            if (state.value.checking) return
            state.update { it.copy(checking = true, info = null, message = null, detail = null) }
            viewModelScope.launch {
                try {
                    val info = engine.probe(url)
                    state.update { it.copy(checking = false, info = info, quality = 0) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Could not read the link", e)
                    state.update { it.copy(checking = false, message = LinkMessage.FAILED, detail = reason(e)) }
                }
            }
        }

        fun download() {
            val info = state.value.info ?: return
            LinkDownloadWorker.enqueue(context, info, state.value.quality)
            state.update { LinkUi(message = LinkMessage.QUEUED) }
        }

        fun cancel(id: UUID) = LinkDownloadWorker.cancel(context, id)

        fun updateEngine() {
            if (state.value.updating) return
            state.update { it.copy(updating = true, message = null, detail = null) }
            viewModelScope.launch {
                try {
                    engine.update()
                    state.update { it.copy(updating = false, message = LinkMessage.UPDATED) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Could not update the engine", e)
                    state.update { it.copy(updating = false, message = LinkMessage.UPDATE_FAILED, detail = reason(e)) }
                }
            }
        }

        private fun reason(e: Exception): String? =
            e.message
                ?.lineSequence()
                ?.lastOrNull { it.isNotBlank() }
                ?.take(200)

        private companion object {
            const val TAG = "LinkDownloader"
        }
    }
