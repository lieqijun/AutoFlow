package com.lieqijun.autoflow

import java.util.UUID

sealed class Trigger {
    object WifiConnected : Trigger()
    object WifiDisconnected : Trigger()
    object DataConnected : Trigger()
    object DataDisconnected : Trigger()
    data class SsidConnected(val ssid: String) : Trigger()

    data class TimeAt(
        val mode: String = "daily",
        val time: String = "08:00",
        val at: Long = 0L
    ) : Trigger()

    fun summary(): String = when (this) {
        is WifiConnected -> "Wi-Fi 已连接"
        is WifiDisconnected -> "Wi-Fi 已断开"
        is DataConnected -> "移动数据已连接"
        is DataDisconnected -> "移动数据已断开"
        is SsidConnected -> "连接到 SSID：$ssid"
        is TimeAt -> if (mode == "once") {
            "单次 " + android.text.format.DateFormat.format("yyyy-MM-dd HH:mm", at)
        } else {
            "每天 $time"
        }
    }
}

sealed class Condition {
    data class WifiState(val expected: String = "disconnected") : Condition()

    data class Ssid(val ssid: String, val mode: String = "is") : Condition()

    data class DataState(val expected: String = "on") : Condition()

    data class Time(
        val mode: String = "daily",
        val start: String = "07:00",
        val end: String = "20:00",
        val days: List<Int> = emptyList(),
        val onceAt: Long = 0L,
        val onceDurationMinutes: Int = 10
    ) : Condition()
}

sealed class Action {
    data class Wifi(val enable: Boolean) : Action()

    data class Data(val enable: Boolean) : Action()

    data class LaunchApp(val packageName: String) : Action()

    data class Shell(val command: String, val useRoot: Boolean = true) : Action()
}

data class Rule(
    val id: String = UUID.randomUUID().toString(),
    var name: String = "新规则",
    var enabled: Boolean = true,
    val triggers: MutableList<Trigger> = mutableListOf(),
    val conditions: MutableList<Condition> = mutableListOf(),
    val actions: MutableList<Action> = mutableListOf()
)

data class LogEntry(
    val time: Long = System.currentTimeMillis(),
    val ruleName: String = "",
    val message: String = "",
    val success: Boolean = true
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
    is Condition.Time -> if (mode == "once") {
        "单次 " + android.text.format.DateFormat.format("yyyy-MM-dd HH:mm", onceAt)
    } else {
        val dayText = if (days.isEmpty()) "每天" else days.sorted().joinToString("/") { "一二三四五六日"[it - 1].toString() }
        "$dayText $start–$end"
    }
}

fun Action.summary(): String = when (this) {
    is Action.Wifi -> if (enable) "开启 Wi-Fi" else "关闭 Wi-Fi"
    is Action.Data -> if (enable) "打开移动数据" else "关闭移动数据"
    is Action.LaunchApp -> "打开应用：$packageName"
    is Action.Shell -> "Shell：${command.take(40)}${if (command.length > 40) "…" else ""}"
}

/** 列表页的一句话摘要：当 … → 就 … */
fun Rule.brief(): String {
    val whenText = triggers.joinToString(" / ") { it.summary() }.ifBlank { "每次检查" }
    val thenText = actions.joinToString(" / ") { it.summary() }.ifBlank { "无动作" }
    val condText = if (conditions.isNotEmpty()) "，条件 ${conditions.size} 个" else ""
    return "当 $whenText$condText → 就 $thenText"
}
