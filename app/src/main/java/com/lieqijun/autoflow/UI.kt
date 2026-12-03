@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.lieqijun.autoflow

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Screen { RULES, SETTINGS, LOGS }

private val PageBackground = Color(0xFFFAFAF8)
private val TextMain = Color(0xFF2C2C2A)
private val TextMuted = Color(0xFF5F5E5A)
private val TextHint = Color(0xFF888780)
private val BluePanel = Color(0xFFE6F1FB)
private val BlueText = Color(0xFF185FA5)
private val GreenPanel = Color(0xFFE1F5EE)
private val GreenText = Color(0xFF0F6E56)
private val AmberPanel = Color(0xFFFAEEDA)
private val AmberText = Color(0xFF854F0B)
private val RedText = Color(0xFFA32D2D)

@Composable
fun AutoFlowApp() {
    val context = LocalContext.current
    var rules by remember { mutableStateOf(Store.loadRules(context)) }
    var logs by remember { mutableStateOf(Store.loadLogs(context)) }
    var screen by remember { mutableStateOf(Screen.RULES) }
    var viewingRule by remember { mutableStateOf<Rule?>(null) }
    var editingRule by remember { mutableStateOf<Rule?>(null) }
    var rootAvailable by remember { mutableStateOf(false) }
    var rootCheck by remember { mutableIntStateOf(0) }
    var batteryIgnored by remember { mutableStateOf(true) }
    var bootAuto by remember { mutableStateOf(Store.bootAutoStart(context)) }
    var keepAlive by remember { mutableStateOf(Store.keepAliveNotification(context)) }

    LaunchedEffect(rootCheck) {
        rootAvailable = RootShell.isRootAvailable()
        batteryIgnored = isIgnoringBatteryOptimizations(context)
    }

    val batteryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        batteryIgnored = isIgnoringBatteryOptimizations(context)
        rootCheck++
    }
    fun requestBattery() {
        try {
            batteryLauncher.launch(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERIES_OPTIMIZATIONS,
                    Uri.parse("package:${context.packageName}")
                )
            )
        } catch (e: Exception) {
            batteryLauncher.launch(Intent(Settings.ACTION_IGNORE_BATTERIES_OPTIMIZATIONS_SETTINGS))
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val json = input.bufferedReader().use { it.readText() }
                val count = Store.importRules(context, json)
                rules = Store.loadRules(context)
                Toast.makeText(context, "已导入 $count 条规则", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(context, "导入失败：${e.message}", Toast.LENGTH_LONG).show()
        }
    }
    fun exportRules() {
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, Store.exportRules(context))
            }
            context.startActivity(Intent.createChooser(intent, "导出规则"))
        } catch (e: Exception) {
            Toast.makeText(context, "导出失败：${e.message}", Toast.LENGTH_LONG).show()
        }
    }
    LaunchedEffect(Unit) {
        if (!Store.batteryAsked(context)) {
            Store.markBatteryAsked(context)
            if (!isIgnoringBatteryOptimizations(context)) requestBattery()
        }
        if (Store.masterEnabled(context)) {
            try {
                ServiceControl.start(context)
            } catch (e: Exception) {
                Toast.makeText(context, "后台服务启动失败：${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    LaunchedEffect(screen) {
        if (screen == Screen.LOGS) logs = Store.loadLogs(context)
    }

    fun persistRules(next: List<Rule>) {
        rules = next.toMutableList()
        Store.saveRules(context, next)
    }

    fun persistRule(rule: Rule) {
        val next = rules.toMutableList()
        val index = next.indexOfFirst { it.id == rule.id }
        if (index >= 0) next[index] = rule else next.add(rule)
        persistRules(next)
    }

    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = BlueText,
            onPrimary = Color.White,
            secondary = GreenText,
            background = PageBackground,
            onBackground = TextMain,
            surface = Color.White,
            onSurface = TextMain
        )
    ) {
        when {
            editingRule != null -> RuleEditor(
                initial = editingRule!!,
                onSave = { rule ->
                    persistRule(rule)
                    if (viewingRule?.id == rule.id) viewingRule = rule
                    editingRule = null
                },
                onCancel = { editingRule = null }
            )
            viewingRule != null -> RuleDetail(
                rule = viewingRule!!,
                onBack = { viewingRule = null },
                onEdit = { editingRule = viewingRule },
                onDelete = {
                    persistRules(rules.filter { it.id != viewingRule!!.id })
                    viewingRule = null
                },
                onToggle = { enabled ->
                    val changed = viewingRule!!.copy(enabled = enabled)
                    persistRule(changed)
                    viewingRule = changed
                }
            )
            else -> Scaffold(
                containerColor = PageBackground,
                bottomBar = {
                    NavigationBar(containerColor = Color.White) {
                        NavigationBarItem(
                            selected = screen == Screen.RULES,
                            onClick = { screen = Screen.RULES },
                            icon = { Text("规") },
                            label = { Text("规则") }
                        )
                        NavigationBarItem(
                            selected = screen == Screen.SETTINGS,
                            onClick = { screen = Screen.SETTINGS },
                            icon = { Text("设") },
                            label = { Text("设置") }
                        )
                    }
                }
            ) { innerPadding ->
                Column(
                    Modifier
                        .padding(innerPadding)
                        .fillMaxSize()
                        .background(PageBackground)
                ) {
                    Header(onAdd = { viewingRule = null; editingRule = Rule() })
                    EnvironmentCard(
                        rootAvailable = rootAvailable,
                        batteryIgnored = batteryIgnored,
                        onRetry = { rootCheck++ },
                        onRequestBattery = { requestBattery() }
                    )
                    when (screen) {
                        Screen.RULES -> RuleList(
                            rules = rules,
                            onOpen = { viewingRule = it },
                            onDelete = { rule ->
                                persistRules(rules.filter { it.id != rule.id })
                            },
                            onToggle = { rule, enabled -> persistRule(rule.copy(enabled = enabled)) }
                        )
                        Screen.SETTINGS -> SettingsScreen(
                            bootAuto = bootAuto,
                            keepAlive = keepAlive,
                            onBootChange = { enabled ->
                                bootAuto = enabled
                                Store.setBootAutoStart(context, enabled)
                            },
                            onKeepAliveChange = { enabled ->
                                keepAlive = enabled
                                Store.setKeepAliveNotification(context, enabled)
                                try {
                                    ServiceControl.refresh(context)
                                } catch (e: Exception) {
                                    Toast.makeText(context, "通知开关切换失败：${e.message}", Toast.LENGTH_LONG).show()
                                }
                            },
                            onExport = { exportRules() },
                            onImport = { importLauncher.launch("*/*") },
                            onOpenLogs = { screen = Screen.LOGS }
                        )
                        Screen.LOGS -> LogsList(
                            logs = logs,
                            onBack = { screen = Screen.SETTINGS },
                            onClear = {
                                Store.clearLogs(context)
                                logs = Store.loadLogs(context)
                            },
                            onRefresh = { logs = Store.loadLogs(context) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(onAdd: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text("自动化引擎", fontSize = 20.sp, fontWeight = FontWeight.Medium, color = Color(0xFF26215C))
            Text("AutoFlow · 当 → 如果 → 就", fontSize = 12.sp, color = TextMuted)
        }
        Button(onClick = onAdd) { Text("+ 新增规则", fontSize = 12.sp) }
    }
}

@Composable
private fun EnvironmentCard(
    rootAvailable: Boolean,
    batteryIgnored: Boolean,
    onRetry: () -> Unit,
    onRequestBattery: () -> Unit
) {
    if (rootAvailable && batteryIgnored) return
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = AmberPanel),
        shape = RoundedCornerShape(12.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            if (!rootAvailable) {
                Text("未检测到 Root 权限", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = AmberText)
                Text(
                    "网络开关和 Shell 命令需要 su 授权。请在 Root 授权弹窗中允许。",
                    fontSize = 11.sp,
                    color = TextMain,
                    lineHeight = 16.sp
                )
                TextButton(onClick = onRetry) { Text("重新检测", fontSize = 12.sp) }
            }
            if (!batteryIgnored) {
                Text("后台可能被系统清理", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = AmberText)
                Text("将本应用加入电池优化白名单，保证条件监听持续生效。", fontSize = 11.sp, color = TextMain)
                TextButton(onClick = onRequestBattery) { Text("去设置", fontSize = 12.sp) }
            }
        }
    }
}

@Composable
private fun RuleList(
    rules: List<Rule>,
    onOpen: (Rule) -> Unit,
    onDelete: (Rule) -> Unit,
    onToggle: (Rule, Boolean) -> Unit
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("规则 · ${rules.size} 条", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextMain)
            Text("点规则查看明细", fontSize = 11.sp, color = TextHint)
        }
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            items(rules) { rule ->
                RuleCard(
                    rule = rule,
                    onOpen = { onOpen(rule) },
                    onToggle = { enabled -> onToggle(rule, enabled) },
                    onDelete = { onDelete(rule) }
                )
            }
            if (rules.isEmpty()) {
                item { Text("还没有规则，点右上角新增。", fontSize = 12.sp, color = TextHint, modifier = Modifier.padding(16.dp)) }
            }
        }
    }
}

@Composable
private fun RuleCard(
    rule: Rule,
    onOpen: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .clickable { onOpen() }
            ) {
                Text(rule.name, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextMain)
                Spacer(Modifier.height(3.dp))
                Text(
                    rule.brief(),
                    fontSize = 11.sp,
                    color = if (rule.enabled) TextMuted else TextHint,
                    lineHeight = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Switch(checked = rule.enabled, onCheckedChange = onToggle)
                TextButton(onClick = onDelete) { Text("删除", fontSize = 11.sp, color = RedText) }
            }
        }
    }
}

@Composable
private fun RuleDetail(
    rule: Rule,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggle: (Boolean) -> Unit
) {
    Column(Modifier.fillMaxSize().background(PageBackground)) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("‹ 返回") }
            Text(
                "规则明细",
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFF26215C),
                modifier = Modifier.weight(1f)
            )
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Row(
                    Modifier.padding(14.dp).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(rule.name, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = TextMain, modifier = Modifier.weight(1f))
                    Switch(checked = rule.enabled, onCheckedChange = onToggle)
                }
            }
            Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MiniPanel(
                    title = "当 · 触发事件（任一发生）",
                    lines = rule.triggers.map { it.summary() },
                    background = Color(0xFFFCEBEB),
                    titleColor = RedText,
                    emptyText = "未设置（每次检查）",
                    modifier = Modifier.fillMaxWidth()
                )
                MiniPanel(
                    title = "如果 · 条件成立",
                    lines = rule.conditions.map { it.summary() },
                    background = BluePanel,
                    titleColor = BlueText,
                    emptyText = "无条件",
                    modifier = Modifier.fillMaxWidth()
                )
                MiniPanel(
                    title = "就 · 执行动作",
                    lines = rule.actions.map { it.summary() },
                    background = GreenPanel,
                    titleColor = GreenText,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(16.dp))
        }
        Row(Modifier.fillMaxWidth().padding(16.dp)) {
            Button(onClick = onEdit, modifier = Modifier.weight(1f)) { Text("编辑规则") }
            Spacer(Modifier.width(10.dp))
            OutlinedButton(onClick = onDelete, modifier = Modifier.weight(1f)) {
                Text("删除规则", color = RedText)
            }
        }
    }
}

@Composable
private fun MiniPanel(
    title: String,
    lines: List<String>,
    background: Color,
    titleColor: Color,
    emptyText: String = "未设置",
    modifier: Modifier = Modifier
) {
    Column(
        modifier
            .background(background, RoundedCornerShape(8.dp))
            .padding(10.dp)
    ) {
        Text(title, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = titleColor)
        Spacer(Modifier.height(6.dp))
        val display = if (lines.isEmpty()) listOf(emptyText) else lines
        display.forEach {
            Text(it, fontSize = 11.sp, color = TextMain, lineHeight = 16.sp)
        }
    }
}

@Composable
private fun SettingsScreen(
    bootAuto: Boolean,
    keepAlive: Boolean,
    onBootChange: (Boolean) -> Unit,
    onKeepAliveChange: (Boolean) -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onOpenLogs: () -> Unit
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp)
    ) {
        Text("设置", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextMain, modifier = Modifier.padding(vertical = 8.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(Modifier.padding(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("开机自动启动", fontSize = 13.sp, color = TextMain, modifier = Modifier.weight(1f))
                    Switch(checked = bootAuto, onCheckedChange = onBootChange)
                }
                Text("设备启动后自动运行规则监听。", fontSize = 11.sp, color = TextHint)
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("保活通知", fontSize = 13.sp, color = TextMain, modifier = Modifier.weight(1f))
                    Switch(checked = keepAlive, onCheckedChange = onKeepAliveChange)
                }
                Text("显示常驻通知以提高后台存活率；关闭后通知消失，但可能被系统清理。", fontSize = 11.sp, color = TextHint, lineHeight = 16.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("规则数据", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextMain)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                SettingItem("导出规则", "导出为文本并分享", onExport)
                SettingItem("导入规则", "从文件导入，会覆盖现有规则", onImport)
                SettingItem("日志查看", "查看规则触发与执行记录", onOpenLogs)
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SettingItem(label: String, hint: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 13.sp, color = TextMain)
            Text(hint, fontSize = 11.sp, color = TextHint)
        }
        Text("›", fontSize = 14.sp, color = TextHint)
    }
}

@Composable
private fun LogsList(logs: List<LogEntry>, onBack: () -> Unit, onClear: () -> Unit, onRefresh: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("‹ 设置", fontSize = 12.sp) }
            Text("运行日志 · ${logs.size}", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextMain)
            Row {
                TextButton(onClick = onRefresh) { Text("刷新", fontSize = 12.sp) }
                TextButton(onClick = onClear) { Text("清空", fontSize = 12.sp, color = RedText) }
            }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(logs) { entry ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(entry.ruleName, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = TextMain)
                            Text(formatTime(entry.time), fontSize = 11.sp, color = TextHint)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            entry.message,
                            fontSize = 11.sp,
                            color = if (entry.success) GreenText else RedText,
                            lineHeight = 16.sp
                        )
                    }
                }
            }
            if (logs.isEmpty()) {
                item { Text("暂无日志。触发规则后会在这里记录。", fontSize = 12.sp, color = TextHint, modifier = Modifier.padding(16.dp)) }
            }
        }
    }
}

@Composable
fun RuleEditor(initial: Rule, onSave: (Rule) -> Unit, onCancel: () -> Unit) {
    var name by remember { mutableStateOf(initial.name) }
    var enabled by remember { mutableStateOf(initial.enabled) }
    val triggers = remember { mutableStateListOf<Trigger>().apply { addAll(initial.triggers) } }
    val conditions = remember { mutableStateListOf<Condition>().apply { addAll(initial.conditions) } }
    val actions = remember { mutableStateListOf<Action>().apply { addAll(initial.actions) } }

    var triggerDraft by remember { mutableStateOf<Trigger?>(null) }
    var triggerIndex by remember { mutableIntStateOf(-1) }
    var conditionDraft by remember { mutableStateOf<Condition?>(null) }
    var conditionIndex by remember { mutableIntStateOf(-1) }
    var actionDraft by remember { mutableStateOf<Action?>(null) }
    var actionIndex by remember { mutableIntStateOf(-1) }

    Column(Modifier.fillMaxSize().background(PageBackground)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("编辑规则", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Color(0xFF26215C), modifier = Modifier.weight(1f))
            TextButton(onClick = onCancel) { Text("取消") }
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("规则名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("启用", fontSize = 13.sp, color = TextMain, modifier = Modifier.weight(1f))
                Switch(checked = enabled, onCheckedChange = { enabled = it })
            }

            Spacer(Modifier.height(18.dp))
            Text("当 · 触发事件（${triggers.size}）", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = RedText)
            Text("任一事件发生即触发；留空则每次检查时评估。", fontSize = 11.sp, color = TextHint)
            triggers.forEachIndexed { index, trigger ->
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Color(0xFFFCEBEB), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(trigger.summary(), fontSize = 12.sp, color = TextMain, modifier = Modifier.weight(1f))
                    TextButton(onClick = { triggerIndex = index; triggerDraft = trigger }) { Text("编辑") }
                    TextButton(onClick = { triggers.removeAt(index) }) { Text("删除", color = RedText) }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row {
                SmallAddButton("Wi-Fi 连接") { triggerIndex = -1; triggerDraft = Trigger.WifiConnected }
                SmallAddButton("Wi-Fi 断开") { triggerIndex = -1; triggerDraft = Trigger.WifiDisconnected }
                SmallAddButton("数据连接") { triggerIndex = -1; triggerDraft = Trigger.DataConnected }
                SmallAddButton("数据断开") { triggerIndex = -1; triggerDraft = Trigger.DataDisconnected }
                SmallAddButton("连接指定 SSID") { triggerIndex = -1; triggerDraft = Trigger.SsidConnected("") }
            }
            Row {
                SmallAddButton("单点定时") { triggerIndex = -1; triggerDraft = Trigger.TimeAt() }
            }

            Spacer(Modifier.height(18.dp))
            Text("如果 · 条件成立（${conditions.size}）", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = BlueText)
            Text("触发后需满足以下条件才执行。", fontSize = 11.sp, color = TextHint)
            conditions.forEachIndexed { index, condition ->
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(BluePanel, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(condition.summary(), fontSize = 12.sp, color = TextMain, modifier = Modifier.weight(1f))
                    TextButton(onClick = { conditionIndex = index; conditionDraft = condition }) { Text("编辑") }
                    TextButton(onClick = { conditions.removeAt(index) }) { Text("删除", color = RedText) }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("添加条件（可留空）", fontSize = 12.sp, color = TextMuted)
            Row {
                SmallAddButton("Wi-Fi 状态") { conditionIndex = -1; conditionDraft = Condition.WifiState() }
                SmallAddButton("SSID") { conditionIndex = -1; conditionDraft = Condition.Ssid("") }
                SmallAddButton("数据") { conditionIndex = -1; conditionDraft = Condition.DataState() }
                SmallAddButton("时间段") { conditionIndex = -1; conditionDraft = Condition.Time() }
            }

            Spacer(Modifier.height(18.dp))
            Text("就 · 执行动作（${actions.size}）", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = GreenText)
            actions.forEachIndexed { index, action ->
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(GreenPanel, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(action.summary(), fontSize = 12.sp, color = TextMain, modifier = Modifier.weight(1f))
                    TextButton(onClick = { actionIndex = index; actionDraft = action }) { Text("编辑") }
                    TextButton(onClick = { actions.removeAt(index) }) { Text("删除", color = RedText) }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("添加动作", fontSize = 12.sp, color = TextMuted)
            Row {
                SmallAddButton("Wi-Fi 开关") { actionIndex = -1; actionDraft = Action.Wifi(true) }
                SmallAddButton("数据开关") { actionIndex = -1; actionDraft = Action.Data(true) }
            }
            Row {
                SmallAddButton("打开应用") { actionIndex = -1; actionDraft = Action.LaunchApp("") }
                SmallAddButton("Shell 命令") { actionIndex = -1; actionDraft = Action.Shell("") }
            }
            Spacer(Modifier.height(16.dp))
        }
        Row(Modifier.fillMaxWidth().padding(16.dp)) {
            Button(
                onClick = {
                    val saved = Rule(
                        id = initial.id,
                        name = name.ifBlank { "新规则" },
                        enabled = enabled,
                        triggers = triggers.toMutableList(),
                        conditions = conditions.toMutableList(),
                        actions = actions.toMutableList()
                    )
                    onSave(saved)
                },
                modifier = Modifier.weight(1f)
            ) { Text("保存规则") }
        }
    }

    triggerDraft?.let { draft ->
        TriggerDialog(
            initial = draft,
            onSave = { result ->
                if (triggerIndex >= 0 && triggerIndex < triggers.size) triggers[triggerIndex] = result
                else triggers.add(result)
                triggerDraft = null
            },
            onDismiss = { triggerDraft = null }
        )
    }
    conditionDraft?.let { draft ->
        ConditionDialog(
            initial = draft,
            onSave = { result ->
                if (conditionIndex >= 0 && conditionIndex < conditions.size) conditions[conditionIndex] = result
                else conditions.add(result)
                conditionDraft = null
            },
            onDismiss = { conditionDraft = null }
        )
    }
    actionDraft?.let { draft ->
        ActionDialog(
            initial = draft,
            onSave = { result ->
                if (actionIndex >= 0 && actionIndex < actions.size) actions[actionIndex] = result
                else actions.add(result)
                actionDraft = null
            },
            onDismiss = { actionDraft = null }
        )
    }
}

@Composable
private fun SmallAddButton(label: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.padding(end = 6.dp)) {
        Text(label, fontSize = 11.sp)
    }
}

@Composable
private fun TriggerDialog(initial: Trigger, onSave: (Trigger) -> Unit, onDismiss: () -> Unit) {
    fun typeOf(t: Trigger) = when (t) {
        is Trigger.WifiConnected -> "wifi_connected"
        is Trigger.WifiDisconnected -> "wifi_disconnected"
        is Trigger.DataConnected -> "data_connected"
        is Trigger.DataDisconnected -> "data_disconnected"
        is Trigger.SsidConnected -> "ssid_connected"
        is Trigger.TimeAt -> "time_at"
    }

    var type by remember { mutableStateOf(typeOf(initial)) }
    var ssid by remember { mutableStateOf(if (initial is Trigger.SsidConnected) initial.ssid else "") }
    var timeMode by remember { mutableStateOf(if (initial is Trigger.TimeAt) initial.mode else "daily") }
    var timeText by remember { mutableStateOf(if (initial is Trigger.TimeAt) initial.time else "08:00") }
    var onceText by remember {
        mutableStateOf(if (initial is Trigger.TimeAt && initial.at > 0) formatDateTime(initial.at) else "")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("当 · 触发事件") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                listOf(
                    "wifi_connected" to "Wi-Fi 已连接",
                    "wifi_disconnected" to "Wi-Fi 已断开",
                    "data_connected" to "移动数据已连接",
                    "data_disconnected" to "移动数据已断开",
                    "ssid_connected" to "连接到指定 SSID",
                    "time_at" to "单点定时"
                ).forEach { (value, label) ->
                    FilterChip(selected = type == value, onClick = { type = value }, label = { Text(label) })
                }
                if (type == "ssid_connected") {
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = ssid,
                        onValueChange = { ssid = it },
                        label = { Text("SSID 名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (type == "time_at") {
                    Spacer(Modifier.height(12.dp))
                    Row {
                        FilterChip(selected = timeMode == "daily", onClick = { timeMode = "daily" }, label = { Text("每天") })
                        Spacer(Modifier.width(8.dp))
                        FilterChip(selected = timeMode == "once", onClick = { timeMode = "once" }, label = { Text("单次定时") })
                    }
                    Spacer(Modifier.height(8.dp))
                    if (timeMode == "daily") {
                        OutlinedTextField(
                            value = timeText,
                            onValueChange = { timeText = it },
                            label = { Text("时间 HH:mm，例如 08:00") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        OutlinedTextField(
                            value = onceText,
                            onValueChange = { onceText = it },
                            label = { Text("时间 yyyy-MM-dd HH:mm") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val result = when (type) {
                        "wifi_connected" -> Trigger.WifiConnected
                        "wifi_disconnected" -> Trigger.WifiDisconnected
                        "data_connected" -> Trigger.DataConnected
                        "data_disconnected" -> Trigger.DataDisconnected
                        "ssid_connected" -> Trigger.SsidConnected(ssid)
                        "time_at" -> Trigger.TimeAt(
                            mode = timeMode,
                            time = timeText,
                            at = if (timeMode == "once") parseDateTime(onceText) else 0L
                        )
                        else -> Trigger.WifiDisconnected
                    }
                    onSave(result)
                }
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun ConditionDialog(initial: Condition, onSave: (Condition) -> Unit, onDismiss: () -> Unit) {
    fun typeOf(c: Condition) = when (c) {
        is Condition.WifiState -> "wifi_state"
        is Condition.Ssid -> "ssid"
        is Condition.DataState -> "data_state"
        is Condition.Time -> "time"
    }

    var type by remember { mutableStateOf(typeOf(initial)) }
    var expected by remember {
        mutableStateOf(
            when (initial) {
                is Condition.WifiState -> initial.expected
                is Condition.DataState -> initial.expected
                else -> "disconnected"
            }
        )
    }
    var ssid by remember { mutableStateOf(if (initial is Condition.Ssid) initial.ssid else "") }
    var ssidMode by remember { mutableStateOf(if (initial is Condition.Ssid) initial.mode else "is") }
    var timeMode by remember { mutableStateOf(if (initial is Condition.Time) initial.mode else "daily") }
    var start by remember { mutableStateOf(if (initial is Condition.Time) initial.start else "07:00") }
    var end by remember { mutableStateOf(if (initial is Condition.Time) initial.end else "20:00") }
    var days by remember { mutableStateOf(if (initial is Condition.Time) initial.days.toSet() else emptySet()) }
    var onceText by remember {
        mutableStateOf(if (initial is Condition.Time && initial.onceAt > 0) formatDateTime(initial.onceAt) else "")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("条件") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                listOf(
                    "wifi_state" to "Wi-Fi 状态",
                    "ssid" to "指定 SSID",
                    "data_state" to "移动数据",
                    "time" to "时间段"
                ).forEach { (value, label) ->
                    FilterChip(selected = type == value, onClick = { type = value }, label = { Text(label) })
                }
                Spacer(Modifier.height(12.dp))

                when (type) {
                    "wifi_state" -> {
                        Text("选择状态", fontSize = 12.sp, color = TextMuted)
                        FilterChip(selected = expected == "connected", onClick = { expected = "connected" }, label = { Text("Wi-Fi 已连接") })
                        FilterChip(selected = expected == "disconnected", onClick = { expected = "disconnected" }, label = { Text("Wi-Fi 已断开") })
                    }
                    "data_state" -> {
                        Text("选择状态", fontSize = 12.sp, color = TextMuted)
                        FilterChip(selected = expected == "on", onClick = { expected = "on" }, label = { Text("移动数据已开启") })
                        FilterChip(selected = expected == "off", onClick = { expected = "off" }, label = { Text("移动数据已关闭") })
                    }
                    "ssid" -> {
                        OutlinedTextField(
                            value = ssid,
                            onValueChange = { ssid = it },
                            label = { Text("SSID 名称") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row {
                            FilterChip(selected = ssidMode == "is", onClick = { ssidMode = "is" }, label = { Text("是") })
                            Spacer(Modifier.width(8.dp))
                            FilterChip(selected = ssidMode == "is_not", onClick = { ssidMode = "is_not" }, label = { Text("不是") })
                        }
                    }
                    "time" -> {
                        Row {
                            FilterChip(selected = timeMode == "daily", onClick = { timeMode = "daily" }, label = { Text("每天") })
                            Spacer(Modifier.width(8.dp))
                            FilterChip(selected = timeMode == "once", onClick = { timeMode = "once" }, label = { Text("单次定时") })
                        }
                        if (timeMode == "daily") {
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(value = start, onValueChange = { start = it }, label = { Text("开始 HH:mm") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = end, onValueChange = { end = it }, label = { Text("结束 HH:mm") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(8.dp))
                            Text("重复星期（不选表示每天）", fontSize = 12.sp, color = TextMuted)
                            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                for (day in 1..7) {
                                    FilterChip(
                                        selected = day in days,
                                        onClick = { days = if (day in days) days - day else days + day },
                                        label = { Text("一二三四五六日"[day - 1].toString()) }
                                    )
                                }
                            }
                        } else {
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = onceText,
                                onValueChange = { onceText = it },
                                label = { Text("时间 yyyy-MM-dd HH:mm") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text("触发后 10 分钟内条件有效", fontSize = 11.sp, color = TextHint)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val result = when (type) {
                        "wifi_state" -> Condition.WifiState(if (expected == "connected") "connected" else "disconnected")
                        "ssid" -> Condition.Ssid(ssid, ssidMode)
                        "data_state" -> Condition.DataState(if (expected == "on") "on" else "off")
                        "time" -> {
                            val onceAt = if (timeMode == "once") {
                                val parsed = parseDateTime(onceText)
                                if (parsed > 0L) parsed else System.currentTimeMillis() + 600_000L
                            } else 0L
                            Condition.Time(timeMode, start, end, days.toList().sorted(), onceAt, 10)
                        }
                        else -> Condition.WifiState()
                    }
                    onSave(result)
                }
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun ActionDialog(initial: Action, onSave: (Action) -> Unit, onDismiss: () -> Unit) {
    fun typeOf(a: Action) = when (a) {
        is Action.Wifi -> "wifi"
        is Action.Data -> "data"
        is Action.LaunchApp -> "launch_app"
        is Action.Shell -> "shell"
    }

    var type by remember { mutableStateOf(typeOf(initial)) }
    var enable by remember {
        mutableStateOf(
            when (initial) {
                is Action.Wifi -> initial.enable
                is Action.Data -> initial.enable
                else -> true
            }
        )
    }
    var packageName by remember { mutableStateOf(if (initial is Action.LaunchApp) initial.packageName else "") }
    var command by remember { mutableStateOf(if (initial is Action.Shell) initial.command else "") }
    var useRoot by remember { mutableStateOf(if (initial is Action.Shell) initial.useRoot else true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("执行动作") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                listOf(
                    "wifi" to "Wi-Fi 开关",
                    "data" to "移动数据开关",
                    "launch_app" to "打开应用",
                    "shell" to "Shell 命令"
                ).forEach { (value, label) ->
                    FilterChip(selected = type == value, onClick = { type = value }, label = { Text(label) })
                }
                Spacer(Modifier.height(12.dp))
                when (type) {
                    "wifi" -> {
                        FilterChip(selected = enable, onClick = { enable = true }, label = { Text("开启 Wi-Fi") })
                        FilterChip(selected = !enable, onClick = { enable = false }, label = { Text("关闭 Wi-Fi") })
                    }
                    "data" -> {
                        FilterChip(selected = enable, onClick = { enable = true }, label = { Text("打开移动数据") })
                        FilterChip(selected = !enable, onClick = { enable = false }, label = { Text("关闭移动数据") })
                    }
                    "launch_app" -> {
                        OutlinedTextField(value = packageName, onValueChange = { packageName = it }, label = { Text("包名，如 com.tencent.mm") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    "shell" -> {
                        OutlinedTextField(value = command, onValueChange = { command = it }, label = { Text("命令") }, modifier = Modifier.fillMaxWidth())
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = useRoot, onCheckedChange = { useRoot = it })
                            Text("使用 Root 权限执行", fontSize = 12.sp, color = TextMain)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val result = when (type) {
                        "wifi" -> Action.Wifi(enable)
                        "data" -> Action.Data(enable)
                        "launch_app" -> Action.LaunchApp(packageName)
                        "shell" -> Action.Shell(command, useRoot)
                        else -> Action.Wifi(true)
                    }
                    onSave(result)
                }
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

private fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
    val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
    return powerManager.isIgnoringBatteryOptimizations(context.packageName)
}

private fun formatDateTime(time: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(time))

private fun parseDateTime(text: String): Long = try {
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).parse(text)?.time ?: 0L
} catch (e: Exception) {
    0L
}

private fun formatTime(time: Long): String =
    SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(Date(time))
