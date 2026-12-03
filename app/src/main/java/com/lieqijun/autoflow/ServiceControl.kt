package com.lieqijun.autoflow

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build

object ServiceControl {
    fun start(context: Context) {
        val intent = Intent(context, AutomationService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    fun stop(context: Context) {
        context.stopService(Intent(context, AutomationService::class.java))
    }

    /**
     * 通知开关切换后刷新前台服务状态。
     * 应用在后台时 startService 会抛 IllegalStateException，此时降级为 startForegroundService。
     */
    fun refresh(context: Context) {
        val intent = Intent(context, AutomationService::class.java)
            .setAction(AutomationService.ACTION_REFRESH)
        try {
            context.startService(intent)
        } catch (e: IllegalStateException) {
            start(context)
        }
    }

    /** 到点触发时拉起一次评估；服务已在运行时按普通指令下发即可 */
    fun runNow(context: Context) {
        val intent = Intent(context, AutomationService::class.java)
            .setAction(AutomationService.ACTION_RUN_NOW)
        try {
            context.startService(intent)
        } catch (e: IllegalStateException) {
            start(context)
        }
    }

    fun startFromBackground(context: Context): RootShell.Result = try {
        start(context)
        RootShell.Result(0, "服务已启动", "")
    } catch (e: Exception) {
        val component = ComponentName(context, AutomationService::class.java).flattenToShortString()
        RootShell.exec("am start-foreground-service -n $component", timeoutMs = 6000)
    }
}
