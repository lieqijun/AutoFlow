package com.lieqijun.autoflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    private fun at(hour: Int, minute: Int, second: Int = 0): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, second)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun ruleWith(vararg conditions: Condition) = Rule(
        name = "test",
        triggers = mutableListOf(),
        conditions = conditions.toMutableList(),
        actions = mutableListOf()
    )

    /* ---------------------------- 时间段条件 ---------------------------- */

    @Test
    fun `daily window includes boundaries`() {
        val condition = Condition.Time("07:00:00", "20:00:00")
        assertTrue(RuleEngine.satisfied(condition, state(now = at(7, 0))))
        assertTrue(RuleEngine.satisfied(condition, state(now = at(12, 30))))
        assertTrue(RuleEngine.satisfied(condition, state(now = at(20, 0))))
        assertFalse(RuleEngine.satisfied(condition, state(now = at(20, 1))))
        assertFalse(RuleEngine.satisfied(condition, state(now = at(6, 59))))
    }

    @Test
    fun `window supports second precision`() {
        val condition = Condition.Time("07:00:00", "07:00:30")
        assertTrue(RuleEngine.satisfied(condition, state(now = at(7, 0, 15))))
        assertFalse(RuleEngine.satisfied(condition, state(now = at(7, 0, 31))))
    }

    @Test
    fun `window crossing midnight`() {
        val condition = Condition.Time("22:00:00", "06:00:00")
        assertTrue(RuleEngine.satisfied(condition, state(now = at(23, 0))))
        assertTrue(RuleEngine.satisfied(condition, state(now = at(0, 30))))
        assertTrue(RuleEngine.satisfied(condition, state(now = at(6, 0))))
        assertFalse(RuleEngine.satisfied(condition, state(now = at(12, 0))))
    }

    /* ---------------------------- 重复方式 ------------------------------ */

    @Test
    fun `daily schedule is always active`() {
        assertTrue(RuleEngine.scheduleActive(Schedule(), at(3, 0)))
    }

    @Test
    fun `weekly schedule only on selected days`() {
        val now = at(9, 0)
        val today = RuleEngine.weekdayOf(now)
        val tomorrow = if (today == 7) 1 else today + 1

        assertTrue(RuleEngine.scheduleActive(Schedule(days = listOf(today)), now))
        assertFalse(RuleEngine.scheduleActive(Schedule(days = listOf(tomorrow)), now))
    }

    @Test
    fun `once schedule is active regardless of time`() {
        val schedule = Schedule(mode = "once")
        // 单次不绑定时间：第一次命中的触发就执行，执行后由服务停用
        assertTrue(RuleEngine.scheduleActive(schedule, at(0, 0)))
        assertTrue(RuleEngine.scheduleActive(schedule, at(23, 59)))
    }

    /* ---------------------------- 条件求值 ------------------------------ */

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
            Condition.Time("07:00:00", "20:00:00")
        )
        assertFalse(RuleEngine.conditionsSatisfied(rule, state(wifiConnected = true, now = at(12, 0))))
        assertTrue(RuleEngine.conditionsSatisfied(rule, state(wifiConnected = false, now = at(12, 0))))
    }

    /* ---------------------------- 触发检测 ------------------------------ */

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
    fun `time trigger fires when crossing target`() {
        val rule = Rule(
            name = "t",
            triggers = mutableListOf(Trigger.TimeAt("08:00:00")),
            actions = mutableListOf()
        )
        val previous = state(now = at(7, 59, 50))
        val current = state(now = at(8, 0, 2))
        assertTrue(RuleEngine.shouldEvaluate(rule, emptyList(), previous, current))
        assertFalse(RuleEngine.shouldEvaluate(rule, emptyList(), current, current))
    }

    @Test
    fun `time trigger supports seconds`() {
        val rule = Rule(
            name = "t",
            triggers = mutableListOf(Trigger.TimeAt("08:00:05")),
            actions = mutableListOf()
        )
        assertTrue(
            RuleEngine.shouldEvaluate(
                rule, emptyList(),
                state(now = at(8, 0, 2)), state(now = at(8, 0, 7))
            )
        )
        assertFalse(
            RuleEngine.shouldEvaluate(
                rule, emptyList(),
                state(now = at(8, 0, 5)), state(now = at(8, 0, 9))
            )
        )
    }

    /* ---------------------------- 定时闹钟 ------------------------------ */

    @Test
    fun `next fire time picks the nearest daily target`() {
        val rule = Rule(
            name = "t",
            triggers = mutableListOf(Trigger.TimeAt("08:00:00")),
            actions = mutableListOf()
        )
        val before = at(7, 0)
        val expected = at(8, 0)
        assertEquals(expected, RuleEngine.nextFireAt(listOf(rule), before))

        val after = at(9, 0)
        val nextDay = RuleEngine.nextFireAt(listOf(rule), after)
        assertNotNull(nextDay)
        assertTrue(nextDay!! > after)
        assertEquals(8, Calendar.getInstance().apply { timeInMillis = nextDay }.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun `next fire time respects selected weekdays`() {
        val now = at(9, 0)
        val tomorrow = if (RuleEngine.weekdayOf(now) == 7) 1 else RuleEngine.weekdayOf(now) + 1
        val rule = Rule(
            name = "t",
            schedule = Schedule(days = listOf(tomorrow)),
            triggers = mutableListOf(Trigger.TimeAt("08:00:00")),
            actions = mutableListOf()
        )
        val next = RuleEngine.nextFireAt(listOf(rule), now)
        assertNotNull(next)
        assertEquals(tomorrow, RuleEngine.weekdayOf(next!!))
    }

    @Test
    fun `next fire time skips rules without time triggers`() {
        // 单次但仍然带定时触发：需要照常排闹钟
        val onceRule = Rule(
            name = "once",
            schedule = Schedule(mode = "once"),
            triggers = mutableListOf(Trigger.TimeAt("08:00:00")),
            actions = mutableListOf()
        )
        val next = RuleEngine.nextFireAt(listOf(onceRule), at(12, 0))
        assertNotNull(next)
        assertEquals(8, Calendar.getInstance().apply { timeInMillis = next!! }.get(Calendar.HOUR_OF_DAY))

        // 纯事件触发、完全没有触发器的规则都不需要闹钟
        val eventRule = Rule(name = "e", triggers = mutableListOf(Trigger.WifiDisconnected))
        assertNull(RuleEngine.nextFireAt(listOf(eventRule), at(12, 0)))
        val emptyRule = Rule(name = "empty")
        assertNull(RuleEngine.nextFireAt(listOf(emptyRule), at(12, 0)))
    }

    /* ---------------------------- 时间解析 ------------------------------ */

    @Test
    fun `parse second of day handles valid and invalid input`() {
        assertEquals(0, RuleEngine.parseSecondOfDay("00:00"))
        assertEquals(8 * 3600, RuleEngine.parseSecondOfDay("08:00:00"))
        assertEquals(23 * 3600 + 59 * 60 + 59, RuleEngine.parseSecondOfDay("23:59:59"))
        assertEquals(null, RuleEngine.parseSecondOfDay("24:00"))
        assertEquals(null, RuleEngine.parseSecondOfDay("12:60"))
        assertEquals(null, RuleEngine.parseSecondOfDay("12:00:60"))
        assertEquals(null, RuleEngine.parseSecondOfDay("abc"))
        assertEquals(null, RuleEngine.parseSecondOfDay("12"))
    }
}
