package io.github.aedev.flow.data.video.autoshorts

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.profile.ActiveProfile
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class AutoShortsState(
    val settings: AutoShortsSettings = AutoShortsSettings(),
    val log: List<AutoShortsEntry> = emptyList(),
    /** Offline likes (true) and dislikes (false). Stored on this device only, never sent to YouTube. */
    val ratings: Map<String, Boolean> = emptyMap(),
    val favourites: Set<String> = emptySet(),
    val lastRunAt: Long = 0L,
    val lastBlock: AutoShortsBlock? = null,
    val lastWanted: Int = 0,
    val lastQueued: Int = 0,
    /** The latest pass that had something to download, for the "12 / 50" bar. */
    val batchStartedAt: Long = 0L,
    val batchWanted: Int = 0,
    val batchRunning: Boolean = false,
    /** Shorts to copy to the gallery as soon as their download finishes. */
    val galleryPending: Set<String> = emptySet(),
)

/** Everything the auto downloader and the offline player remember, one file per profile. */
@Singleton
class AutoShortsStore
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val json =
            Json {
                ignoreUnknownKeys = true
                coerceInputValues = true
            }

        private val preferences: SharedPreferences by lazy {
            context.getSharedPreferences("auto_shorts_" + ActiveProfile.get(context).id, Context.MODE_PRIVATE)
        }

        fun read(): AutoShortsState =
            preferences
                .getString(KEY, null)
                ?.let { runCatching { json.decodeFromString(AutoShortsState.serializer(), it) }.getOrNull() }
                ?: AutoShortsState()

        @Synchronized
        fun update(change: (AutoShortsState) -> AutoShortsState) {
            val next = change(read())
            val trimmed = next.copy(log = next.log.takeLast(MAX_LOG))
            preferences.edit().putString(KEY, json.encodeToString(AutoShortsState.serializer(), trimmed)).apply()
        }

        val state: Flow<AutoShortsState> =
            callbackFlow {
                val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(read()) }
                preferences.registerOnSharedPreferenceChangeListener(listener)
                trySend(read())
                awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
            }

        private companion object {
            const val KEY = "state"
            const val MAX_LOG = 2000
        }
    }
