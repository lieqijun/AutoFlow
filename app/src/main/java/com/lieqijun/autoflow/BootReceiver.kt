package com.lieqijun.autoflow

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!Store.masterEnabled(context) || !Store.bootAutoStart(context)) return
        val result = ServiceControl.startFromBackground(context)
        if (result.ok) AlarmScheduler.reschedule(context)
    }
}
