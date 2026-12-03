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
        if (trigger.mode == "once") {
            return trigger.at > from && trigger.at <= to
        }
        val minuteOfDay = parseMinute(trigger.time) ?: return false
        val calendar = Calendar.getInstance().apply { timeInMillis = to }
        for (offset in -1..0) {
            val target = targetAt(calendar, offset, minuteOfDay)
            if (target > from && target <= to) return true
        }
        return false
    }

    private fun targetAt(base: Calendar, dayOffset: Int, minuteOfDay: Int): Long {
        val calendar = base.clone() as Calendar
        calendar.add(Calendar.DAY_OF_YEAR, dayOffset)
        calendar.set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
        calendar.set(Calendar.MINUTE, minuteOfDay % 60)
        calendar.set(Calendar.SECOND, 0)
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
        if (condition.mode == "once") {
            val end = condition.onceAt + condition.onceDurationMinutes.coerceAtLeast(1) * 60_000L
            return now in condition.onceAt until end
        }

        val start = parseMinute(condition.start) ?: return false
        val end = parseMinute(condition.end) ?: return false

        val calendar = Calendar.getInstance().apply { timeInMillis = now }
        val nowMinute = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)

        // dayOffset 用于跨零点区间：00:30 落在 22:00–06:00 区间时，归属前一天
        val dayOffset = when {
            end >= start -> if (nowMinute in start..end) 0 else return false
            nowMinute >= start -> 0
            nowMinute <= end -> -1
            else -> return false
        }
        if (condition.days.isEmpty()) return true

        val dayCalendar = (calendar.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, dayOffset) }
        val rawDay = dayCalendar.get(Calendar.DAY_OF_WEEK)
        val mappedDay = if (rawDay == Calendar.SUNDAY) 7 else rawDay - 1
        return mappedDay in condition.days
    }

    internal fun parseMinute(value: String): Int? {
        val parts = value.trim().split(":")
        if (parts.size != 2) return null
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = parts[1].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour * 60 + minute
    }
}
