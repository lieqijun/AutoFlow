package com.lieqijun.autoflow

import java.util.UUID

/**
 * 规则的重复方式，对整条规则生效（而不是挂在某个触发/条件上）。
 *
 * - mode = "daily"：每天，或只在你勾选的星期生效（days 为空表示每天）
 * - mode = "once" ：不限定时间，任意触发命中后执行一次，随后规则自动停用
 */
data class Schedule(
    val mode: String = "daily",
    val days: List<Int> = emptyList()
) {
    val isOnce: Boolean get() = mode == "once"

    fun summary(): String = when {
        isOnce -> "单次"
        days.isEmpty() -> "每天"
        else -> days.sorted().joinToString("、") { "周" + DAY_NAMES[it - 1] }
    }

    companion object {
        private const val DAY_NAMES = "一二三四五六日"
    }
}

sealed class Trigger {
    object WifiConnected : Trigger()
    object WifiDisconnected : Trigger()
    object DataConnected : Trigger()
    object DataDisconnected : Trigger()
    data class SsidConnected(val ssid: String) : Trigger()

    /** 每天到这个时间点触发，time 形如 08:00:00 */
    data class TimeAt(val time: String = "08:00:00") : Trigger()

    fun summary(): String = when (this) {
        is WifiConnected -> "Wi-Fi 已连接"
        is WifiDisconnected -> "Wi-Fi 已断开"
        is DataConnected -> "移动数据已连接"
        is DataDisconnected -> "移动数据已断开"
        is SsidConnected -> "连接到 SSID：$ssid"
        is TimeAt -> "定时 $time"
    }
}

sealed class Condition {
    data class WifiState(val expected: String = "disconnected") : Condition()

    data class Ssid(val ssid: String, val mode: String = "is") : Condition()

    data class DataState(val expected: String = "on") : Condition()

    /** 时间段条件，起止形如 07:00:00；重复星期由规则级 Schedule 决定 */
    data class Time(val start: String = "07:00:00", val end: String = "20:00:00") : Condition()
}

sealed class Action {
    data class Wifi(val enable: Boolean) : Action()

    data class Data(val enable: Boolean) : Action()

    /** 应用开关：enable = true 打开应用，false 关闭（强制停止）应用 */
    data class App(val packageName: String = "", val enable: Boolean = true) : Action()

    /** 延时，用于动作之间的间隔，最长 59 分 59 秒 */
    data class Delay(val seconds: Int = 3) : Action()

    data class Shell(val command: String, val useRoot: Boolean = true) : Action()
}

data class Rule(
    val id: String = UUID.randomUUID().toString(),
    var name: String = "",
    var enabled: Boolean = true,
    var schedule: Schedule = Schedule(),
    val triggers: MutableList<Trigger> = mutableListOf(),
    val conditions: MutableList<Condition> = mutableListOf(),
    val actions: MutableList<Action> = mutableListOf()
)

data class DeviceState(
    val wifiEnabled: Boolean,
    val wifiConnected: Boolean,
    val ssid: String,
    val dataEnabled: Boolean,
    val now: Long
)

fun Condition.summary(): String = when (this) {
    is Condition.WifiState -> if (expected == "connected") "Wi-Fi 已连接" else "Wi-Fi 已断开"
    is Condition.Ssid -> (if (mode == "is_not") "SSID 不是 " else "SSID 为 ") + ssid
    is Condition.DataState -> if (expected == "on") "移动数据已开启" else "移动数据已关闭"
    is Condition.Time -> "$start–$end"
}

fun Action.summary(): String = when (this) {
    is Action.Wifi -> if (enable) "开启 Wi-Fi" else "关闭 Wi-Fi"
    is Action.Data -> if (enable) "打开移动数据" else "关闭移动数据"
    is Action.App -> {
        val name = packageName.ifBlank { "（未选择）" }
        if (enable) "打开应用：$name" else "关闭应用：$name"
    }
    is Action.Delay -> "延时 " + delayText(seconds)
    is Action.Shell -> "Shell：${command.take(40)}${if (command.length > 40) "…" else ""}"
}

/** 把总秒数写成「1 分 05 秒」这种形式 */
fun delayText(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val minutes = safe / 60
    val seconds = safe % 60
    return when {
        minutes > 0 && seconds > 0 -> "$minutes 分 ${seconds.toString().padStart(2, '0')} 秒"
        minutes > 0 -> "$minutes 分"
        else -> "$seconds 秒"
    }
}

/** 列表页的一句话摘要：重复 · 当 … → 就 … */
fun Rule.brief(): String {
    val whenText = triggers.joinToString(" / ") { it.summary() }.ifBlank { "状态检查" }
    val thenText = actions.joinToString(" → ") { it.summary() }.ifBlank { "无动作" }
    val condText = if (conditions.isNotEmpty()) "，条件 ${conditions.size} 个" else ""
    return "${schedule.summary()} · 当 $whenText$condText → 就 $thenText"
}
