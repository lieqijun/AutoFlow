package com.lieqijun.autoflow

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.res.ColorStateList
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import java.util.Calendar
import java.util.Locale

/* ------------------------------------------------------------------ */
/* 时间工具                                                            */
/* ------------------------------------------------------------------ */

internal fun splitTime(value: String): Triple<Int, Int, Int> {
    val parts = value.trim().split(":")
    val hour = parts.getOrNull(0)?.toIntOrNull() ?: 8
    val minute = parts.getOrNull(1)?.toIntOrNull() ?: 0
    val second = parts.getOrNull(2)?.toIntOrNull() ?: 0
    return Triple(hour.coerceIn(0, 23), minute.coerceIn(0, 59), second.coerceIn(0, 59))
}

internal fun joinTime(hour: Int, minute: Int, second: Int): String =
    String.format(Locale.US, "%02d:%02d:%02d", hour, minute, second)

private fun MainActivity.body(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
}

private fun MainActivity.scroll(view: View): ScrollView = ScrollView(this).apply { addView(view) }

/* ------------------------------------------------------------------ */
/* 单选组：必须显式分配 id，否则 RadioGroup 的互斥会失效                */
/* ------------------------------------------------------------------ */

internal fun MainActivity.radio(
    options: List<Pair<String, String>>,
    initial: String,
    onChange: (String) -> Unit
): RadioGroup {
    val group = RadioGroup(this).apply { orientation = LinearLayout.VERTICAL }
    val buttons = mutableListOf<RadioButton>()
    options.forEach { (value, label) ->
        val button = RadioButton(this).apply {
            // 默认 id 是 NO_ID，多个 RadioButton 同 id 时 RadioGroup 无法互斥，
            // 表现就是"点了另一个圈，前一个圈不消失"
            id = View.generateViewId()
            text = label
            tag = value
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(clr(R.color.text_main))
            buttonTintList = ColorStateList.valueOf(clr(R.color.accent))
            setPadding(0, dp(6), 0, dp(6))
        }
        group.addView(button)
        buttons.add(button)
    }
    buttons.firstOrNull { it.tag == initial }?.let { group.check(it.id) }
    group.setOnCheckedChangeListener { _, checkedId ->
        (group.findViewById<RadioButton>(checkedId)?.tag as? String)?.let(onChange)
    }
    return group
}

/* ------------------------------------------------------------------ */
/* 时间点：三个滑动选择器（时 0-23 / 分 0-59 / 秒 0-59）                 */
/* ------------------------------------------------------------------ */

internal class TimePointDialog(
    private val act: MainActivity,
    private val title: String,
    initial: String,
    private val onResult: (String) -> Unit
) {
    private val start = splitTime(initial)
    private var hour = start.first
    private var minute = start.second
    private var second = start.third

    fun show() {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(act.dp(8), act.dp(4), act.dp(8), 0)
        }
        row.addView(column("时", 0..23, hour) { hour = it })
        row.addView(column("分", 0..59, minute) { minute = it })
        row.addView(column("秒", 0..59, second) { second = it })

        AlertDialog.Builder(act)
            .setTitle(title)
            .setView(row)
            .setPositiveButton("确定") { _, _ -> onResult(joinTime(hour, minute, second)) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun column(label: String, range: IntRange, value: Int, onChange: (Int) -> Unit): View {
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        col.addView(act.text(label, 11f, act.clr(R.color.text_hint)).apply { gravity = Gravity.CENTER })
        val picker = NumberPicker(act).apply {
            minValue = range.first
            maxValue = range.last
            this.value = value
            wrapSelectorWheel = true
            setFormatter { String.format(Locale.US, "%02d", it) }
            setOnValueChangedListener { _, _, newValue -> onChange(newValue) }
        }
        col.addView(picker, LinearLayout.LayoutParams(act.dp(84), act.dp(160)))
        return col
    }
}

/* ------------------------------------------------------------------ */
/* 时间段：开始 + 结束，各自点开滑动选择                                */
/* ------------------------------------------------------------------ */

internal class TimeRangeDialog(
    private val act: MainActivity,
    initialStart: String,
    initialEnd: String,
    private val onResult: (String, String) -> Unit
) {
    private var start = initialStart
    private var end = initialEnd

    fun show() {
        val body = act.body()
        body.addView(act.label("生效时间段（重复星期在规则上设置）"))

        lateinit var startText: TextView
        lateinit var endText: TextView
        startText = act.linkText("开始 $start", act.clr(R.color.accent), 15f) {
            TimePointDialog(act, "开始时间", start) { value ->
                start = value
                startText.text = "开始 $start"
            }.show()
        }
        endText = act.linkText("结束 $end", act.clr(R.color.accent), 15f) {
            TimePointDialog(act, "结束时间", end) { value ->
                end = value
                endText.text = "结束 $end"
            }.show()
        }
        body.addView(startText)
        body.addView(endText)

        AlertDialog.Builder(act)
            .setTitle("时间段")
            .setView(body)
            .setPositiveButton("保存") { _, _ -> onResult(start, end) }
            .setNegativeButton("取消", null)
            .show()
    }
}

/* ------------------------------------------------------------------ */
/* SSID：可从已保存的 Wi-Fi 里挑，也可手输                              */
/* ------------------------------------------------------------------ */

internal class SsidDialog(
    private val act: MainActivity,
    private val title: String,
    initialSsid: String,
    private val modeOptions: List<Pair<String, String>>?,
    private val initialMode: String = "is",
    private val onResult: (String, String) -> Unit
) {
    private val input = act.input("SSID 名称", initialSsid)
    private var mode = initialMode

    fun show() {
        val body = act.body()
        body.addView(act.label("SSID"))
        body.addView(input, LinearLayout.LayoutParams(MP, WC))
        body.addView(
            act.linkText("从已保存的 Wi-Fi 选择", act.clr(R.color.accent), 13f) { pickSaved() }
        )
        modeOptions?.let { options ->
            body.addView(act.label("匹配方式"))
            body.addView(
                act.radio(options, initialMode) { mode = it },
                LinearLayout.LayoutParams(MP, WC)
            )
        }

        AlertDialog.Builder(act)
            .setTitle(title)
            .setView(act.scroll(body))
            .setPositiveButton("保存") { _, _ ->
                val ssid = input.text.toString().trim()
                if (ssid.isBlank()) act.toast("SSID 不能为空") else onResult(ssid, mode)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun pickSaved() {
        act.toast("正在读取已保存的 Wi-Fi…")
        Thread {
            val list = SavedWifi.load(act)
            act.runOnUiThread {
                if (act.isFinishing || act.isDestroyed) return@runOnUiThread
                if (list.isEmpty()) {
                    act.toast("没读到已保存的 Wi-Fi（需要 root），可手动输入")
                } else {
                    AlertDialog.Builder(act)
                        .setTitle("已保存的 Wi-Fi")
                        .setItems(list.toTypedArray()) { _, which -> input.setText(list[which]) }
                        .setNegativeButton("取消", null)
                        .show()
                }
            }
        }.start()
    }
}

/* ------------------------------------------------------------------ */
/* 应用开关：挑包名 + 打开/关闭                                        */
/* ------------------------------------------------------------------ */

internal class AppActionDialog(
    private val act: MainActivity,
    private val initial: Action.App,
    private val onResult: (Action.App) -> Unit
) {
    private val packageInput = act.input("包名，如 com.tencent.mm", initial.packageName)
    private var enable = initial.enable

    fun show() {
        val body = act.body()
        body.addView(act.label("应用"))
        body.addView(packageInput, LinearLayout.LayoutParams(MP, WC))
        body.addView(act.linkText("从已安装应用中选择", act.clr(R.color.accent), 13f) { pickApp() })
        body.addView(act.label("执行方式"))
        body.addView(
            act.radio(
                listOf("true" to "打开应用", "false" to "关闭应用（强制停止）"),
                if (enable) "true" else "false"
            ) { enable = it == "true" },
            LinearLayout.LayoutParams(MP, WC)
        )

        AlertDialog.Builder(act)
            .setTitle("应用开关")
            .setView(act.scroll(body))
            .setPositiveButton("保存") { _, _ ->
                val pkg = packageInput.text.toString().trim()
                if (pkg.isBlank()) act.toast("请先选择应用") else onResult(Action.App(pkg, enable))
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun pickApp() {
        act.toast("正在读取已安装应用…")
        Thread {
            val apps = InstalledApps.load(act)
            act.runOnUiThread {
                if (act.isFinishing || act.isDestroyed) return@runOnUiThread
                if (apps.isEmpty()) {
                    act.toast("没读到应用列表，请手动输入包名")
                } else {
                    val labels = apps.map { "${it.label}  ·  ${it.packageName}" }.toTypedArray()
                    AlertDialog.Builder(act)
                        .setTitle("选择应用")
                        .setItems(labels) { _, which ->
                            packageInput.setText(apps[which].packageName)
                        }
                        .setNegativeButton("取消", null)
                        .show()
                }
            }
        }.start()
    }
}

/* ------------------------------------------------------------------ */
/* 延时                                                                */
/* ------------------------------------------------------------------ */

internal class DelayDialog(
    private val act: MainActivity,
    initial: Int,
    private val onResult: (Int) -> Unit
) {
    private var seconds = initial.coerceIn(1, 300)

    fun show() {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(act.dp(8), act.dp(8), act.dp(8), 0)
        }
        val picker = NumberPicker(act).apply {
            minValue = 1
            maxValue = 300
            value = seconds
            wrapSelectorWheel = false
            setOnValueChangedListener { _, _, newValue -> seconds = newValue }
        }
        row.addView(picker, LinearLayout.LayoutParams(act.dp(90), act.dp(160)))
        row.addView(act.text("秒", 13f, act.clr(R.color.text_main)))

        AlertDialog.Builder(act)
            .setTitle("延时")
            .setView(row)
            .setPositiveButton("确定") { _, _ -> onResult(seconds) }
            .setNegativeButton("取消", null)
            .show()
    }
}

/* ------------------------------------------------------------------ */
/* Shell                                                               */
/* ------------------------------------------------------------------ */

internal class ShellDialog(
    private val act: MainActivity,
    initial: Action.Shell,
    private val onResult: (Action.Shell) -> Unit
) {
    private val input = act.input("例如 svc wifi disable", initial.command, multiline = true).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        minLines = 3
    }
    private var useRoot = initial.useRoot

    fun show() {
        val body = act.body()
        body.addView(input, LinearLayout.LayoutParams(MP, WC))
        body.addView(
            CheckBox(act).apply {
                text = "使用 Root 权限执行"
                isChecked = useRoot
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(act.clr(R.color.text_main))
                buttonTintList = ColorStateList.valueOf(act.clr(R.color.accent))
                setOnCheckedChangeListener { _, value -> useRoot = value }
            }
        )

        AlertDialog.Builder(act)
            .setTitle("Shell 命令")
            .setView(act.scroll(body))
            .setPositiveButton("保存") { _, _ ->
                val command = input.text.toString().trim()
                if (command.isBlank()) act.toast("命令不能为空") else onResult(Action.Shell(command, useRoot))
            }
            .setNegativeButton("取消", null)
            .show()
    }
}

/* ------------------------------------------------------------------ */
/* 重复：对整条规则生效，每天 / 指定星期 / 单次                          */
/* ------------------------------------------------------------------ */

internal class ScheduleDialog(
    private val act: MainActivity,
    initial: Schedule,
    private val onResult: (Schedule) -> Unit
) {
    private var mode = if (initial.isOnce) "once" else "daily"
    private val dayPicker = DayPicker(act, initial.days.toSet())
    private var onceAt: Long = if (initial.onceAt > 0L) initial.onceAt else defaultOnce()

    private lateinit var dayBlock: LinearLayout
    private lateinit var onceBlock: LinearLayout
    private lateinit var dateText: TextView
    private lateinit var timeText: TextView

    fun show() {
        val body = act.body()
        body.addView(act.radio(listOf("daily" to "每天 / 指定星期", "once" to "单次"), mode) { value ->
            mode = value
            refresh()
        })

        dayBlock = act.body().apply {
            addView(act.label("生效星期（不选表示每天）"))
            addView(dayPicker.view, LinearLayout.LayoutParams(MP, WC))
        }
        body.addView(dayBlock, LinearLayout.LayoutParams(MP, WC))

        onceBlock = act.body().apply {
            dateText = act.linkText("", act.clr(R.color.accent), 15f) { pickDate() }
            timeText = act.linkText("", act.clr(R.color.accent), 15f) { pickTime() }
            addView(act.label("执行时间"))
            addView(dateText)
            addView(timeText)
            addView(
                act.text("到点后生效，执行一次即自动停用。", 11f, act.clr(R.color.text_hint))
                    .apply { setPadding(0, act.dp(6), 0, 0) }
            )
        }
        body.addView(onceBlock, LinearLayout.LayoutParams(MP, WC))

        paintOnce()
        refresh()

        AlertDialog.Builder(act)
            .setTitle("重复")
            .setView(act.scroll(body))
            .setPositiveButton("保存") { _, _ ->
                onResult(
                    Schedule(
                        mode = mode,
                        days = if (mode == "once") emptyList() else dayPicker.values(),
                        onceAt = if (mode == "once") onceAt else 0L
                    )
                )
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun refresh() {
        if (!::dayBlock.isInitialized) return
        dayBlock.visibility = if (mode == "once") View.GONE else View.VISIBLE
        onceBlock.visibility = if (mode == "once") View.VISIBLE else View.GONE
    }

    private fun paintOnce() {
        val calendar = Calendar.getInstance().apply { timeInMillis = onceAt }
        dateText.text = String.format(
            Locale.US, "%04d-%02d-%02d",
            calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH) + 1, calendar.get(Calendar.DAY_OF_MONTH)
        )
        timeText.text = String.format(
            Locale.US, "%02d:%02d",
            calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE)
        )
    }

    private fun pickDate() {
        val calendar = Calendar.getInstance().apply { timeInMillis = onceAt }
        DatePickerDialog(
            act,
            { _, year, month, day ->
                calendar.set(year, month, day)
                onceAt = calendar.timeInMillis
                paintOnce()
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    private fun pickTime() {
        val calendar = Calendar.getInstance().apply { timeInMillis = onceAt }
        TimePickerDialog(
            act,
            { _, hour, minute ->
                calendar.set(Calendar.HOUR_OF_DAY, hour)
                calendar.set(Calendar.MINUTE, minute)
                calendar.set(Calendar.SECOND, 0)
                onceAt = calendar.timeInMillis
                paintOnce()
            },
            calendar.get(Calendar.HOUR_OF_DAY),
            calendar.get(Calendar.MINUTE),
            true
        ).show()
    }

    private fun defaultOnce(): Long = Calendar.getInstance().apply {
        add(Calendar.HOUR_OF_DAY, 1)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

/* ------------------------------------------------------------------ */
/* 星期多选                                                            */
/* ------------------------------------------------------------------ */

internal class DayPicker(act: MainActivity, initial: Set<Int>) {
    private val selected = initial.toMutableSet()
    private val chips = mutableListOf<TextView>()

    val view: LinearLayout = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        for (day in 1..7) {
            val chip = act.text("一二三四五六日"[day - 1].toString(), 13f, act.clr(R.color.text_main))
            chip.gravity = Gravity.CENTER
            chip.setPadding(0, act.dp(9), 0, act.dp(9))
            chip.setOnClickListener {
                if (day in selected) selected.remove(day) else selected.add(day)
                paint(act)
            }
            addView(chip, LinearLayout.LayoutParams(0, WC, 1f).apply { rightMargin = act.dp(4) })
            chips.add(chip)
        }
        paint(act)
    }

    private fun paint(act: MainActivity) {
        chips.forEachIndexed { index, chip ->
            val on = (index + 1) in selected
            chip.background = if (on) {
                act.roundBg(act.clr(R.color.accent), 8)
            } else {
                act.roundBg(android.graphics.Color.TRANSPARENT, 8, 1, act.clr(R.color.stroke))
            }
            chip.setTextColor(if (on) act.clr(R.color.on_accent) else act.clr(R.color.text_main))
        }
    }

    fun values(): List<Int> = selected.sorted()
}
