package com.lieqijun.autoflow

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.Switch
import android.widget.Toast
import kotlin.math.abs

private const val REQ_IMPORT = 1001
private const val REQ_BATTERY = 1002
private const val REQ_NOTIFICATION = 1003

class MainActivity : Activity() {

    private enum class Screen { RULES, SETTINGS, LOGS }
    private enum class Page { HOME, DETAIL, EDIT }

    private var screen = Screen.RULES
    private var page = Page.HOME

    private var rules: MutableList<Rule> = mutableListOf()
    private var logs: MutableList<LogEntry> = mutableListOf()
    private var ruleAdapter: RuleAdapter? = null

    private var rootAvailable = false
    private var batteryIgnored = true
    private var bootAuto = true
    private var keepAlive = true

    private lateinit var container: FrameLayout
    private lateinit var pageHost: FrameLayout
    private lateinit var edgeSwipe: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        rules = Store.loadRules(this)
        logs = Store.loadLogs(this)
        bootAuto = Store.bootAutoStart(this)
        keepAlive = Store.keepAliveNotification(this)

        container = FrameLayout(this)
        pageHost = FrameLayout(this)
        container.addView(pageHost, FrameLayout.LayoutParams(MP, MP))
        edgeSwipe = buildEdgeSwipe()
        container.addView(
            edgeSwipe,
            FrameLayout.LayoutParams(dp(24), MP).apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL }
        )
        setContentView(container, ViewGroup.LayoutParams(MP, MP))

        applySystemBarAppearance()
        applyWindowInsets()

        showHome()
        refreshEnvironment()
        requestNotificationPermission()

        if (!Store.batteryAsked(this)) {
            Store.markBatteryAsked(this)
            if (!isIgnoringBatteryOptimizations()) requestBatteryOptimization()
        }
        if (Store.masterEnabled(this)) {
            try {
                ServiceControl.start(this)
            } catch (e: Exception) {
                toast("后台服务启动失败：${e.message}")
            }
        }
    }

    /* ------------------------------------------------------------------ */
    /* 侧滑返回                                                             */
    /* ------------------------------------------------------------------ */

    /** 左边缘 24dp 的透明条，向右拖动即返回上一页（系统手势导航同样可用） */
    private fun buildEdgeSwipe(): View {
        val view = View(this)
        var startX = 0f
        var startY = 0f
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - startX
                    val dy = abs(event.rawY - startY)
                    if (dx > dp(64) && dx > dy * 1.5f) {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        goBack()
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }
        return view
    }

    private fun canGoBack(): Boolean = page != Page.HOME || screen == Screen.LOGS

    private fun goBack(): Boolean {
        if (!canGoBack()) return false
        if (page != Page.HOME) {
            showHome()
            return true
        }
        if (screen == Screen.LOGS) {
            screen = Screen.SETTINGS
            showHome()
            return true
        }
        return false
    }

    override fun onBackPressed() {
        if (!goBack()) super.onBackPressed()
    }

    /* ------------------------------------------------------------------ */
    /* 系统栏适配（含 Android 15 强制 edge-to-edge）                          */
    /* ------------------------------------------------------------------ */

    @Suppress("DEPRECATION")
    private fun applySystemBarAppearance() {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val lightMask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (night) 0 else lightMask, lightMask)
        } else {
            val flag = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            val current = window.decorView.systemUiVisibility
            window.decorView.systemUiVisibility = if (night) current and flag.inv() else current or flag
        }
    }

    @Suppress("DEPRECATION")
    private fun applyWindowInsets() {
        container.setOnApplyWindowInsetsListener { view, insets ->
            val left: Int
            val top: Int
            val right: Int
            val bottom: Int
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                left = bars.left
                top = bars.top
                right = bars.right
                bottom = bars.bottom
            } else {
                left = insets.systemWindowInsetLeft
                top = insets.systemWindowInsetTop
                right = insets.systemWindowInsetRight
                bottom = insets.systemWindowInsetBottom
            }
            view.setPadding(left, top, right, bottom)
            insets
        }
    }

    /* ------------------------------------------------------------------ */
    /* 首页                                                                 */
    /* ------------------------------------------------------------------ */

    private fun showHome() {
        page = Page.HOME
        pageHost.removeAllViews()
        pageHost.addView(buildHome(), FrameLayout.LayoutParams(MP, MP))
        edgeSwipe.visibility = if (canGoBack()) View.VISIBLE else View.GONE
    }

    private fun buildHome(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(clr(R.color.bg_page))
        }
        root.addView(buildHeader())
        buildEnvironmentCard()?.let { root.addView(it) }

        val content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(MP, 0, 1f))
        when (screen) {
            Screen.RULES -> content.addView(buildRulesPage(), FrameLayout.LayoutParams(MP, MP))
            Screen.SETTINGS -> content.addView(buildSettingsPage(), FrameLayout.LayoutParams(MP, MP))
            Screen.LOGS -> content.addView(buildLogsPage(), FrameLayout.LayoutParams(MP, MP))
        }

        root.addView(buildBottomNav())
        return root
    }

    private fun buildHeader(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(14), dp(16), dp(10))
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(text("自动化引擎", 20f, clr(R.color.title), bold = true))
        titles.addView(text("AutoFlow · 当 → 如果 → 就", 12f, clr(R.color.text_muted)))
        row.addView(titles, LinearLayout.LayoutParams(0, WC, 1f))
        row.addView(actionButton("+ 新增规则", true, 12f) { openEditor(Rule()) })
        return row
    }

    private fun buildEnvironmentCard(): View? {
        if (rootAvailable && batteryIgnored) return null

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(clr(R.color.amber_panel), 12)
            setPadding(dp(14), dp(12), dp(14), dp(10))
        }
        if (!rootAvailable) {
            card.addView(text("未检测到 Root 权限", 13f, clr(R.color.amber_text), bold = true))
            card.addView(
                text("网络开关和 Shell 命令需要 su 授权，请在 Root 授权弹窗中允许。", 11f, clr(R.color.text_main), lineSpacingDp = 4)
                    .apply { setPadding(0, dp(2), 0, 0) }
            )
            card.addView(linkText("重新检测", clr(R.color.accent), 12f) { refreshEnvironment() })
        }
        if (!batteryIgnored) {
            if (!rootAvailable) card.addView(vspace(6))
            card.addView(text("后台可能被系统清理", 13f, clr(R.color.amber_text), bold = true))
            card.addView(
                text("将本应用加入电池优化白名单，保证条件监听持续生效。", 11f, clr(R.color.text_main), lineSpacingDp = 4)
                    .apply { setPadding(0, dp(2), 0, 0) }
            )
            card.addView(linkText("去设置", clr(R.color.accent), 12f) { requestBatteryOptimization() })
        }

        val wrapper = FrameLayout(this)
        wrapper.setPadding(dp(14), dp(4), dp(14), dp(4))
        wrapper.addView(card, FrameLayout.LayoutParams(MP, WC))
        return wrapper
    }

    private fun buildRulesPage(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, dp(14), 0)
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        head.addView(
            text("规则 · ${rules.size} 条", 14f, clr(R.color.text_main), bold = true),
            LinearLayout.LayoutParams(0, WC, 1f)
        )
        head.addView(text("点规则查看明细", 11f, clr(R.color.text_hint)))
        col.addView(head)

        if (rules.isEmpty()) {
            col.addView(
                text("还没有规则，点右上角新增。", 12f, clr(R.color.text_hint))
                    .apply { setPadding(dp(4), dp(16), 0, 0) }
            )
        } else {
            val list = ListView(this).apply {
                divider = null
                dividerHeight = 0
                clipToPadding = false
                setPadding(0, 0, 0, dp(12))
                selector = ColorDrawable(Color.TRANSPARENT)
                adapter = RuleAdapter()
            }
            ruleAdapter = list.adapter as RuleAdapter
            col.addView(list, LinearLayout.LayoutParams(MP, 0, 1f))
        }
        return col
    }

    private inner class RuleAdapter : BaseAdapter() {
        override fun getCount(): Int = rules.size
        override fun getItem(position: Int): Any? = rules[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View =
            buildRuleItem(rules[position])
    }

    private fun buildRuleItem(rule: Rule): View {
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(5), 0, dp(5))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ripple(roundBg(clr(R.color.surface), 12, 1, clr(R.color.stroke)))
            setPadding(dp(14), dp(12), dp(10), dp(10))
            isClickable = true
            setOnClickListener { showDetail(rule) }
        }

        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        info.addView(text(rule.name, 13.5f, clr(R.color.text_main), bold = true))
        val brief = text(
            rule.brief(),
            11f,
            if (rule.enabled) clr(R.color.text_muted) else clr(R.color.text_hint),
            lineSpacingDp = 3
        ).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(3), 0, 0)
        }
        info.addView(brief)
        card.addView(info, LinearLayout.LayoutParams(0, WC, 1f))

        val side = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        val toggle = Switch(this).apply {
            isChecked = rule.enabled
            setOnCheckedChangeListener { _, checked -> toggleRule(rule, checked) }
        }
        side.addView(toggle)
        side.addView(linkText("删除", clr(R.color.red_text), 11f) { deleteRule(rule) })
        card.addView(side, LinearLayout.LayoutParams(WC, WC))

        wrapper.addView(card, LinearLayout.LayoutParams(MP, WC))
        return wrapper
    }

    private fun toggleRule(rule: Rule, enabled: Boolean) {
        rule.enabled = enabled
        rulesChanged()
        ruleAdapter?.notifyDataSetChanged()
    }

    private fun deleteRule(rule: Rule) {
        rules.removeAll { it.id == rule.id }
        rulesChanged()
        showHome()
    }

    /* ------------------------------------------------------------------ */
    /* 设置                                                                 */
    /* ------------------------------------------------------------------ */

    private fun buildSettingsPage(): View {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, dp(14), dp(16))
        }
        col.addView(
            text("设置", 14f, clr(R.color.text_main), bold = true)
                .apply { setPadding(0, dp(8), 0, dp(8)) }
        )

        val general = cardBox()
        general.addView(
            switchRow("开机自动启动", "设备启动后自动运行规则监听。", bootAuto) { checked ->
                bootAuto = checked
                Store.setBootAutoStart(this, checked)
            }
        )
        general.addView(vspace(12))
        general.addView(
            switchRow(
                "保活通知",
                "显示常驻通知提高后台存活率；关闭后通知消失，但可能被系统清理。",
                keepAlive
            ) { checked ->
                keepAlive = checked
                Store.setKeepAliveNotification(this, checked)
                try {
                    ServiceControl.refresh(this)
                } catch (e: Exception) {
                    toast("通知开关切换失败：${e.message}")
                }
            }
        )
        col.addView(general, LinearLayout.LayoutParams(MP, WC))

        col.addView(
            text("规则数据", 13f, clr(R.color.text_main), bold = true)
                .apply { setPadding(0, dp(16), 0, dp(8)) }
        )
        val data = cardBox()
        data.addView(settingItem("导出规则", "导出为文本并分享") { exportRules() })
        data.addView(settingItem("导入规则", "从文件导入，会覆盖现有规则") { pickImportFile() })
        data.addView(settingItem("日志查看", "查看规则触发与执行记录") { openLogs() })
        col.addView(data, LinearLayout.LayoutParams(MP, WC))

        scroll.addView(col)
        return scroll
    }

    private fun switchRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(text(title, 13f, clr(R.color.text_main)), LinearLayout.LayoutParams(0, WC, 1f))
        row.addView(
            Switch(this).apply {
                isChecked = checked
                setOnCheckedChangeListener { _, value -> onChange(value) }
            }
        )
        box.addView(row)
        box.addView(
            text(desc, 11f, clr(R.color.text_hint), lineSpacingDp = 4)
                .apply { setPadding(0, dp(2), 0, 0) }
        )
        return box
    }

    private fun settingItem(title: String, desc: String, onClick: () -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
            setOnClickListener { onClick() }
            background = ripple(roundBg(Color.TRANSPARENT, 8))
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(text(title, 13f, clr(R.color.text_main)))
        box.addView(text(desc, 11f, clr(R.color.text_hint)).apply { setPadding(0, dp(2), 0, 0) })
        row.addView(box, LinearLayout.LayoutParams(0, WC, 1f))
        row.addView(text("›", 16f, clr(R.color.text_hint)))
        return row
    }

    /* ------------------------------------------------------------------ */
    /* 日志                                                                 */
    /* ------------------------------------------------------------------ */

    private fun openLogs() {
        logs = Store.loadLogs(this)
        screen = Screen.LOGS
        showHome()
    }

    private fun buildLogsPage(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, dp(14), 0)
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        head.addView(linkText("‹ 设置", clr(R.color.accent), 12f) { backToSettings() })
        head.addView(
            text("运行日志 · ${logs.size}", 14f, clr(R.color.text_main), bold = true)
                .apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(0, WC, 1f)
        )
        head.addView(linkText("刷新", clr(R.color.accent), 12f) {
            logs = Store.loadLogs(this)
            showHome()
        })
        head.addView(linkText("清空", clr(R.color.red_text), 12f) {
            Store.clearLogs(this)
            logs = Store.loadLogs(this)
            showHome()
        })
        col.addView(head)

        if (logs.isEmpty()) {
            col.addView(
                text("暂无日志，触发规则后会在这里记录。", 12f, clr(R.color.text_hint))
                    .apply { setPadding(dp(4), dp(16), 0, 0) }
            )
        } else {
            val list = ListView(this).apply {
                divider = null
                dividerHeight = 0
                clipToPadding = false
                setPadding(0, 0, 0, dp(12))
                selector = ColorDrawable(Color.TRANSPARENT)
                adapter = LogAdapter()
            }
            col.addView(list, LinearLayout.LayoutParams(MP, 0, 1f))
        }
        return col
    }

    private fun backToSettings() {
        screen = Screen.SETTINGS
        showHome()
    }

    private inner class LogAdapter : BaseAdapter() {
        override fun getCount(): Int = logs.size
        override fun getItem(position: Int): Any? = logs[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val entry = logs[position]
            val wrapper = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(4), 0, dp(4))
            }
            val card = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                background = roundBg(clr(R.color.surface), 8, 1, clr(R.color.stroke))
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            val head = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            head.addView(
                text(entry.ruleName, 12f, clr(R.color.text_main), bold = true),
                LinearLayout.LayoutParams(0, WC, 1f)
            )
            head.addView(text(formatTime(entry.time), 11f, clr(R.color.text_hint)))
            card.addView(head)
            card.addView(
                text(
                    entry.message,
                    11f,
                    if (entry.success) clr(R.color.green_text) else clr(R.color.red_text),
                    lineSpacingDp = 3
                ).apply { setPadding(0, dp(4), 0, 0) }
            )
            wrapper.addView(card, LinearLayout.LayoutParams(MP, WC))
            return wrapper
        }
    }

    /* ------------------------------------------------------------------ */
    /* 底部导航                                                             */
    /* ------------------------------------------------------------------ */

    private fun buildBottomNav(): View {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(clr(R.color.nav_bg))
        }
        wrap.addView(hairline())
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(6))
        }
        row.addView(
            navItem("规则", screen == Screen.RULES) {
                screen = Screen.RULES
                showHome()
            },
            LinearLayout.LayoutParams(0, WC, 1f)
        )
        row.addView(
            navItem("设置", screen == Screen.SETTINGS) {
                screen = Screen.SETTINGS
                showHome()
            },
            LinearLayout.LayoutParams(0, WC, 1f)
        )
        wrap.addView(row, LinearLayout.LayoutParams(MP, WC))
        return wrap
    }

    private fun navItem(label: String, selected: Boolean, onClick: () -> Unit): View {
        val tint = if (selected) clr(R.color.accent) else clr(R.color.text_hint)
        return text(label, 13f, tint, bold = selected).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(11), 0, dp(11))
            background = ripple(roundBg(Color.TRANSPARENT, 10))
            isClickable = true
            setOnClickListener { onClick() }
        }
    }

    /* ------------------------------------------------------------------ */
    /* 规则明细                                                             */
    /* ------------------------------------------------------------------ */

    private fun showDetail(rule: Rule) {
        page = Page.DETAIL
        pageHost.removeAllViews()
        pageHost.addView(buildDetail(rule), FrameLayout.LayoutParams(MP, MP))
        edgeSwipe.visibility = View.VISIBLE
    }

    private fun buildDetail(rule: Rule): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(clr(R.color.bg_page))
        }
        root.addView(topBar("规则明细") { showHome() })

        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(2), dp(16), dp(16))
        }

        val nameCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(clr(R.color.surface), 12, 1, clr(R.color.stroke))
            setPadding(dp(14), dp(12), dp(10), dp(10))
        }
        val nameInfo = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        nameInfo.addView(text(rule.name, 16f, clr(R.color.text_main), bold = true))
        nameInfo.addView(
            text("重复 · ${rule.schedule.summary()}", 11.5f, clr(R.color.text_muted))
                .apply { setPadding(0, dp(4), 0, 0) }
        )
        nameCard.addView(nameInfo, LinearLayout.LayoutParams(0, WC, 1f))
        nameCard.addView(
            Switch(this).apply {
                isChecked = rule.enabled
                setOnCheckedChangeListener { _, checked ->
                    rule.enabled = checked
                    rulesChanged()
                }
            }
        )
        col.addView(nameCard, LinearLayout.LayoutParams(MP, WC))
        col.addView(vspace(12))

        col.addView(
            panel(
                "当 · 触发事件（任一发生）",
                rule.triggers.map { it.summary() },
                R.color.red_panel,
                R.color.red_text,
                "未设置（状态变化时执行一次）"
            ),
            LinearLayout.LayoutParams(MP, WC)
        )
        col.addView(vspace(10))
        col.addView(
            panel("如果 · 条件成立", rule.conditions.map { it.summary() }, R.color.blue_panel, R.color.blue_text, "无条件"),
            LinearLayout.LayoutParams(MP, WC)
        )
        col.addView(vspace(10))
        col.addView(
            panel("就 · 执行动作", rule.actions.map { it.summary() }, R.color.green_panel, R.color.green_text),
            LinearLayout.LayoutParams(MP, WC)
        )

        scroll.addView(col)
        root.addView(scroll, LinearLayout.LayoutParams(MP, 0, 1f))

        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), dp(8), dp(16), dp(14))
        }
        footer.addView(
            actionButton("编辑规则", true, 14f) { openEditor(rule) },
            LinearLayout.LayoutParams(0, WC, 1f).apply { rightMargin = dp(8) }
        )
        footer.addView(
            actionButton("删除规则", false, 14f) { deleteRule(rule) },
            LinearLayout.LayoutParams(0, WC, 1f)
        )
        root.addView(footer, LinearLayout.LayoutParams(MP, WC))
        return root
    }

    private fun panel(title: String, lines: List<String>, bgRes: Int, titleRes: Int, empty: String = "未设置"): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(clr(bgRes), 8)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        col.addView(text(title, 11f, clr(titleRes), bold = true))
        val body = if (lines.isEmpty()) listOf(empty) else lines
        body.forEach { line ->
            col.addView(
                text(line, 11.5f, clr(R.color.text_main), lineSpacingDp = 4)
                    .apply { setPadding(0, dp(5), 0, 0) }
            )
        }
        return col
    }

    private fun topBar(title: String, onBack: () -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(14), dp(6))
        }
        row.addView(linkText("‹ 返回", clr(R.color.accent), 13f, onBack))
        row.addView(
            text(title, 16f, clr(R.color.title), bold = true)
                .apply { setPadding(dp(4), 0, 0, 0) },
            LinearLayout.LayoutParams(0, WC, 1f)
        )
        return row
    }

    /* ------------------------------------------------------------------ */
    /* 编辑入口                                                             */
    /* ------------------------------------------------------------------ */

    private fun openEditor(rule: Rule) {
        page = Page.EDIT
        pageHost.removeAllViews()
        val editor = EditorPage(this, rule, onSave = { saved ->
            upsertRule(saved)
            showHome()
        }, onCancel = { showHome() })
        pageHost.addView(editor.build(), FrameLayout.LayoutParams(MP, MP))
        edgeSwipe.visibility = View.VISIBLE
    }

    private fun upsertRule(rule: Rule) {
        val index = rules.indexOfFirst { it.id == rule.id }
        if (index >= 0) rules[index] = rule else rules.add(rule)
        rulesChanged()
    }

    /** 规则有变化：落盘 + 通知服务重排闹钟、刷新通知 */
    private fun rulesChanged() {
        Store.saveRules(this, rules)
        runCatching { ServiceControl.refresh(this) }
    }

    /* ------------------------------------------------------------------ */
    /* 环境检测与系统交互                                                     */
    /* ------------------------------------------------------------------ */

    private fun refreshEnvironment() {
        Thread {
            val root = RootShell.isRootAvailable()
            val battery = isIgnoringBatteryOptimizations()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                rootAvailable = root
                batteryIgnored = battery
                if (page == Page.HOME) showHome()
            }
        }.start()
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val power = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return power.isIgnoringBatteryOptimizations(packageName)
    }

    private fun requestBatteryOptimization() {
        val intent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName")
        )
        try {
            startActivityForResult(intent, REQ_BATTERY)
        } catch (e: Exception) {
            try {
                startActivityForResult(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), REQ_BATTERY)
            } catch (e2: Exception) {
                toast("无法打开电池优化设置")
            }
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATION)
    }

    private fun pickImportFile() {
        try {
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).apply { type = "*/*" }, REQ_IMPORT)
        } catch (e: Exception) {
            toast("无法打开文件选择器：${e.message}")
        }
    }

    private fun exportRules() {
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, Store.exportRules(this@MainActivity))
            }
            startActivity(Intent.createChooser(intent, "导出规则"))
        } catch (e: Exception) {
            toast("导出失败：${e.message}")
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_IMPORT -> {
                val uri = data?.data
                if (resultCode == Activity.RESULT_OK && uri != null) importRules(uri)
            }
            REQ_BATTERY -> {
                batteryIgnored = isIgnoringBatteryOptimizations()
                if (page == Page.HOME) showHome()
            }
        }
    }

    private fun importRules(uri: Uri) {
        try {
            contentResolver.openInputStream(uri)?.use { input ->
                val json = input.bufferedReader().use { it.readText() }
                val count = Store.importRules(this, json)
                rules = Store.loadRules(this)
                showHome()
                toast("已导入 $count 条规则")
            }
        } catch (e: Exception) {
            toast("导入失败：${e.message}")
        }
    }

    internal fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
