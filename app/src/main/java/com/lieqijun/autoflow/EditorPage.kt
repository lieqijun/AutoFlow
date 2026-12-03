package com.lieqijun.autoflow

import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/* ------------------------------------------------------------------ */
/* 规则编辑页                                                          */
/*                                                                     */
/* 没有额外参数的项目（Wi-Fi 连接、关闭数据…）点一下筹码就直接加进列表，    */
/* 只有确实需要输入或选择的（SSID、时间、应用、Shell…）才弹窗。            */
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
    private var schedule = initial.schedule

    private lateinit var nameInput: TextView
    private lateinit var scheduleValue: TextView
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

        val scroll = android.widget.ScrollView(act)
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

        /* 启用 + 重复 */
        val metaCard = act.cardBox()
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
        metaCard.addView(enableRow)

        metaCard.addView(act.vspace(10))
        val scheduleRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        scheduleRow.addView(
            act.text("重复", 13f, act.clr(R.color.text_main)),
            LinearLayout.LayoutParams(0, WC, 1f)
        )
        scheduleValue = act.text(schedule.summary(), 13f, act.clr(R.color.accent))
        scheduleRow.addView(scheduleValue)
        scheduleRow.addView(
            act.linkText("修改", act.clr(R.color.accent), 13f) { editSchedule() },
            LinearLayout.LayoutParams(WC, WC)
        )
        metaCard.addView(scheduleRow)
        metaCard.addView(
            act.text("对整条规则生效：每天、指定星期，或只执行一次。", 11f, act.clr(R.color.text_hint))
                .apply { setPadding(0, act.dp(4), 0, 0) }
        )
        form.addView(metaCard, LinearLayout.LayoutParams(MP, WC).apply { topMargin = act.dp(10) })

        /* 触发事件 */
        triggerTitle = sectionTitle("当 · 触发事件（${triggers.size}）", R.color.red_text)
        form.addView(triggerTitle)
        form.addView(hintText("任一事件发生即触发；不认识的项目直接点下方按钮添加。"))
        triggerBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        form.addView(triggerBox, LinearLayout.LayoutParams(MP, WC))
        form.addView(
            chipRow(
                listOf(
                    "Wi-Fi 连接" to { addTrigger(Trigger.WifiConnected) },
                    "Wi-Fi 断开" to { addTrigger(Trigger.WifiDisconnected) },
                    "数据连接" to { addTrigger(Trigger.DataConnected) },
                    "数据断开" to { addTrigger(Trigger.DataDisconnected) },
                    "指定 SSID" to { newSsidTrigger() },
                    "每天到点" to { newTimeTrigger() }
                )
            ),
            LinearLayout.LayoutParams(MP, WC)
        )

        /* 条件 */
        conditionTitle = sectionTitle("如果 · 条件成立（${conditions.size}）", R.color.blue_text)
        form.addView(conditionTitle)
        form.addView(hintText("触发后需同时满足以下条件才执行，可留空。"))
        conditionBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        form.addView(conditionBox, LinearLayout.LayoutParams(MP, WC))
        form.addView(
            chipRow(
                listOf(
                    "Wi-Fi 已连接" to { addCondition(Condition.WifiState("connected")) },
                    "Wi-Fi 已断开" to { addCondition(Condition.WifiState("disconnected")) },
                    "数据已开启" to { addCondition(Condition.DataState("on")) },
                    "数据已关闭" to { addCondition(Condition.DataState("off")) },
                    "指定 SSID" to { newSsidCondition() },
                    "时间段" to { newTimeCondition() }
                )
            ),
            LinearLayout.LayoutParams(MP, WC)
        )

        /* 动作 */
        actionTitle = sectionTitle("就 · 执行动作（${actions.size}）", R.color.green_text)
        form.addView(actionTitle)
        form.addView(hintText("自上而下依次执行，需要停顿就加一个「延时」。"))
        actionBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        form.addView(actionBox, LinearLayout.LayoutParams(MP, WC))
        form.addView(
            chipRow(
                listOf(
                    "开启 Wi-Fi" to { addAction(Action.Wifi(true)) },
                    "关闭 Wi-Fi" to { addAction(Action.Wifi(false)) },
                    "打开数据" to { addAction(Action.Data(true)) },
                    "关闭数据" to { addAction(Action.Data(false)) },
                    "应用开关" to { newAppAction() },
                    "延时" to { newDelayAction() },
                    "Shell" to { newShellAction() }
                )
            ),
            LinearLayout.LayoutParams(MP, WC)
        )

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
            row.addView(
                act.chipButton(item.first) { item.second() },
                LinearLayout.LayoutParams(WC, WC).apply { rightMargin = act.dp(6) }
            )
        }
        hsv.addView(row)
        return hsv
    }

    /* ---------------- 增删改 ---------------- */

    private fun addTrigger(trigger: Trigger) {
        if (triggers.contains(trigger)) {
            act.toast("这条触发已经有了")
            return
        }
        triggers.add(trigger)
        renderAll()
    }

    private fun addCondition(condition: Condition) {
        // Wi-Fi / 数据状态互斥，避免同时要求连接和断开
        if (condition is Condition.WifiState) conditions.removeAll { it is Condition.WifiState }
        if (condition is Condition.DataState) conditions.removeAll { it is Condition.DataState }
        if (conditions.contains(condition)) {
            act.toast("这个条件已经有了")
            return
        }
        conditions.add(condition)
        renderAll()
    }

    private fun addAction(action: Action) {
        actions.add(action)
        renderAll()
    }

    private fun newSsidTrigger() {
        SsidDialog(act, "连接到指定 SSID", "", null) { ssid, _ ->
            addTrigger(Trigger.SsidConnected(ssid))
        }.show()
    }

    private fun newTimeTrigger() {
        TimePointDialog(act, "每天几点触发", "08:00:00") { time ->
            addTrigger(Trigger.TimeAt(time))
        }.show()
    }

    private fun newSsidCondition() {
        SsidDialog(act, "SSID 条件", "", listOf("is" to "是", "is_not" to "不是")) { ssid, mode ->
            addCondition(Condition.Ssid(ssid, mode))
        }.show()
    }

    private fun newTimeCondition() {
        TimeRangeDialog(act, "07:00:00", "20:00:00") { start, end ->
            addCondition(Condition.Time(start, end))
        }.show()
    }

    private fun newAppAction() {
        AppActionDialog(act, Action.App()) { addAction(it) }.show()
    }

    private fun newDelayAction() {
        DelayDialog(act, 3) { addAction(Action.Delay(it)) }.show()
    }

    private fun newShellAction() {
        ShellDialog(act, Action.Shell("")) { addAction(it) }.show()
    }

    private fun editSchedule() {
        ScheduleDialog(act, schedule) { result ->
            schedule = result
            scheduleValue.text = schedule.summary()
        }.show()
    }

    private fun editTrigger(index: Int) {
        val current = triggers.getOrNull(index) ?: return
        when (current) {
            is Trigger.SsidConnected -> SsidDialog(act, "连接到指定 SSID", current.ssid, null) { ssid, _ ->
                triggers[index] = Trigger.SsidConnected(ssid)
                renderAll()
            }.show()

            is Trigger.TimeAt -> TimePointDialog(act, "每天几点触发", current.time) { time ->
                triggers[index] = Trigger.TimeAt(time)
                renderAll()
            }.show()

            else -> act.toast("这个触发没有可调参数，删除后重新点选即可")
        }
    }

    private fun editCondition(index: Int) {
        val current = conditions.getOrNull(index) ?: return
        when (current) {
            is Condition.WifiState -> {
                conditions[index] = Condition.WifiState(
                    if (current.expected == "connected") "disconnected" else "connected"
                )
                renderAll()
            }

            is Condition.DataState -> {
                conditions[index] = Condition.DataState(
                    if (current.expected == "on") "off" else "on"
                )
                renderAll()
            }

            is Condition.Ssid -> SsidDialog(
                act,
                "SSID 条件",
                current.ssid,
                listOf("is" to "是", "is_not" to "不是"),
                current.mode
            ) { ssid, mode ->
                conditions[index] = Condition.Ssid(ssid, mode)
                renderAll()
            }.show()

            is Condition.Time -> TimeRangeDialog(act, current.start, current.end) { start, end ->
                conditions[index] = Condition.Time(start, end)
                renderAll()
            }.show()
        }
    }

    private fun editAction(index: Int) {
        val current = actions.getOrNull(index) ?: return
        when (current) {
            is Action.Wifi -> {
                actions[index] = Action.Wifi(!current.enable)
                renderAll()
            }

            is Action.Data -> {
                actions[index] = Action.Data(!current.enable)
                renderAll()
            }

            is Action.App -> AppActionDialog(act, current) {
                actions[index] = it
                renderAll()
            }.show()

            is Action.Delay -> DelayDialog(act, current.seconds) {
                actions[index] = Action.Delay(it)
                renderAll()
            }.show()

            is Action.Shell -> ShellDialog(act, current) {
                actions[index] = it
                renderAll()
            }.show()
        }
    }

    private fun renderAll() {
        if (!::triggerBox.isInitialized) return
        triggerTitle.text = "当 · 触发事件（${triggers.size}）"
        conditionTitle.text = "如果 · 条件成立（${conditions.size}）"
        actionTitle.text = "就 · 执行动作（${actions.size}）"

        renderItemBox(
            triggerBox,
            triggers.map { it.summary() },
            R.color.red_panel,
            canEdit = { triggers[it] is Trigger.SsidConnected || triggers[it] is Trigger.TimeAt },
            onEdit = { editTrigger(it) },
            onDelete = {
                triggers.removeAt(it)
                renderAll()
            }
        )
        renderItemBox(
            conditionBox,
            conditions.map { it.summary() },
            R.color.blue_panel,
            canEdit = { true },
            onEdit = { editCondition(it) },
            onDelete = {
                conditions.removeAt(it)
                renderAll()
            }
        )
        renderItemBox(
            actionBox,
            actions.map { it.summary() },
            R.color.green_panel,
            canEdit = { true },
            onEdit = { editAction(it) },
            onDelete = {
                actions.removeAt(it)
                renderAll()
            },
            numbered = true
        )
    }

    private fun renderItemBox(
        box: LinearLayout,
        lines: List<String>,
        panelColorRes: Int,
        canEdit: (Int) -> Boolean,
        onEdit: (Int) -> Unit,
        onDelete: (Int) -> Unit,
        numbered: Boolean = false
    ) {
        box.removeAllViews()
        lines.forEachIndexed { index, line ->
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = act.roundBg(act.clr(panelColorRes), 8)
                setPadding(act.dp(12), act.dp(3), act.dp(3), act.dp(3))
            }
            val label = if (numbered) "${index + 1}. $line" else line
            row.addView(
                act.text(label, 12f, act.clr(R.color.text_main)),
                LinearLayout.LayoutParams(0, WC, 1f)
            )
            if (canEdit(index)) {
                row.addView(act.linkText("编辑", act.clr(R.color.accent), 12f) { onEdit(index) })
            }
            row.addView(act.linkText("删除", act.clr(R.color.red_text), 12f) { onDelete(index) })
            box.addView(row, LinearLayout.LayoutParams(MP, WC).apply { topMargin = act.dp(6) })
        }
    }

    private fun save() {
        onSave(
            Rule(
                id = initial.id,
                name = nameInput.text.toString().trim().ifBlank { "新规则" },
                enabled = enabled,
                schedule = schedule,
                triggers = triggers.toMutableList(),
                conditions = conditions.toMutableList(),
                actions = actions.toMutableList()
            )
        )
    }
}
