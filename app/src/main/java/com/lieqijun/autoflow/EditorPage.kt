package com.lieqijun.autoflow

import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/* ------------------------------------------------------------------ */
/* 规则编辑页                                                          */
/* ------------------------------------------------------------------ */

internal class EditorPage(
    private val act: MainActivity,
    private val initial: Rule,
    private val onSave: (Rule) -> Unit,
    private val onCancel: () -> Unit
) {
    private val triggers = initial.triggers.toMutableList()
    private val conditions = initial.conditions.toMutableList()
    private val actions = initial.actions.toMutableList()
    private var enabled = initial.enabled

    private lateinit var nameInput: EditText
    private lateinit var triggerBox: LinearLayout
    private lateinit var conditionBox: LinearLayout
    private lateinit var actionBox: LinearLayout
    private lateinit var triggerTitle: TextView
    private lateinit var conditionTitle: TextView
    private lateinit var actionTitle: TextView

    fun build(): View {
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(act.clr(R.color.bg_page))
        }

        val header = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(act.dp(18), act.dp(10), act.dp(10), act.dp(6))
        }
        header.addView(
            act.text("编辑规则", 16f, act.clr(R.color.title), bold = true),
            LinearLayout.LayoutParams(0, WC, 1f)
        )
        header.addView(act.linkText("取消", act.clr(R.color.accent), 13f) { onCancel() })
        root.addView(header)

        val scroll = ScrollView(act)
        scroll.addView(buildForm())
        root.addView(scroll, LinearLayout.LayoutParams(MP, 0, 1f))

        val footer = LinearLayout(act).apply {
            setPadding(act.dp(16), act.dp(8), act.dp(16), act.dp(14))
        }
        footer.addView(
            act.actionButton("保存规则", true, 14f) { save() },
            LinearLayout.LayoutParams(MP, WC)
        )
        root.addView(footer, LinearLayout.LayoutParams(MP, WC))

        renderAll()
        return root
    }

    private fun buildForm(): View {
        val form = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(act.dp(16), 0, act.dp(16), act.dp(8))
        }

        nameInput = act.input("规则名称", initial.name).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        }
        form.addView(nameInput, LinearLayout.LayoutParams(MP, WC))

        val enableCard = act.cardBox()
        val enableRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        enableRow.addView(
            act.text("启用该规则", 13f, act.clr(R.color.text_main)),
            LinearLayout.LayoutParams(0, WC, 1f)
        )
        enableRow.addView(
            Switch(act).apply {
                isChecked = enabled
                setOnCheckedChangeListener { _, value -> enabled = value }
            }
        )
        enableCard.addView(enableRow)
        form.addView(enableCard, LinearLayout.LayoutParams(MP, WC).apply { topMargin = act.dp(10) })

        /* 触发事件 */
        triggerTitle = sectionTitle("当 · 触发事件（${triggers.size}）", R.color.red_text)
        form.addView(triggerTitle)
        form.addView(hintText("任一事件发生即触发；留空则每次检查时评估。"))
        triggerBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        form.addView(triggerBox, LinearLayout.LayoutParams(MP, WC))
        val triggerAdds: List<Pair<String, () -> Unit>> = listOf(
            "Wi-Fi 连接" to { editTrigger(-1, Trigger.WifiConnected) },
            "Wi-Fi 断开" to { editTrigger(-1, Trigger.WifiDisconnected) },
            "数据连接" to { editTrigger(-1, Trigger.DataConnected) },
            "数据断开" to { editTrigger(-1, Trigger.DataDisconnected) },
            "指定 SSID" to { editTrigger(-1, Trigger.SsidConnected("")) },
            "单点定时" to { editTrigger(-1, Trigger.TimeAt()) }
        )
        form.addView(chipRow(triggerAdds), LinearLayout.LayoutParams(MP, WC))

        /* 条件 */
        conditionTitle = sectionTitle("如果 · 条件成立（${conditions.size}）", R.color.blue_text)
        form.addView(conditionTitle)
        form.addView(hintText("触发后需满足以下条件才执行，可留空。"))
        conditionBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        form.addView(conditionBox, LinearLayout.LayoutParams(MP, WC))
        val conditionAdds: List<Pair<String, () -> Unit>> = listOf(
            "Wi-Fi 状态" to { editCondition(-1, Condition.WifiState()) },
            "SSID" to { editCondition(-1, Condition.Ssid("")) },
            "移动数据" to { editCondition(-1, Condition.DataState()) },
            "时间段" to { editCondition(-1, Condition.Time()) }
        )
        form.addView(chipRow(conditionAdds), LinearLayout.LayoutParams(MP, WC))

        /* 动作 */
        actionTitle = sectionTitle("就 · 执行动作（${actions.size}）", R.color.green_text)
        form.addView(actionTitle)
        form.addView(hintText("条件满足后依次执行。"))
        actionBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        form.addView(actionBox, LinearLayout.LayoutParams(MP, WC))
        val actionAdds: List<Pair<String, () -> Unit>> = listOf(
            "Wi-Fi 开关" to { editAction(-1, Action.Wifi(true)) },
            "数据开关" to { editAction(-1, Action.Data(true)) },
            "打开应用" to { editAction(-1, Action.LaunchApp("")) },
            "Shell 命令" to { editAction(-1, Action.Shell("")) }
        )
        form.addView(chipRow(actionAdds), LinearLayout.LayoutParams(MP, WC))

        form.addView(act.vspace(12))
        return form
    }

    private fun sectionTitle(value: String, colorRes: Int): TextView =
        act.text(value, 14f, act.clr(colorRes), bold = true).apply {
            setPadding(0, act.dp(18), 0, act.dp(2))
        }

    private fun hintText(value: String): TextView =
        act.text(value, 11f, act.clr(R.color.text_hint), lineSpacingDp = 4)

    private fun chipRow(items: List<Pair<String, () -> Unit>>): View {
        val hsv = HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, act.dp(8), 0, 0)
        }
        items.forEach { item ->
            val chip = act.chipButton(item.first) { item.second() }
            row.addView(
                chip,
                LinearLayout.LayoutParams(WC, WC).apply { rightMargin = act.dp(6) }
            )
        }
        hsv.addView(row)
        return hsv
    }

    private fun renderAll() {
        triggerTitle.text = "当 · 触发事件（${triggers.size}）"
        conditionTitle.text = "如果 · 条件成立（${conditions.size}）"
        actionTitle.text = "就 · 执行动作（${actions.size}）"

        renderItemBox(
            triggerBox,
            triggers.map { it.summary() },
            R.color.red_panel,
            onEdit = { editTrigger(it, triggers[it]) },
            onDelete = {
                triggers.removeAt(it)
                renderAll()
            }
        )
        renderItemBox(
            conditionBox,
            conditions.map { it.summary() },
            R.color.blue_panel,
            onEdit = { editCondition(it, conditions[it]) },
            onDelete = {
                conditions.removeAt(it)
                renderAll()
            }
        )
        renderItemBox(
            actionBox,
            actions.map { it.summary() },
            R.color.green_panel,
            onEdit = { editAction(it, actions[it]) },
            onDelete = {
                actions.removeAt(it)
                renderAll()
            }
        )
    }

    private fun renderItemBox(
        box: LinearLayout,
        lines: List<String>,
        panelColorRes: Int,
        onEdit: (Int) -> Unit,
        onDelete: (Int) -> Unit
    ) {
        box.removeAllViews()
        lines.forEachIndexed { index, line ->
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = act.roundBg(act.clr(panelColorRes), 8)
                setPadding(act.dp(12), act.dp(3), act.dp(3), act.dp(3))
            }
            row.addView(
                act.text(line, 12f, act.clr(R.color.text_main)),
                LinearLayout.LayoutParams(0, WC, 1f)
            )
            row.addView(act.linkText("编辑", act.clr(R.color.accent), 12f) { onEdit(index) })
            row.addView(act.linkText("删除", act.clr(R.color.red_text), 12f) { onDelete(index) })
            box.addView(row, LinearLayout.LayoutParams(MP, WC).apply { topMargin = act.dp(6) })
        }
    }

    private fun editTrigger(index: Int, current: Trigger) {
        TriggerDialog(act, current) { result ->
            if (index in triggers.indices) triggers[index] = result else triggers.add(result)
            renderAll()
        }.show()
    }

    private fun editCondition(index: Int, current: Condition) {
        ConditionDialog(act, current) { result ->
            if (index in conditions.indices) conditions[index] = result else conditions.add(result)
            renderAll()
        }.show()
    }

    private fun editAction(index: Int, current: Action) {
        ActionDialog(act, current) { result ->
            if (index in actions.indices) actions[index] = result else actions.add(result)
            renderAll()
        }.show()
    }

    private fun save() {
        onSave(
            Rule(
                id = initial.id,
                name = nameInput.text.toString().trim().ifBlank { "新规则" },
                enabled = enabled,
                triggers = triggers.toMutableList(),
                conditions = conditions.toMutableList(),
                actions = actions.toMutableList()
            )
        )
    }
}

/* ------------------------------------------------------------------ */
/* 对话框公共件                                                        */
/* ------------------------------------------------------------------ */

private fun dialogScroll(act: MainActivity, body: View): ScrollView =
    ScrollView(act).apply {
        // 不显式设置 layoutParams：让 AlertDialog 用自己容器匹配的 LayoutParams 接管，
        // 窗口高度会由系统限制，ScrollView 自动在剩余空间内滚动。
        addView(body)
    }

private fun radioGroup(
    act: MainActivity,
    options: List<Pair<String, String>>,
    initial: String,
    onChange: (String) -> Unit
): RadioGroup {
    val group = RadioGroup(act).apply { orientation = LinearLayout.VERTICAL }
    options.forEach { option ->
        val button = RadioButton(act).apply {
            text = option.second
            tag = option.first
            isChecked = option.first == initial
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(act.clr(R.color.text_main))
            buttonTintList = ColorStateList.valueOf(act.clr(R.color.accent))
            setPadding(0, act.dp(6), 0, act.dp(6))
        }
        group.addView(button)
    }
    group.setOnCheckedChangeListener { _, checkedId ->
        val value = group.findViewById<RadioButton>(checkedId)?.tag as? String
        if (value != null) onChange(value)
    }
    return group
}

private fun block(act: MainActivity): LinearLayout =
    LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }

/* ------------------------------------------------------------------ */
/* 触发事件对话框                                                      */
/* ------------------------------------------------------------------ */

private class TriggerDialog(
    private val act: MainActivity,
    initial: Trigger,
    private val onResult: (Trigger) -> Unit
) {
    private var type: String = when (initial) {
        is Trigger.WifiConnected -> "wifi_connected"
        is Trigger.WifiDisconnected -> "wifi_disconnected"
        is Trigger.DataConnected -> "data_connected"
        is Trigger.DataDisconnected -> "data_disconnected"
        is Trigger.SsidConnected -> "ssid_connected"
        is Trigger.TimeAt -> "time_at"
    }

    private val ssidInput = act.input(
        "SSID 名称",
        if (initial is Trigger.SsidConnected) initial.ssid else ""
    )

    private var timeMode: String = if (initial is Trigger.TimeAt) initial.mode else "daily"
    private val timeInput = act.input("HH:mm，例如 08:00", if (initial is Trigger.TimeAt) initial.time else "08:00")
    private val onceInput = act.input(
        "yyyy-MM-dd HH:mm",
        if (initial is Trigger.TimeAt && initial.at > 0) formatDateTime(initial.at) else ""
    )

    private lateinit var ssidBlock: LinearLayout
    private lateinit var timeBlock: LinearLayout

    fun show() {
        val body = block(act)
        body.addView(radioGroup(act, TYPES, type) { value ->
            type = value
            refresh()
        })

        ssidBlock = block(act).apply {
            addView(act.label("SSID 名称"))
            addView(ssidInput, LinearLayout.LayoutParams(MP, WC))
        }
        body.addView(ssidBlock, LinearLayout.LayoutParams(MP, WC))

        val modeGroup = radioGroup(
            act,
            listOf("daily" to "每天", "once" to "单次定时"),
            timeMode
        ) { value ->
            timeMode = value
            refresh()
        }
        timeBlock = block(act).apply {
            addView(act.label("定时方式"))
            addView(modeGroup, LinearLayout.LayoutParams(MP, WC))
            addView(timeInput, LinearLayout.LayoutParams(MP, WC))
            addView(onceInput, LinearLayout.LayoutParams(MP, WC))
        }
        body.addView(timeBlock, LinearLayout.LayoutParams(MP, WC))

        refresh()

        AlertDialog.Builder(act)
            .setTitle("当 · 触发事件")
            .setView(dialogScroll(act, body))
            .setPositiveButton("保存") { _, _ -> onResult(build()) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun refresh() {
        if (!::ssidBlock.isInitialized) return
        ssidBlock.visibility = if (type == "ssid_connected") View.VISIBLE else View.GONE
        timeBlock.visibility = if (type == "time_at") View.VISIBLE else View.GONE
        timeInput.visibility = if (timeMode == "daily") View.VISIBLE else View.GONE
        onceInput.visibility = if (timeMode == "daily") View.GONE else View.VISIBLE
    }

    private fun build(): Trigger = when (type) {
        "wifi_connected" -> Trigger.WifiConnected
        "wifi_disconnected" -> Trigger.WifiDisconnected
        "data_connected" -> Trigger.DataConnected
        "data_disconnected" -> Trigger.DataDisconnected
        "ssid_connected" -> Trigger.SsidConnected(ssidInput.text.toString().trim())
        else -> Trigger.TimeAt(
            mode = timeMode,
            time = timeInput.text.toString().trim().ifBlank { "08:00" },
            at = if (timeMode == "once") parseDateTime(onceInput.text.toString().trim()) else 0L
        )
    }

    companion object {
        private val TYPES = listOf(
            "wifi_connected" to "Wi-Fi 已连接",
            "wifi_disconnected" to "Wi-Fi 已断开",
            "data_connected" to "移动数据已连接",
            "data_disconnected" to "移动数据已断开",
            "ssid_connected" to "连接到指定 SSID",
            "time_at" to "单点定时"
        )
    }
}

/* ------------------------------------------------------------------ */
/* 条件对话框                                                          */
/* ------------------------------------------------------------------ */

private class ConditionDialog(
    private val act: MainActivity,
    initial: Condition,
    private val onResult: (Condition) -> Unit
) {
    private var type: String = when (initial) {
        is Condition.WifiState -> "wifi_state"
        is Condition.Ssid -> "ssid"
        is Condition.DataState -> "data_state"
        is Condition.Time -> "time"
    }

    private var wifiExpected = if (initial is Condition.WifiState) initial.expected else "disconnected"
    private var dataExpected = if (initial is Condition.DataState) initial.expected else "on"
    private var ssidMode = if (initial is Condition.Ssid) initial.mode else "is"
    private var timeMode = if (initial is Condition.Time) initial.mode else "daily"

    private val ssidInput = act.input("SSID 名称", if (initial is Condition.Ssid) initial.ssid else "")
    private val startInput = act.input("开始 HH:mm", if (initial is Condition.Time) initial.start else "07:00")
    private val endInput = act.input("结束 HH:mm", if (initial is Condition.Time) initial.end else "20:00")
    private val onceInput = act.input(
        "yyyy-MM-dd HH:mm",
        if (initial is Condition.Time && initial.onceAt > 0) formatDateTime(initial.onceAt) else ""
    )
    private val dayPicker = DayPicker(act, if (initial is Condition.Time) initial.days.toSet() else emptySet())

    private lateinit var wifiBlock: LinearLayout
    private lateinit var dataBlock: LinearLayout
    private lateinit var ssidBlock: LinearLayout
    private lateinit var timeBlock: LinearLayout

    fun show() {
        val body = block(act)
        body.addView(radioGroup(act, TYPES, type) { value ->
            type = value
            refresh()
        })

        wifiBlock = block(act).apply {
            addView(act.label("期望状态"))
            addView(
                radioGroup(
                    act,
                    listOf("connected" to "Wi-Fi 已连接", "disconnected" to "Wi-Fi 已断开"),
                    wifiExpected
                ) { wifiExpected = it },
                LinearLayout.LayoutParams(MP, WC)
            )
        }
        body.addView(wifiBlock, LinearLayout.LayoutParams(MP, WC))

        dataBlock = block(act).apply {
            addView(act.label("期望状态"))
            addView(
                radioGroup(
                    act,
                    listOf("on" to "移动数据已开启", "off" to "移动数据已关闭"),
                    dataExpected
                ) { dataExpected = it },
                LinearLayout.LayoutParams(MP, WC)
            )
        }
        body.addView(dataBlock, LinearLayout.LayoutParams(MP, WC))

        ssidBlock = block(act).apply {
            addView(ssidInput, LinearLayout.LayoutParams(MP, WC))
            addView(act.label("匹配方式"))
            addView(
                radioGroup(act, listOf("is" to "是", "is_not" to "不是"), ssidMode) { ssidMode = it },
                LinearLayout.LayoutParams(MP, WC)
            )
        }
        body.addView(ssidBlock, LinearLayout.LayoutParams(MP, WC))

        val modeGroup = radioGroup(act, listOf("daily" to "每天", "once" to "单次定时"), timeMode) { value ->
            timeMode = value
            refresh()
        }
        timeBlock = block(act).apply {
            addView(act.label("定时方式"))
            addView(modeGroup, LinearLayout.LayoutParams(MP, WC))
            addView(startInput, LinearLayout.LayoutParams(MP, WC))
            addView(endInput, LinearLayout.LayoutParams(MP, WC))
            addView(act.label("重复星期（不选表示每天）"))
            addView(dayPicker.view, LinearLayout.LayoutParams(MP, WC))
            addView(onceInput, LinearLayout.LayoutParams(MP, WC))
        }
        body.addView(timeBlock, LinearLayout.LayoutParams(MP, WC))

        refresh()

        AlertDialog.Builder(act)
            .setTitle("如果 · 条件")
            .setView(dialogScroll(act, body))
            .setPositiveButton("保存") { _, _ -> onResult(build()) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun refresh() {
        if (!::wifiBlock.isInitialized) return
        wifiBlock.visibility = if (type == "wifi_state") View.VISIBLE else View.GONE
        dataBlock.visibility = if (type == "data_state") View.VISIBLE else View.GONE
        ssidBlock.visibility = if (type == "ssid") View.VISIBLE else View.GONE
        timeBlock.visibility = if (type == "time") View.VISIBLE else View.GONE

        val daily = timeMode == "daily"
        startInput.visibility = if (daily) View.VISIBLE else View.GONE
        endInput.visibility = if (daily) View.VISIBLE else View.GONE
        dayPicker.view.visibility = if (daily) View.VISIBLE else View.GONE
        onceInput.visibility = if (daily) View.GONE else View.VISIBLE
    }

    private fun build(): Condition = when (type) {
        "wifi_state" -> Condition.WifiState(wifiExpected)
        "data_state" -> Condition.DataState(dataExpected)
        "ssid" -> Condition.Ssid(ssidInput.text.toString().trim(), ssidMode)
        else -> Condition.Time(
            mode = timeMode,
            start = startInput.text.toString().trim().ifBlank { "07:00" },
            end = endInput.text.toString().trim().ifBlank { "20:00" },
            days = dayPicker.values(),
            onceAt = if (timeMode == "once") {
                parseDateTime(onceInput.text.toString().trim()).let {
                    if (it > 0L) it else System.currentTimeMillis() + 600_000L
                }
            } else {
                0L
            },
            onceDurationMinutes = 10
        )
    }

    companion object {
        private val TYPES = listOf(
            "wifi_state" to "Wi-Fi 状态",
            "ssid" to "指定 SSID",
            "data_state" to "移动数据",
            "time" to "时间段"
        )
    }
}

/* ------------------------------------------------------------------ */
/* 动作对话框                                                          */
/* ------------------------------------------------------------------ */

private class ActionDialog(
    private val act: MainActivity,
    initial: Action,
    private val onResult: (Action) -> Unit
) {
    private var type: String = when (initial) {
        is Action.Wifi -> "wifi"
        is Action.Data -> "data"
        is Action.LaunchApp -> "launch_app"
        is Action.Shell -> "shell"
    }

    private var switchOn = when (initial) {
        is Action.Wifi -> initial.enable
        is Action.Data -> initial.enable
        else -> true
    }
    private var useRoot = if (initial is Action.Shell) initial.useRoot else true

    private val packageInput = act.input("包名，如 com.tencent.mm", if (initial is Action.LaunchApp) initial.packageName else "")
    private val commandInput = act.input("Shell 命令，如 svc wifi disable", if (initial is Action.Shell) initial.command else "")

    private lateinit var switchBlock: LinearLayout
    private lateinit var packageBlock: LinearLayout
    private lateinit var shellBlock: LinearLayout

    fun show() {
        val body = block(act)
        body.addView(radioGroup(act, TYPES, type) { value ->
            type = value
            refresh()
        })

        switchBlock = block(act).apply {
            addView(act.label("执行方式"))
            addView(
                radioGroup(act, listOf("true" to "开启 / 打开", "false" to "关闭"), if (switchOn) "true" else "false") {
                    switchOn = it == "true"
                },
                LinearLayout.LayoutParams(MP, WC)
            )
        }
        body.addView(switchBlock, LinearLayout.LayoutParams(MP, WC))

        packageBlock = block(act).apply {
            addView(act.label("应用包名"))
            addView(packageInput, LinearLayout.LayoutParams(MP, WC))
        }
        body.addView(packageBlock, LinearLayout.LayoutParams(MP, WC))

        shellBlock = block(act).apply {
            addView(act.label("命令"))
            addView(commandInput, LinearLayout.LayoutParams(MP, WC))
            addView(
                CheckBox(act).apply {
                    text = "使用 Root 权限执行"
                    isChecked = useRoot
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setTextColor(act.clr(R.color.text_main))
                    buttonTintList = ColorStateList.valueOf(act.clr(R.color.accent))
                    setOnCheckedChangeListener { _, value -> useRoot = value }
                }
            )
        }
        body.addView(shellBlock, LinearLayout.LayoutParams(MP, WC))

        refresh()

        AlertDialog.Builder(act)
            .setTitle("就 · 执行动作")
            .setView(dialogScroll(act, body))
            .setPositiveButton("保存") { _, _ -> onResult(build()) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun refresh() {
        if (!::switchBlock.isInitialized) return
        switchBlock.visibility = if (type == "wifi" || type == "data") View.VISIBLE else View.GONE
        packageBlock.visibility = if (type == "launch_app") View.VISIBLE else View.GONE
        shellBlock.visibility = if (type == "shell") View.VISIBLE else View.GONE
    }

    private fun build(): Action = when (type) {
        "wifi" -> Action.Wifi(switchOn)
        "data" -> Action.Data(switchOn)
        "launch_app" -> Action.LaunchApp(packageInput.text.toString().trim())
        else -> Action.Shell(commandInput.text.toString().trim(), useRoot)
    }

    companion object {
        private val TYPES = listOf(
            "wifi" to "Wi-Fi 开关",
            "data" to "移动数据开关",
            "launch_app" to "打开应用",
            "shell" to "Shell 命令"
        )
    }
}

/* ------------------------------------------------------------------ */
/* 星期多选                                                            */
/* ------------------------------------------------------------------ */

private class DayPicker(act: MainActivity, initial: Set<Int>) {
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
                act.roundBg(Color.TRANSPARENT, 8, 1, act.clr(R.color.stroke))
            }
            chip.setTextColor(if (on) act.clr(R.color.on_accent) else act.clr(R.color.text_main))
        }
    }

    fun values(): List<Int> = selected.sorted()
}
