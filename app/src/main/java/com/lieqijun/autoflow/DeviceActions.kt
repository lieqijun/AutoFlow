package com.lieqijun.autoflow

import android.content.Context
import android.content.Intent

object DeviceActions {
    fun setWifi(enable: Boolean): RootShell.Result =
        RootShell.exec(if (enable) "svc wifi enable" else "svc wifi disable")

    fun setData(enable: Boolean): RootShell.Result =
        RootShell.exec(if (enable) "svc data enable" else "svc data disable")

    fun launchApp(context: Context, packageName: String): RootShell.Result {
        if (packageName.isBlank()) return RootShell.Result(-1, "", "包名为空")
        return try {
            val intent = context.packageManager.getLaunchIntentForPackage(packageName)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                RootShell.Result(0, "已启动 $packageName", "")
            } else {
                RootShell.exec("monkey -p ${RootShell.quote(packageName)} -c android.intent.category.LAUNCHER 1")
            }
        } catch (e: Exception) {
            RootShell.exec("monkey -p ${RootShell.quote(packageName)} -c android.intent.category.LAUNCHER 1")
        }
    }

    fun run(command: String, useRoot: Boolean): RootShell.Result = RootShell.exec(command, root = useRoot)
}
