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

        /** 有"只看状态"的规则时才用 5 秒采样，否则降到 30 秒兜底 */
        private const val POLL_INTERVAL_MS = 5000L
        private const val IDLE_POLL_INTERVAL_MS = 30_000L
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

    /**
     * 当前兜底轮询间隔，由 evaluate() 按规则现状刷新。
     * 不放到 tick 里每次现算，是为了避免每个 tick 都解析一遍规则 JSON。
     */
    @Volatile private var pollIntervalMs = IDLE_POLL_INTERVAL_MS

    /** 定时类规则靠闹钟触发，兜底重排每 60 秒一次就够，不必每个 tick 都动 AlarmManager */
    @Volatile private var lastAlarmSync = 0L

    private val tick = object : Runnable {
        override fun run() {
            // tick 本身就跑在 engineHandler 上，同步执行评估，跑完再用最新间隔排下一次
            evaluate()
            engineHandler.postDelayed(this, pollIntervalMs)
        }
    }

    private fun syncAlarms(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastAlarmSync < 60_000L) return
        lastAlarmSync = now
        AlarmScheduler.reschedule(this)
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
                syncAlarms(force = true)
                // 规则变了，按新的采样需求立即重排兜底轮询
                engineHandler.removeCallbacks(tick)
                engineHandler.post(tick)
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
        syncAlarms(force = true)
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
            val rules = Store.loadRules(this).filter { it.enabled }
            // 只有"触发器留空、纯看状态"的规则才需要高频采样；其余规则靠广播 + 闹钟触发
            pollIntervalMs = if (rules.any { it.triggers.isEmpty() }) POLL_INTERVAL_MS else IDLE_POLL_INTERVAL_MS
            // 没有规则用到 SSID 时不去读它（某些机型读 SSID 需要 fork 一次 root）
            val needSsid = rules.any { rule ->
                rule.triggers.any { it is Trigger.SsidConnected } ||
                    rule.conditions.any { it is Condition.Ssid }
            }

            val previousState = lastState
            val state = DeviceStateProvider.current(this, needSsid)
            val events = TriggerDetector.detect(previousState, state)
            lastState = state

            val now = System.currentTimeMillis()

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

                scope.launch { executeActions(rule) }
            }
        } catch (e: Exception) {
            // 不落盘日志：引擎异常不打断服务，下个 tick 继续
        } finally {
            evaluating = false
            syncAlarms()
        }
    }

    /** 动作严格按配置顺序执行；多条规则同时命中时用互斥量排队，避免互相插队 */
    private suspend fun executeActions(rule: Rule) {
        actionMutex.withLock {
            for (action in rule.actions) {
                when (action) {
                    is Action.Wifi -> DeviceActions.setWifi(action.enable)
                    is Action.Data -> DeviceActions.setData(action.enable)
                    is Action.App -> DeviceActions.setApp(this, action.packageName, action.enable)
                    is Action.Delay -> delay(action.seconds.coerceIn(1, 3599) * 1000L)
                    is Action.Shell -> DeviceActions.run(action.command, action.useRoot)
                }
                // 给系统一点时间让状态落地，下个动作才能读到新状态
                if (action !is Action.Delay) delay(400)
            }
        }
        DeviceStateProvider.invalidateCache()

        // 单次规则跑完就自动停用，避免明天又跑一遍
        if (rule.schedule.isOnce) disableOnceRule(rule)

        syncAlarms(force = true)
        engineHandler.post { evaluate() }
    }

    private fun disableOnceRule(rule: Rule) {
        val all = Store.loadRules(this)
        val target = all.firstOrNull { it.id == rule.id } ?: return
        if (!target.enabled) return
        target.enabled = false
        Store.saveRules(this, all)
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
            // 前台服务启动失败（如被限制后台启动），静默重试交给系统，不落盘日志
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
