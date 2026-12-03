package com.lieqijun.autoflow

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * 定时类规则用系统闹钟精确触发，不靠轮询去"猜"时间点。
 *
 * 服务每次启动、规则变更、动作执行完都会重新计算最近的一次定点时间；
 * 没有定时规则时直接取消闹钟，避免无意义唤醒。
 */
object AlarmScheduler {
    private const val REQUEST_CODE = 4101
    const val ACTION_FIRE = "com.lieqijun.autoflow.ALARM_FIRE"

    /** Android 12 起精确闹钟属于用户可单独收回的权限；12 以下默认允许 */
    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val manager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return runCatching { manager.canScheduleExactAlarms() }.getOrDefault(false)
    }

    /**
     * 系统「闹钟和提醒」授权页。
     * 少数 ROM 没做这个页面，调用方需自行兜底到应用详情页。
     */
    fun exactAlarmIntent(context: Context): Intent = Intent(
        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
        Uri.parse("package:${context.packageName}")
    )

    fun reschedule(context: Context) {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = pendingIntent(context)
        val now = System.currentTimeMillis()
        val next = runCatching { RuleEngine.nextFireAt(Store.loadRules(context), now) }.getOrNull()

        if (next == null || next <= now) {
            runCatching { manager.cancel(pending) }
            return
        }
        if (!setAlarm(manager, next, pending)) {
            runCatching { manager.cancel(pending) }
        }
    }

    fun cancel(context: Context) {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching { manager.cancel(pendingIntent(context)) }
    }

    private fun setAlarm(manager: AlarmManager, triggerAt: Long, pending: PendingIntent): Boolean {
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()
        return try {
            if (exact) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            } else {
                // 没有精确闹钟权限（Android 12+ 需用户授权），退化为允许待机的非精确闹钟
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            }
            true
        } catch (e: SecurityException) {
            runCatching { manager.set(AlarmManager.RTC_WAKEUP, triggerAt, pending) }.isSuccess
        } catch (e: Exception) {
            false
        }
    }

    private fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, TimeAlarmReceiver::class.java).setAction(ACTION_FIRE),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

/** 到点触发：拉起一次评估并安排下一次闹钟 */
class TimeAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        DeviceStateProvider.invalidateCache()
        runCatching { ServiceControl.runNow(context) }
        AlarmScheduler.reschedule(context)
    }
}
