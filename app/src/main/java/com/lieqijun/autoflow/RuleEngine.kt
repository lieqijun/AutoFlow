package com.lieqijun.autoflow

import java.util.Calendar

object TriggerDetector {
    fun detect(previous: DeviceState?, current: DeviceState): List<Trigger> {
        if (previous == null) return emptyList()
        val events = mutableListOf<Trigger>()
        if (current.wifiConnected && !previous.wifiConnected) events.add(Trigger.WifiConnected)
        if (!current.wifiConnected && previous.wifiConnected) events.add(Trigger.WifiDisconnected)
        if (current.dataEnabled && !previous.dataEnabled) events.add(Trigger.DataConnected)
        if (!current.dataEnabled && previous.dataEnabled) events.add(Trigger.DataDisconnected)
        if (current.ssid.isNotBlank() && current.ssid != previous.ssid) {
            events.add(Trigger.SsidConnected(current.ssid))
        }
        return events
    }
}

object RuleEngine {

    /** 规则是否在本次评估中"有资格"运行（重复方式：每天/星期/单次） */
    fun scheduleActive(schedule: Schedule, now: Long): Boolean = when {
        // 单次：到点后生效，执行一次即由服务自动停用，不会每天重复
        schedule.isOnce -> schedule.onceAt > 0L && now >= schedule.onceAt
        schedule.days.isEmpty() -> true
        else -> weekdayOf(now) in schedule.days
    }

    fun shouldEvaluate(
        rule: Rule,
        events: List<Trigger>,
        previous: DeviceState?,
        current: DeviceState
    ): Boolean {
        if (rule.triggers.isEmpty()) return true
        return rule.triggers.any { trigger ->
            when (trigger) {
                is Trigger.TimeAt -> timeAtCrossed(trigger, previous, current)
                else -> events.any { it == trigger }
            }
        }
    }

    private fun timeAtCrossed(
        trigger: Trigger.TimeAt,
        previous: DeviceState?,
        current: DeviceState
    ): Boolean {
        val from = previous?.now ?: return false
        val to = current.now
        if (from >= to) return false
        val secondOfDay = parseSecondOfDay(trigger.time) ?: return false
        val calendar = Calendar.getInstance().apply { timeInMillis = to }
        for (offset in -1..0) {
            val target = targetAt(calendar, offset, secondOfDay)
            if (target > from && target <= to) return true
        }
        return false
    }

    private fun targetAt(base: Calendar, dayOffset: Int, secondOfDay: Int): Long {
        val calendar = base.clone() as Calendar
        calendar.add(Calendar.DAY_OF_YEAR, dayOffset)
        calendar.set(Calendar.HOUR_OF_DAY, secondOfDay / 3600)
        calendar.set(Calendar.MINUTE, secondOfDay % 3600 / 60)
        calendar.set(Calendar.SECOND, secondOfDay % 60)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar.timeInMillis
    }

    fun conditionsSatisfied(rule: Rule, state: DeviceState): Boolean =
        rule.conditions.all { satisfied(it, state) }

    fun satisfied(condition: Condition, state: DeviceState): Boolean = when (condition) {
        is Condition.WifiState ->
            if (condition.expected == "connected") state.wifiConnected else !state.wifiConnected

        is Condition.Ssid ->
            if (condition.mode == "is_not") state.ssid != condition.ssid else state.ssid == condition.ssid

        is Condition.DataState ->
            if (condition.expected == "on") state.dataEnabled else !state.dataEnabled

        is Condition.Time -> timeSatisfied(condition, state.now)
    }

    private fun timeSatisfied(condition: Condition.Time, now: Long): Boolean {
        val start = parseSecondOfDay(condition.start) ?: return false
        val end = parseSecondOfDay(condition.end) ?: return false
        val current = secondOfDay(now)
        return if (end >= start) {
            current in start..end
        } else {
            // 跨零点区间，例如 22:00:00–06:00:00
            current >= start || current <= end
        }
    }

    /**
     * 下一次需要"到点触发"的时间戳：取所有启用的定时触发与单次规则里最近的一个。
     * 没有定时类规则时返回 null，服务会取消闹钟，只靠系统事件与兜底轮询。
     */
    fun nextFireAt(rules: List<Rule>, after: Long): Long? {
        var best: Long? = null
        fun consider(candidate: Long?) {
            if (candidate == null) return
            val current = best
            if (current == null || candidate < current) best = candidate
        }

        for (rule in rules) {
            if (!rule.enabled) continue
            if (rule.schedule.isOnce) {
                if (rule.schedule.onceAt > after) consider(rule.schedule.onceAt)
                continue
            }
            for (trigger in rule.triggers) {
                if (trigger !is Trigger.TimeAt) continue
                val secondOfDay = parseSecondOfDay(trigger.time) ?: continue
                consider(nextDailyTime(rule.schedule, secondOfDay, after))
            }
        }
        return best
    }

    private fun nextDailyTime(schedule: Schedule, secondOfDay: Int, after: Long): Long? {
        val base = Calendar.getInstance().apply { timeInMillis = after }
        base.set(Calendar.HOUR_OF_DAY, secondOfDay / 3600)
        base.set(Calendar.MINUTE, secondOfDay % 3600 / 60)
        base.set(Calendar.SECOND, secondOfDay % 60)
        base.set(Calendar.MILLISECOND, 0)
        if (base.timeInMillis <= after) base.add(Calendar.DAY_OF_YEAR, 1)

        repeat(8) {
            if (schedule.days.isEmpty() || weekdayOf(base.timeInMillis) in schedule.days) {
                return base.timeInMillis
            }
            base.add(Calendar.DAY_OF_YEAR, 1)
        }
        return null
    }

    /** 1 = 周一 … 7 = 周日 */
    fun weekdayOf(timestamp: Long): Int {
        val raw = Calendar.getInstance().apply { timeInMillis = timestamp }.get(Calendar.DAY_OF_WEEK)
        return if (raw == Calendar.SUNDAY) 7 else raw - 1
    }

    private fun secondOfDay(timestamp: Long): Int {
        val calendar = Calendar.getInstance().apply { timeInMillis = timestamp }
        return calendar.get(Calendar.HOUR_OF_DAY) * 3600 +
            calendar.get(Calendar.MINUTE) * 60 +
            calendar.get(Calendar.SECOND)
    }

    /** 解析 HH:mm 或 HH:mm:ss，返回当天第几秒 */
    fun parseSecondOfDay(value: String): Int? {
        val parts = value.trim().split(":")
        if (parts.size !in 2..3) return null
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = parts[1].toIntOrNull() ?: return null
        val second = if (parts.size == 3) parts[2].toIntOrNull() ?: return null else 0
        if (hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null
        return hour * 3600 + minute * 60 + second
    }
}
