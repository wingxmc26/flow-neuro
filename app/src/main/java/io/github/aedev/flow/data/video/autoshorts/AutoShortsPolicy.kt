package io.github.aedev.flow.data.video.autoshorts

import kotlinx.serialization.Serializable

/** MANUAL never downloads on its own, AUTO uses safe defaults, CUSTOM uses every rule below. */
enum class AutoShortsMode { MANUAL, AUTO, CUSTOM }

/** The network a "download now" tap may use; AUTO follows the automatic rules. */
enum class AutoShortsNetwork { AUTO, WIFI, ANY }

/** What one "download now" tap does, or why it cannot. */
data class ManualPlan(
    val count: Int,
    val height: Int,
    val block: AutoShortsBlock? = null,
)

/** A limit of 0 means unlimited. */
@Serializable
data class AutoShortsSettings(
    val mode: AutoShortsMode = AutoShortsMode.MANUAL,
    val paused: Boolean = false,
    val maxPerHour: Int = 5,
    val maxPerDay: Int = 20,
    val maxOnDevice: Int = 50,
    val intervalMinutes: Int = 60,
    val windowEnabled: Boolean = false,
    val startHour: Int = 22,
    val endHour: Int = 6,
    val allowMobileData: Boolean = false,
    val chargingOnly: Boolean = false,
    val minBatteryPercent: Int = 30,
    val minFreeMb: Int = 1024,
    val height: Int = 480,
    val dataSaver: Boolean = false,
    /** Comma separated; empty takes every recommended Short. */
    val keywords: String = "",
    val cleanupEnabled: Boolean = false,
    val cleanupAfterDays: Int = 3,
    /** Read from the stored settings, not [effective]: it holds in every mode. */
    val deleteDisliked: Boolean = false,
    /** Also held in every mode: the player skips Shorts already watched. */
    val unwatchedOnly: Boolean = false,
    /** Channel ids to download from; empty takes the recommendation feed. */
    val channelIds: Set<String> = emptySet(),
    /** "Download now" choices; 0 and AUTO let the app decide. */
    val manualCount: Int = 0,
    val manualHeight: Int = 0,
    val manualNetwork: AutoShortsNetwork = AutoShortsNetwork.AUTO,
) {
    /** The rules in force: AUTO ignores the custom values but keeps the pause switch. */
    fun effective(): AutoShortsSettings = if (mode == AutoShortsMode.AUTO) AutoShortsSettings(mode = mode, paused = paused) else this

    val downloadHeight: Int get() = if (dataSaver) minOf(height, DATA_SAVER_HEIGHT) else height

    companion object {
        const val DATA_SAVER_HEIGHT = 360
    }
}

/** One Short the automatic downloader queued. */
@Serializable
data class AutoShortsEntry(
    val videoId: String,
    val queuedAt: Long,
)

data class DeviceConditions(
    val metered: Boolean,
    val charging: Boolean,
    val batteryPercent: Int,
    val freeBytes: Long,
)

enum class AutoShortsBlock { MANUAL, PAUSED, OUTSIDE_WINDOW, MOBILE_DATA, NOT_CHARGING, LOW_BATTERY, LOW_STORAGE, HOURLY_LIMIT, DAILY_LIMIT, DEVICE_FULL }

/** How many Shorts one run may queue, or why it may queue none. */
data class AutoShortsAllowance(
    val count: Int,
    val block: AutoShortsBlock? = null,
)

object AutoShortsPolicy {
    /** Keeps one run small, so a changed condition takes effect by the next one. */
    const val MAX_PER_RUN = 5
    const val AUTO_COUNT = 10
    const val MAX_MANUAL = 1000
    private const val AUTO_HEIGHT = 480
    private const val HOUR_MS = 3_600_000L
    private const val DAY_MS = 24 * HOUR_MS
    private const val MB = 1024L * 1024L

    /** [start] inclusive to [end] exclusive, wrapping past midnight; equal hours mean all day. */
    fun inWindow(
        hour: Int,
        start: Int,
        end: Int,
    ): Boolean =
        when {
            start == end -> true
            start < end -> hour in start until end
            else -> hour >= start || hour < end
        }

    fun queuedInLast(
        log: List<AutoShortsEntry>,
        nowMs: Long,
        spanMs: Long,
    ): Int = log.count { nowMs - it.queuedAt in 0 until spanMs }

    fun queuedLastHour(
        log: List<AutoShortsEntry>,
        nowMs: Long,
    ): Int = queuedInLast(log, nowMs, HOUR_MS)

    fun queuedLastDay(
        log: List<AutoShortsEntry>,
        nowMs: Long,
    ): Int = queuedInLast(log, nowMs, DAY_MS)

    fun allowance(
        settings: AutoShortsSettings,
        conditions: DeviceConditions,
        log: List<AutoShortsEntry>,
        onDevice: Int,
        nowMs: Long,
        hourOfDay: Int,
    ): AutoShortsAllowance {
        val rules = settings.effective()
        val block =
            when {
                rules.mode == AutoShortsMode.MANUAL -> AutoShortsBlock.MANUAL
                rules.paused -> AutoShortsBlock.PAUSED
                rules.windowEnabled && !inWindow(hourOfDay, rules.startHour, rules.endHour) -> AutoShortsBlock.OUTSIDE_WINDOW
                conditions.metered && !rules.allowMobileData -> AutoShortsBlock.MOBILE_DATA
                rules.chargingOnly && !conditions.charging -> AutoShortsBlock.NOT_CHARGING
                !conditions.charging && conditions.batteryPercent < rules.minBatteryPercent -> AutoShortsBlock.LOW_BATTERY
                conditions.freeBytes < rules.minFreeMb * MB -> AutoShortsBlock.LOW_STORAGE
                else -> null
            }
        if (block != null) return AutoShortsAllowance(0, block)

        val limits =
            listOf(
                Triple(rules.maxPerHour, queuedLastHour(log, nowMs), AutoShortsBlock.HOURLY_LIMIT),
                Triple(rules.maxPerDay, queuedLastDay(log, nowMs), AutoShortsBlock.DAILY_LIMIT),
                Triple(rules.maxOnDevice, onDevice, AutoShortsBlock.DEVICE_FULL),
            )
        var count = MAX_PER_RUN
        for ((limit, used, reason) in limits) {
            if (limit <= 0) continue
            if (used >= limit) return AutoShortsAllowance(0, reason)
            count = minOf(count, limit - used)
        }
        return AutoShortsAllowance(count)
    }

    fun manualPlan(
        settings: AutoShortsSettings,
        conditions: DeviceConditions,
    ): ManualPlan {
        val count = if (settings.manualCount <= 0) AUTO_COUNT else settings.manualCount.coerceAtMost(MAX_MANUAL)
        val height =
            if (settings.manualHeight > 0) {
                settings.manualHeight
            } else if (conditions.metered) {
                AutoShortsSettings.DATA_SAVER_HEIGHT
            } else {
                AUTO_HEIGHT
            }
        val mobileAllowed =
            when (settings.manualNetwork) {
                AutoShortsNetwork.AUTO -> settings.effective().allowMobileData
                AutoShortsNetwork.WIFI -> false
                AutoShortsNetwork.ANY -> true
            }
        val block =
            when {
                conditions.metered && !mobileAllowed -> AutoShortsBlock.MOBILE_DATA
                conditions.freeBytes < settings.effective().minFreeMb * MB -> AutoShortsBlock.LOW_STORAGE
                else -> null
            }
        return ManualPlan(if (block == null) count else 0, height, block)
    }

    /** A rough size for [count] Shorts at [height] (0 is Auto); real files vary with length and codec. */
    fun estimatedBytes(
        count: Int,
        height: Int,
    ): Long {
        val perShort =
            when (if (height == 0) AUTO_HEIGHT else height) {
                in 0..144 -> 3 * MB / 2
                in 145..240 -> 5 * MB / 2
                in 241..360 -> 4 * MB
                in 361..480 -> 7 * MB
                in 481..720 -> 12 * MB
                else -> 22 * MB
            }
        return perShort * if (count <= 0) AUTO_COUNT else count.coerceAtMost(MAX_MANUAL)
    }

    /** True when [keywords] is blank or any of them appears in one of [texts]. */
    fun matchesKeywords(
        keywords: String,
        vararg texts: String,
    ): Boolean {
        val wanted = keywords.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        return wanted.isEmpty() || wanted.any { word -> texts.any { it.contains(word, ignoreCase = true) } }
    }

    /**
     * The downloads cleanup may delete: ones the auto downloader queued, watched to the end at least
     * [AutoShortsSettings.cleanupAfterDays] ago, and not kept by the viewer.
     */
    fun cleanupCandidates(
        settings: AutoShortsSettings,
        log: List<AutoShortsEntry>,
        watchedAt: Map<String, Long>,
        kept: Set<String>,
        nowMs: Long,
    ): List<String> {
        val rules = settings.effective()
        if (rules.mode == AutoShortsMode.MANUAL || !rules.cleanupEnabled) return emptyList()
        return log
            .map { it.videoId }
            .distinct()
            .filter { id ->
                val watched = watchedAt[id] ?: return@filter false
                id !in kept && nowMs - watched >= rules.cleanupAfterDays * DAY_MS
            }
    }
}
