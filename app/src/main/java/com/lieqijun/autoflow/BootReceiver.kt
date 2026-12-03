package com.lieqijun.autoflow

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!Store.masterEnabled(context) || !Store.bootAutoStart(context)) return
        val result = ServiceControl.startFromBackground(context)
        if (result.ok) {
            AlarmScheduler.reschedule(context)
        } else {
            Store.addLog(
                context,
                LogEntry(
                    ruleName = "系统",
                    message = "开机自启失败：${result.output.take(160)}，请手动打开应用",
                    success = false
                )
            )
        }
    }
}
