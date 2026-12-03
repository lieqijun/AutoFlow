package com.lieqijun.autoflow

import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager

/**
 * 已保存的 Wi-Fi 列表。
 *
 * Android 10 起普通应用读不到已保存网络（getConfiguredNetworks 直接返回空），
 * 所以这里按"root 优先、系统 API 兜底"的顺序取：
 *  1. WifiConfigStore.xml / wpa_supplicant.conf（需要 root）
 *  2. cmd wifi list-networks（需要 root，Android 11+）
 *  3. WifiManager.configuredNetworks（旧系统或有定位权限时可用）
 * 全部失败时返回空列表，界面上仍可手动输入 SSID。
 */
object SavedWifi {

    private val XML_PATHS = listOf(
        "/data/misc/apexdata/com.android.wifi/WifiConfigStore.xml",
        "/data/misc/wifi/WifiConfigStore.xml",
        "/data/misc/wifi/WifiConfigStore.xml.backup"
    )

    private val CONF_PATHS = listOf(
        "/data/misc/wifi/wpa_supplicant.conf",
        "/data/misc/apexdata/com.android.wifi/wpa_supplicant.conf"
    )

    /** 阻塞调用，请放在子线程里执行 */
    fun load(context: Context): List<String> {
        val result = LinkedHashSet<String>()

        runCatching { DeviceStateProvider.current(context).ssid }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?.let { result.add(it) }

        result.addAll(fromConfigStore())
        if (result.isEmpty()) result.addAll(fromCmdWifi())
        if (result.isEmpty()) result.addAll(fromWifiManager(context))

        return result.filter { it.isNotBlank() }.distinct()
    }

    private fun fromConfigStore(): List<String> {
        for (path in XML_PATHS) {
            val xml = RootShell.exec(
                "cat $path 2>/dev/null | grep -o 'name=\"SSID\">[^<]*' 2>/dev/null",
                timeoutMs = 6000
            )
            val list = parseQuoted(xml.stdout, prefix = "\">")
            if (list.isNotEmpty()) return list
        }
        for (path in CONF_PATHS) {
            val conf = RootShell.exec(
                "cat $path 2>/dev/null | grep -o 'ssid=\"[^\"]*\"' 2>/dev/null",
                timeoutMs = 6000
            )
            val list = conf.stdout.lineSequence()
                .mapNotNull { line -> line.substringAfter("ssid=\"", "").substringBefore("\"", "").trim() }
                .filter { it.isNotBlank() }
                .toList()
            if (list.isNotEmpty()) return list
        }
        return emptyList()
    }

    private fun fromCmdWifi(): List<String> {
        val result = RootShell.exec("cmd wifi list-networks 2>/dev/null", timeoutMs = 8000)
        if (!result.ok || result.stdout.isBlank()) return emptyList()
        return result.stdout.lineSequence()
            .mapNotNull { line ->
                val index = line.indexOf("SSID:", ignoreCase = true)
                if (index < 0) null
                else line.substring(index + 5).trim().trim('"', ',').ifBlank { null }
            }
            .filter { it.isNotBlank() }
            .toList()
    }

    @Suppress("DEPRECATION")
    private fun fromWifiManager(context: Context): List<String> = runCatching {
        val manager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return emptyList()
        manager.configuredNetworks
            ?.mapNotNull { it.SSID?.trim('"') }
            ?.filter { it.isNotBlank() }
            ?: emptyList()
    }.getOrDefault(emptyList())

    private fun parseQuoted(raw: String, prefix: String): List<String> =
        raw.lineSequence()
            .mapNotNull { line ->
                line.substringAfter(prefix, "")
                    .replace("&quot;", "")
                    .replace("\"", "")
                    .trim()
                    .ifBlank { null }
            }
            .filter { it.isNotBlank() }
            .toList()
}

/** 可启动的应用列表，用于「应用开关」动作里挑包名 */
object InstalledApps {

    data class Entry(val label: String, val packageName: String)

    /** 阻塞调用，请放在子线程里执行 */
    fun load(context: Context): List<Entry> = runCatching {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val resolved = pm.queryIntentActivities(intent, 0)

        resolved.asSequence()
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == context.packageName) return@mapNotNull null
                val label = runCatching {
                    info.loadLabel(pm)?.toString()
                }.getOrNull()?.takeIf { it.isNotBlank() } ?: pkg
                Entry(label, pkg)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
            .toList()
    }.getOrDefault(emptyList())
}
