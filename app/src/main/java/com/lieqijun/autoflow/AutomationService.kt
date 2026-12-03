package com.lieqijun.autoflow

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AutomationService : Service() {
    companion object {
        const val CHANNEL_ID = "autoflow_automation"
        const val ACTION_STOP = "com.lieqijun.autoflow.STOP"
        const val ACTION_REFRESH = "com.lieqijun.autoflow.REFRESH"
        const val ACTION_RUN_NOW = "com.lieqijun.autoflow.RUN_NOW"

        private const val NOTIFICATION_ID = 1
        private const val POLL_INTERVAL_MS = 5000L
        private const val RULE_COOLDOWN_MS = 4_000L
    }

    private val job = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + job)
    private val workerThread = HandlerThread("AutoFlowEngine").apply { start() }
    private val engineHandler = Handler(workerThread.looper)

    /** 规则 id -> 上次执行时间，防止动作自身引起的状态抖动导致连续触发 */
    private val lastRunAt = HashMap<String, Long>()
    private val lastMatched = HashMap<String, Boolean>()

    /** 多条规则同时命中时排队执行，保证动作不会被插队打乱顺序 */
    private val actionMutex = Mutex()

    @Volatile private var lastState: DeviceState? = null
    @Volatile private var evaluating = false

    private val tick = object : Runnable {
        override fun run() {
            engineHandler.post { evaluate() }
            engineHandler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            DeviceStateProvider.invalidateCache()
            engineHandler.post { evaluate() }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val filter = IntentFilter().apply {
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
            addAction("android.net.conn.CONNECTIVITY_CHANGE")
            addAction(Intent.ACTION_SCREEN_ON)
        }
        ContextCompat.registerReceiver(this, stateReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                AlarmScheduler.cancel(this)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_REFRESH -> {
                syncForeground()
                AlarmScheduler.reschedule(this)
                return START_STICKY
            }

            ACTION_RUN_NOW -> {
                showForeground()
                engineHandler.post { evaluate() }
                return START_STICKY
            }
        }

        showForeground()
        if (!Store.keepAliveNotification(this)) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        engineHandler.removeCallbacks(tick)
        engineHandler.post(tick)
        AlarmScheduler.reschedule(this)
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        engineHandler.removeCallbacksAndMessages(null)
        try {
            unregisterReceiver(stateReceiver)
        } catch (e: Exception) {
            // 未注册或已注销，忽略
        }
        job.cancel()
        workerThread.quitSafely()
        super.onDestroy()
    }

    private fun evaluate() {
        if (evaluating) return
        if (!Store.masterEnabled(this)) {
            stopSelf()
            return
        }
        evaluating = true
        try {
            val previousState = lastState
            val state = DeviceStateProvider.current(this)
            val events = TriggerDetector.detect(previousState, state)
            lastState = state

            val now = System.currentTimeMillis()
            val rules = Store.loadRules(this).filter { it.enabled }

            for (rule in rules) {
                // 重复方式挂在规则上：每天 / 指定星期 / 单次
                if (!RuleEngine.scheduleActive(rule.schedule, state.now)) {
                    // 不在生效期时清掉"已触发"标记，下一个周期才能重新触发
                    lastMatched.remove(rule.id)
                    continue
                }

                if (rule.triggers.isNotEmpty()) {
                    if (!RuleEngine.shouldEvaluate(rule, events, previousState, state)) continue
                } else {
                    val matched = RuleEngine.conditionsSatisfied(rule, state)
                    val alreadyMatched = lastMatched[rule.id] == true
                    lastMatched[rule.id] = matched
                    if (!matched || alreadyMatched) continue
                }
                if (!RuleEngine.conditionsSatisfied(rule, state)) continue

                val last = lastRunAt[rule.id] ?: 0L
                if (now - last < RULE_COOLDOWN_MS) continue
                lastRunAt[rule.id] = now

                val triggerText = rule.triggers.joinToString(" 或 ") { it.summary() }
                    .ifBlank { "状态检查" }
                Store.addLog(
                    this,
                    LogEntry(
                        ruleName = rule.name,
                        message = "当$triggerText，条件成立，按顺序执行 ${rule.actions.size} 个动作"
                    )
                )
                scope.launch { executeActions(rule) }
            }
        } catch (e: Exception) {
            Store.addLog(
                this,
                LogEntry(ruleName = "系统", message = "规则检查异常：${e.message}", success = false)
            )
        } finally {
            evaluating = false
            AlarmScheduler.reschedule(this)
        }
    }

    /** 动作严格按配置顺序执行；多条规则同时命中时用互斥量排队，避免互相插队 */
    private suspend fun executeActions(rule: Rule) {
        actionMutex.withLock {
            for (action in rule.actions) {
                val result = when (action) {
                    is Action.Wifi -> DeviceActions.setWifi(action.enable)
                    is Action.Data -> DeviceActions.setData(action.enable)
                    is Action.App -> DeviceActions.setApp(this, action.packageName, action.enable)
                    is Action.Delay -> {
                        delay(action.seconds.coerceIn(1, 3600) * 1000L)
                        RootShell.Result(0, "已等待 ${action.seconds} 秒", "")
                    }
                    is Action.Shell -> DeviceActions.run(action.command, action.useRoot)
                }
                val detail = result.output.take(160).replace('\n', ' ')
                Store.addLog(
                    this,
                    LogEntry(
                        ruleName = rule.name,
                        message = "${action.summary()} → ${if (detail.isBlank()) "完成" else detail}",
                        success = result.ok
                    )
                )
                // 给系统一点时间让状态落地，下个动作才能读到新状态
                if (action !is Action.Delay) delay(400)
            }
        }
        DeviceStateProvider.invalidateCache()

        // 单次规则跑完就自动停用，避免明天又跑一遍
        if (rule.schedule.isOnce) disableOnceRule(rule)

        AlarmScheduler.reschedule(this)
        engineHandler.post { evaluate() }
    }

    private fun disableOnceRule(rule: Rule) {
        val all = Store.loadRules(this)
        val target = all.firstOrNull { it.id == rule.id } ?: return
        if (!target.enabled) return
        target.enabled = false
        Store.saveRules(this, all)
        Store.addLog(
            this,
            LogEntry(ruleName = rule.name, message = "单次规则已执行，自动停用")
        )
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_description)
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun showForeground() {
        try {
            startForeground(NOTIFICATION_ID, buildNotification())
        } catch (e: Exception) {
            Store.addLog(
                this,
                LogEntry(ruleName = "系统", message = "前台服务启动失败：${e.message}", success = false)
            )
        }
    }

    private fun syncForeground() {
        if (Store.keepAliveNotification(this)) showForeground()
        else ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    private fun buildNotification(): Notification {
        val enabledRules = Store.loadRules(this).count { it.enabled }

        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AutomationService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val runIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, AutomationService::class.java).setAction(ACTION_RUN_NOW),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("自动化引擎运行中")
            .setContentText("已启用 $enabledRules 条规则 · 事件触发即执行")
            .setContentIntent(openApp)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(android.R.drawable.ic_media_play, "立即检查", runIntent)
            .addAction(android.R.drawable.ic_media_pause, "停止", stopIntent)
            .build()
    }
}
