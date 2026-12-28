package io.github.aedev.flow.data.video.autoshorts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoShortsPolicyTest {
    private val now = 1_000_000_000L
    private val day = 24 * 3_600_000L
    private val good = DeviceConditions(metered = false, charging = false, batteryPercent = 80, freeBytes = 8L shl 30)
    private val custom = AutoShortsSettings(mode = AutoShortsMode.CUSTOM)

    private fun allow(
        settings: AutoShortsSettings = custom,
        conditions: DeviceConditions = good,
        log: List<AutoShortsEntry> = emptyList(),
        onDevice: Int = 0,
        hour: Int = 12,
    ) = AutoShortsPolicy.allowance(settings, conditions, log, onDevice, now, hour)

    @Test
    fun manualNeverDownloads() {
        assertEquals(AutoShortsBlock.MANUAL, allow(AutoShortsSettings()).block)
    }

    @Test
    fun autoIgnoresCustomRules() {
        val settings = AutoShortsSettings(mode = AutoShortsMode.AUTO, allowMobileData = true)
        assertEquals(AutoShortsBlock.MOBILE_DATA, allow(settings, good.copy(metered = true)).block)
    }

    @Test
    fun windowWrapsMidnight() {
        assertTrue(AutoShortsPolicy.inWindow(23, 22, 6))
        assertTrue(AutoShortsPolicy.inWindow(5, 22, 6))
        assertEquals(AutoShortsBlock.OUTSIDE_WINDOW, allow(custom.copy(windowEnabled = true)).block)
    }

    @Test
    fun deviceRulesBlock() {
        assertEquals(AutoShortsBlock.LOW_BATTERY, allow(conditions = good.copy(batteryPercent = 10)).block)
        assertNull(allow(conditions = good.copy(batteryPercent = 10, charging = true)).block)
        assertEquals(AutoShortsBlock.LOW_STORAGE, allow(conditions = good.copy(freeBytes = 1024)).block)
        assertEquals(AutoShortsBlock.NOT_CHARGING, allow(custom.copy(chargingOnly = true)).block)
    }

    @Test
    fun limitsCapTheRun() {
        val log = List(3) { AutoShortsEntry("v$it", now - 1000) }
        assertEquals(2, allow(log = log).count)
        assertEquals(AutoShortsBlock.HOURLY_LIMIT, allow(custom.copy(maxPerHour = 3), log = log).block)
        assertEquals(AutoShortsBlock.DEVICE_FULL, allow(onDevice = 50).block)
        val unlimited = custom.copy(maxPerHour = 0, maxPerDay = 0, maxOnDevice = 0)
        assertEquals(AutoShortsPolicy.MAX_PER_RUN, allow(unlimited, log = log, onDevice = 999).count)
    }

    @Test
    fun keywordsFilter() {
        assertTrue(AutoShortsPolicy.matchesKeywords("", "anything"))
        assertTrue(AutoShortsPolicy.matchesKeywords("chess, minecraft", "MINECRAFT build"))
        assertEquals(false, AutoShortsPolicy.matchesKeywords("chess", "cooking"))
    }

    @Test
    fun cleanupSparesKeptUnwatchedAndRecent() {
        val settings = custom.copy(cleanupEnabled = true)
        val log = listOf("old", "fav", "new", "unwatched").map { AutoShortsEntry(it, 0) }
        val watched = mapOf("old" to now - 4 * day, "fav" to now - 4 * day, "new" to now)
        assertEquals(listOf("old"), AutoShortsPolicy.cleanupCandidates(settings, log, watched, setOf("fav"), now))
        assertTrue(AutoShortsPolicy.cleanupCandidates(custom, log, watched, emptySet(), now).isEmpty())
    }

    @Test
    fun sizeEstimateGrowsWithCountAndQuality() {
        val mb = 1024L * 1024L
        assertEquals(70 * mb, AutoShortsPolicy.estimatedBytes(0, 0))
        assertEquals(3_500 * mb, AutoShortsPolicy.estimatedBytes(500, 480))
        assertTrue(AutoShortsPolicy.estimatedBytes(500, 720) > AutoShortsPolicy.estimatedBytes(500, 480))
    }

    @Test
    fun manualPlanFollowsTheViewersChoices() {
        val auto = AutoShortsPolicy.manualPlan(AutoShortsSettings(), good)
        assertEquals(AutoShortsPolicy.AUTO_COUNT, auto.count)
        assertEquals(480, auto.height)
        val mobile = good.copy(metered = true)
        assertEquals(AutoShortsBlock.MOBILE_DATA, AutoShortsPolicy.manualPlan(AutoShortsSettings(), mobile).block)
        val chosen = AutoShortsSettings(manualCount = 30, manualHeight = 720, manualNetwork = AutoShortsNetwork.ANY)
        assertEquals(ManualPlan(30, 720), AutoShortsPolicy.manualPlan(chosen, mobile))
        assertEquals(500, AutoShortsPolicy.manualPlan(AutoShortsSettings(manualCount = 500), good).count)
    }
}
