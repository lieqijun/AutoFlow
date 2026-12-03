package com.lieqijun.autoflow

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object Store {
    private const val PREF_NAME = "autoflow_prefs"
    private const val KEY_RULES = "rules_json"
    private const val KEY_MASTER = "master_enabled"
    private const val KEY_BATTERY_ASKED = "battery_asked"
    private const val KEY_EXACT_ASKED = "exact_alarm_asked"
    private const val KEY_BOOT_AUTO = "boot_auto_start"
    private const val KEY_KEEP_ALIVE = "keep_alive_notification"

    // 服务端协程与 UI 线程会并发写规则，统一加锁避免丢写
    private val ruleLock = Any()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun defaultRules(): MutableList<Rule> = mutableListOf(
        Rule(
            name = "Wi-Fi 断开自动开数据",
            enabled = true,
            triggers = mutableListOf(Trigger.WifiDisconnected),
            actions = mutableListOf(Action.Data(true))
        ),
        Rule(
            name = "Wi-Fi 连接自动关数据",
            enabled = true,
            triggers = mutableListOf(Trigger.WifiConnected),
            actions = mutableListOf(Action.Data(false))
        )
    )

    fun loadRules(ctx: Context): MutableList<Rule> {
        val raw = prefs(ctx).getString(KEY_RULES, null) ?: return defaultRules()
        return try {
            val arr = JSONArray(raw)
            val result = mutableListOf<Rule>()
            for (i in 0 until arr.length()) {
                result.add(parseRule(arr.getJSONObject(i)))
            }
            result
        } catch (e: Exception) {
            defaultRules()
        }
    }

    fun saveRules(ctx: Context, rules: List<Rule>) {
        synchronized(ruleLock) {
            val arr = JSONArray()
            rules.forEach { arr.put(writeRule(it)) }
            prefs(ctx).edit().putString(KEY_RULES, arr.toString()).apply()
        }
    }

    fun masterEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_MASTER, true)

    /** 旧版本会把每次执行的日志写进这里，现在不再记录，顺手清掉残留数据 */
    fun clearLegacyLogs(ctx: Context) {
        val p = prefs(ctx)
        if (p.contains("logs_json")) p.edit().remove("logs_json").apply()
    }

    fun setMasterEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_MASTER, enabled).apply()
    }

    fun batteryAsked(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_BATTERY_ASKED, false)

    fun markBatteryAsked(ctx: Context) {
        prefs(ctx).edit().putBoolean(KEY_BATTERY_ASKED, true).apply()
    }

    /** 精确闹钟授权提示只主动弹一次，之后交给设置页手动授权 */
    fun exactAlarmAsked(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_EXACT_ASKED, false)

    fun markExactAlarmAsked(ctx: Context) {
        prefs(ctx).edit().putBoolean(KEY_EXACT_ASKED, true).apply()
    }

    fun bootAutoStart(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_BOOT_AUTO, true)

    fun setBootAutoStart(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_BOOT_AUTO, enabled).apply()
    }

    fun keepAliveNotification(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_KEEP_ALIVE, true)

    fun setKeepAliveNotification(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_KEEP_ALIVE, enabled).apply()
    }

    fun exportRules(ctx: Context): String {
        val arr = JSONArray()
        loadRules(ctx).forEach { arr.put(writeRule(it)) }
        return arr.toString()
    }

    fun importRules(ctx: Context, json: String): Int {
        val arr = JSONArray(json)
        val result = mutableListOf<Rule>()
        for (i in 0 until arr.length()) result.add(parseRule(arr.getJSONObject(i)))
        saveRules(ctx, result)
        return result.size
    }

    private fun writeRule(rule: Rule): JSONObject = JSONObject().apply {
        put("id", rule.id)
        put("name", rule.name)
        put("enabled", rule.enabled)
        put("schedule", writeSchedule(rule.schedule))
        val triggers = JSONArray()
        rule.triggers.forEach { triggers.put(writeTrigger(it)) }
        put("triggers", triggers)
        val conditions = JSONArray()
        rule.conditions.forEach { conditions.put(writeCondition(it)) }
        put("conditions", conditions)
        val actions = JSONArray()
        rule.actions.forEach { actions.put(writeAction(it)) }
        put("actions", actions)
    }

    private fun writeSchedule(schedule: Schedule): JSONObject = JSONObject().apply {
        put("mode", schedule.mode)
        val days = JSONArray()
        schedule.days.forEach { days.put(it) }
        put("days", days)
    }

    private fun parseSchedule(o: JSONObject): Schedule {
        val daysArr = o.optJSONArray("days") ?: JSONArray()
        return Schedule(
            mode = o.optString("mode", "daily"),
            days = (0 until daysArr.length()).map { daysArr.optInt(it) }
        )
    }

    private fun parseRule(o: JSONObject): Rule {
        val rule = Rule(
            id = o.optString("id", java.util.UUID.randomUUID().toString()),
            name = o.optString("name", ""),
            enabled = o.optBoolean("enabled", true),
            schedule = o.optJSONObject("schedule")?.let { parseSchedule(it) } ?: Schedule()
        )
        val triggers = o.optJSONArray("triggers") ?: JSONArray()
        for (i in 0 until triggers.length()) {
            val item = triggers.getJSONObject(i)
            // 兼容旧版：单次定时以前存在触发里（带 onceAt），现在单次只表示"执行一次后停用"
            if (item.optString("type") == "time_at" && item.optString("mode") == "once") {
                rule.schedule = Schedule(mode = "once")
            }
            parseTrigger(item)?.let { rule.triggers.add(it) }
        }
        val conditions = o.optJSONArray("conditions") ?: JSONArray()
        for (i in 0 until conditions.length()) {
            val item = conditions.getJSONObject(i)
            // 兼容旧版：星期曾经放在时间段条件里，现在提到规则级
            if (item.optString("type") == "time" && o.optJSONObject("schedule") == null) {
                val daysArr = item.optJSONArray("days") ?: JSONArray()
                val days = (0 until daysArr.length()).map { daysArr.optInt(it) }
                if (days.isNotEmpty()) rule.schedule = rule.schedule.copy(days = days)
            }
            parseCondition(item)?.let { rule.conditions.add(it) }
        }
        val actions = o.optJSONArray("actions") ?: JSONArray()
        for (i in 0 until actions.length()) {
            parseAction(actions.getJSONObject(i))?.let { rule.actions.add(it) }
        }
        return rule
    }

    private fun writeTrigger(t: Trigger): JSONObject = JSONObject().apply {
        when (t) {
            is Trigger.WifiConnected -> put("type", "wifi_connected")
            is Trigger.WifiDisconnected -> put("type", "wifi_disconnected")
            is Trigger.DataConnected -> put("type", "data_connected")
            is Trigger.DataDisconnected -> put("type", "data_disconnected")
            is Trigger.SsidConnected -> {
                put("type", "ssid_connected")
                put("ssid", t.ssid)
            }
            is Trigger.TimeAt -> {
                put("type", "time_at")
                put("time", t.time)
            }
        }
    }

    private fun parseTrigger(o: JSONObject): Trigger? = when (o.optString("type")) {
        "wifi_connected" -> Trigger.WifiConnected
        "wifi_disconnected" -> Trigger.WifiDisconnected
        "data_connected" -> Trigger.DataConnected
        "data_disconnected" -> Trigger.DataDisconnected
        "ssid_connected" -> Trigger.SsidConnected(o.optString("ssid", ""))
        "time_at" -> Trigger.TimeAt(normalizeTime(o.optString("time", "08:00")))
        else -> null
    }

    /** 兼容旧数据里的 HH:mm，统一成 HH:mm:ss */
    private fun normalizeTime(value: String): String {
        val parts = value.trim().split(":")
        return when (parts.size) {
            2 -> "${parts[0].padStart(2, '0')}:${parts[1].padStart(2, '0')}:00"
            3 -> value.trim()
            else -> "08:00:00"
        }
    }

    private fun writeCondition(c: Condition): JSONObject = JSONObject().apply {
        when (c) {
            is Condition.WifiState -> {
                put("type", "wifi_state")
                put("expected", c.expected)
            }
            is Condition.Ssid -> {
                put("type", "ssid")
                put("ssid", c.ssid)
                put("mode", c.mode)
            }
            is Condition.DataState -> {
                put("type", "data_state")
                put("expected", c.expected)
            }
            is Condition.Time -> {
                put("type", "time")
                put("start", c.start)
                put("end", c.end)
            }
        }
    }

    private fun parseCondition(o: JSONObject): Condition? = when (o.optString("type")) {
        "wifi_state" -> Condition.WifiState(o.optString("expected", "disconnected"))
        "ssid" -> Condition.Ssid(o.optString("ssid", ""), o.optString("mode", "is"))
        "data_state" -> Condition.DataState(o.optString("expected", "on"))
        "time" -> Condition.Time(
            start = normalizeTime(o.optString("start", "07:00")),
            end = normalizeTime(o.optString("end", "20:00"))
        )
        else -> null
    }

    private fun writeAction(a: Action): JSONObject = JSONObject().apply {
        when (a) {
            is Action.Wifi -> {
                put("type", "wifi")
                put("enable", a.enable)
            }
            is Action.Data -> {
                put("type", "data")
                put("enable", a.enable)
            }
            is Action.App -> {
                put("type", "app")
                put("package", a.packageName)
                put("enable", a.enable)
            }
            is Action.Delay -> {
                put("type", "delay")
                put("seconds", a.seconds)
            }
            is Action.Shell -> {
                put("type", "shell")
                put("command", a.command)
                put("root", a.useRoot)
            }
        }
    }

    private fun parseAction(o: JSONObject): Action? = when (o.optString("type")) {
        "wifi" -> Action.Wifi(o.optBoolean("enable", true))
        "data" -> Action.Data(o.optBoolean("enable", true))
        // 旧版叫 launch_app，等价于"打开应用"
        "app" -> Action.App(o.optString("package", ""), o.optBoolean("enable", true))
        "launch_app" -> Action.App(o.optString("package", ""), true)
        "delay" -> Action.Delay(o.optInt("seconds", 3).coerceIn(1, 3599))
        "shell" -> Action.Shell(o.optString("command", ""), o.optBoolean("root", true))
        else -> null
    }
}
