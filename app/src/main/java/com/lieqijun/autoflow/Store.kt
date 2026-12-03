package com.lieqijun.autoflow

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object Store {
    private const val PREF_NAME = "autoflow_prefs"
    private const val KEY_RULES = "rules_json"
    private const val KEY_LOGS = "logs_json"
    private const val KEY_MASTER = "master_enabled"
    private const val KEY_BATTERY_ASKED = "battery_asked"
    private const val KEY_BOOT_AUTO = "boot_auto_start"
    private const val KEY_KEEP_ALIVE = "keep_alive_notification"
    private const val MAX_LOGS = 300

    // 服务端协程与 UI 线程会并发写日志/规则，统一加锁避免丢写
    private val logLock = Any()
    private val ruleLock = Any()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun defaultRules(): MutableList<Rule> = mutableListOf(
        Rule(
            name = "Wi-Fi 断开自动开数据",
            enabled = true,
            triggers = mutableListOf(Trigger.WifiDisconnected),
            conditions = mutableListOf(Condition.Time("daily", "07:00", "20:00")),
            actions = mutableListOf(Action.Data(true))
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

    fun loadLogs(ctx: Context): MutableList<LogEntry> {
        val raw = prefs(ctx).getString(KEY_LOGS, null) ?: return mutableListOf()
        return try {
            val arr = JSONArray(raw)
            val result = mutableListOf<LogEntry>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                result.add(
                    LogEntry(
                        time = o.optLong("time", System.currentTimeMillis()),
                        ruleName = o.optString("rule", ""),
                        message = o.optString("message", ""),
                        success = o.optBoolean("success", true)
                    )
                )
            }
            result
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    fun addLog(ctx: Context, entry: LogEntry) {
        synchronized(logLock) {
            val list = loadLogs(ctx)
            list.add(0, entry)
            saveLogs(ctx, list.take(MAX_LOGS))
        }
    }

    fun clearLogs(ctx: Context) {
        synchronized(logLock) {
            prefs(ctx).edit().putString(KEY_LOGS, JSONArray().toString()).apply()
        }
    }

    fun masterEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_MASTER, true)

    fun setMasterEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_MASTER, enabled).apply()
    }

    fun batteryAsked(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_BATTERY_ASKED, false)

    fun markBatteryAsked(ctx: Context) {
        prefs(ctx).edit().putBoolean(KEY_BATTERY_ASKED, true).apply()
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

    private fun saveLogs(ctx: Context, logs: List<LogEntry>) {
        val arr = JSONArray()
        logs.forEach { entry ->
            val o = JSONObject()
            o.put("time", entry.time)
            o.put("rule", entry.ruleName)
            o.put("message", entry.message)
            o.put("success", entry.success)
            arr.put(o)
        }
        prefs(ctx).edit().putString(KEY_LOGS, arr.toString()).apply()
    }

    private fun writeRule(rule: Rule): JSONObject = JSONObject().apply {
        put("id", rule.id)
        put("name", rule.name)
        put("enabled", rule.enabled)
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

    private fun parseRule(o: JSONObject): Rule {
        val rule = Rule(
            id = o.optString("id", java.util.UUID.randomUUID().toString()),
            name = o.optString("name", "新规则"),
            enabled = o.optBoolean("enabled", true)
        )
        val triggers = o.optJSONArray("triggers") ?: JSONArray()
        for (i in 0 until triggers.length()) {
            parseTrigger(triggers.getJSONObject(i))?.let { rule.triggers.add(it) }
        }
        val conditions = o.optJSONArray("conditions") ?: JSONArray()
        for (i in 0 until conditions.length()) {
            parseCondition(conditions.getJSONObject(i))?.let { rule.conditions.add(it) }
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
                put("mode", t.mode)
                put("time", t.time)
                put("at", t.at)
            }
        }
    }

    private fun parseTrigger(o: JSONObject): Trigger? = when (o.optString("type")) {
        "wifi_connected" -> Trigger.WifiConnected
        "wifi_disconnected" -> Trigger.WifiDisconnected
        "data_connected" -> Trigger.DataConnected
        "data_disconnected" -> Trigger.DataDisconnected
        "ssid_connected" -> Trigger.SsidConnected(o.optString("ssid", ""))
        "time_at" -> Trigger.TimeAt(
            mode = o.optString("mode", "daily"),
            time = o.optString("time", "08:00"),
            at = o.optLong("at", 0L)
        )
        else -> null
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
                put("mode", c.mode)
                put("start", c.start)
                put("end", c.end)
                put("onceAt", c.onceAt)
                put("onceDuration", c.onceDurationMinutes)
                val days = JSONArray()
                c.days.forEach { days.put(it) }
                put("days", days)
            }
        }
    }

    private fun parseCondition(o: JSONObject): Condition? = when (o.optString("type")) {
        "wifi_state" -> Condition.WifiState(o.optString("expected", "disconnected"))
        "ssid" -> Condition.Ssid(o.optString("ssid", ""), o.optString("mode", "is"))
        "data_state" -> Condition.DataState(o.optString("expected", "on"))
        "time" -> {
            val daysArr = o.optJSONArray("days") ?: JSONArray()
            val days = (0 until daysArr.length()).map { daysArr.optInt(it) }
            Condition.Time(
                mode = o.optString("mode", "daily"),
                start = o.optString("start", "07:00"),
                end = o.optString("end", "20:00"),
                days = days,
                onceAt = o.optLong("onceAt", 0L),
                onceDurationMinutes = o.optInt("onceDuration", 10)
            )
        }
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
            is Action.LaunchApp -> {
                put("type", "launch_app")
                put("package", a.packageName)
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
        "launch_app" -> Action.LaunchApp(o.optString("package", ""))
        "shell" -> Action.Shell(o.optString("command", ""), o.optBoolean("root", true))
        else -> null
    }
}
