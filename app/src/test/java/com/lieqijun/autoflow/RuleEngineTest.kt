package com.lieqijun.autoflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class RuleEngineTest {

    private fun state(
        wifiConnected: Boolean = false,
        dataEnabled: Boolean = false,
        ssid: String = "",
        now: Long = System.currentTimeMillis()
    ) = DeviceState(
        wifiEnabled = wifiConnected,
        wifiConnected = wifiConnected,
        ssid = ssid,
        dataEnabled = dataEnabled,
        now = now
    )

    private fun at(hour: Int, minute: Int): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun ruleWith(vararg conditions: Condition) = Rule(
        name = "test",
        triggers = mutableListOf(),
        conditions = conditions.toMutableList(),
        actions = mutableListOf()
    )

    @Test
    fun `daily window includes boundaries`() {
        val condition = Condition.Time(mode = "daily", start = "07:00", end = "20:00")
        assertTrue(RuleEngine.satisfied(condition, state(now = at(7, 0))))
        assertTrue(RuleEngine.satisfied(condition, state(now = at(12, 30))))
        assertTrue(RuleEngine.satisfied(condition, state(now = at(20, 0))))
        assertFalse(RuleEngine.satisfied(condition, state(now = at(20, 1))))
        assertFalse(RuleEngine.satisfied(condition, state(now = at(6, 59))))
    }

    @Test
    fun `window crossing midnight`() {
        val condition = Condition.Time(mode = "daily", start = "22:00", end = "06:00")
        assertTrue(RuleEngine.satisfied(condition, state(now = at(23, 0))))
        assertTrue(RuleEngine.satisfied(condition, state(now = at(0, 30))))
        assertTrue(RuleEngine.satisfied(condition, state(now = at(6, 0))))
        assertFalse(RuleEngine.satisfied(condition, state(now = at(12, 0))))
    }

    @Test
    fun `cross midnight window attributes to previous day`() {
        val now = at(1, 0)
        val condition = Condition.Time(mode = "daily", start = "22:00", end = "06:00")

        val today = weekdayOf(now, 0)
        val yesterday = weekdayOf(now, -1)

        assertTrue(
            RuleEngine.satisfied(condition.copy(days = listOf(yesterday)), state(now = now))
        )
        assertFalse(
            RuleEngine.satisfied(condition.copy(days = listOf(today)), state(now = now))
        )
    }

    @Test
    fun `once condition valid for configured duration`() {
        val base = at(10, 0)
        val condition = Condition.Time(
            mode = "once",
            onceAt = base,
            onceDurationMinutes = 10
        )
        assertTrue(RuleEngine.satisfied(condition, state(now = base)))
        assertTrue(RuleEngine.satisfied(condition, state(now = base + 9 * 60_000L)))
        assertFalse(RuleEngine.satisfied(condition, state(now = base - 1)))
        assertFalse(RuleEngine.satisfied(condition, state(now = base + 11 * 60_000L)))
    }

    @Test
    fun `state conditions match device state`() {
        assertTrue(RuleEngine.satisfied(Condition.WifiState("connected"), state(wifiConnected = true)))
        assertFalse(RuleEngine.satisfied(Condition.WifiState("connected"), state(wifiConnected = false)))
        assertTrue(RuleEngine.satisfied(Condition.DataState("off"), state(dataEnabled = false)))

        assertTrue(RuleEngine.satisfied(Condition.Ssid("Home", "is"), state(ssid = "Home")))
        assertFalse(RuleEngine.satisfied(Condition.Ssid("Home", "is"), state(ssid = "Office")))
        assertTrue(RuleEngine.satisfied(Condition.Ssid("Home", "is_not"), state(ssid = "Office")))
    }

    @Test
    fun `all conditions must hold`() {
        val rule = ruleWith(
            Condition.WifiState("disconnected"),
            Condition.Time(mode = "daily", start = "07:00", end = "20:00")
        )
        assertFalse(RuleEngine.conditionsSatisfied(rule, state(wifiConnected = true, now = at(12, 0))))
        assertTrue(RuleEngine.conditionsSatisfied(rule, state(wifiConnected = false, now = at(12, 0))))
    }

    @Test
    fun `detector reports transitions only`() {
        val before = state(wifiConnected = true, dataEnabled = false, ssid = "Home", now = 1000)
        val after = state(wifiConnected = false, dataEnabled = true, ssid = "", now = 2000)
        val events = TriggerDetector.detect(before, after)

        assertTrue(events.contains(Trigger.WifiDisconnected))
        assertTrue(events.contains(Trigger.DataConnected))
        assertFalse(events.contains(Trigger.WifiConnected))
        assertFalse(events.contains(Trigger.DataDisconnected))
    }

    @Test
    fun `detector ignores first sample`() {
        assertEquals(0, TriggerDetector.detect(null, state(wifiConnected = true)).size)
    }

    @Test
    fun `detector fires ssid change`() {
        val events = TriggerDetector.detect(
            state(ssid = "Home", now = 1000),
            state(ssid = "Office", now = 2000)
        )
        assertEquals(listOf(Trigger.SsidConnected("Office")), events)
    }

    @Test
    fun `parse minute handles valid and invalid input`() {
        assertEquals(0, RuleEngine.parseMinute("00:00"))
        assertEquals(23 * 60 + 59, RuleEngine.parseMinute("23:59"))
        assertEquals(null, RuleEngine.parseMinute("24:00"))
        assertEquals(null, RuleEngine.parseMinute("12:60"))
        assertEquals(null, RuleEngine.parseMinute("abc"))
        assertEquals(null, RuleEngine.parseMinute("12"))
    }

    @Test
    fun `time trigger fires when crossing target inside window`() {
        val trigger = Trigger.TimeAt(mode = "daily", time = "08:00")
        val previous = state(now = at(7, 59))
        val current = state(now = at(8, 0))
        val rule = Rule(
            name = "t",
            triggers = mutableListOf(trigger),
            conditions = mutableListOf(),
            actions = mutableListOf()
        )
        assertTrue(RuleEngine.shouldEvaluate(rule, emptyList(), previous, current))
        assertFalse(RuleEngine.shouldEvaluate(rule, emptyList(), current, current))
    }

    private fun weekdayOf(timestamp: Long, dayOffset: Int): Int {
        val calendar = Calendar.getInstance().apply {
            timeInMillis = timestamp
            add(Calendar.DAY_OF_YEAR, dayOffset)
        }
        val raw = calendar.get(Calendar.DAY_OF_WEEK)
        return if (raw == Calendar.SUNDAY) 7 else raw - 1
    }
}
