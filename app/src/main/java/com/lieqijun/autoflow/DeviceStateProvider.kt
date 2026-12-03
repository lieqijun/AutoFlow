package com.lieqijun.autoflow

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import java.util.Calendar

/**
 * 设备状态采集。
 *
 * 早期实现每 5 秒会 fork 两次 root shell（cmd wifi status / settings get），
 * 在长期驻留场景下开销明显。这里改为：
 *  - Wi-Fi/蜂窝连接状态走系统 API（无子进程）；
 *  - 仅在需要时（Wi-Fi 已连接但读不到 SSID）才 shell 取 SSID，并带缓存；
 *  - 移动数据开关状态带短 TTL 缓存，避免同一 tick 内重复执行。
 */
object DeviceStateProvider {
    private const val SSID_TTL_MS = 20_000L
    private const val DATA_TTL_MS = 2_000L

    private var cachedSsid: String = ""
    private var cachedSsidAt: Long = 0L
    private var cachedData: Boolean = false
    private var cachedDataAt: Long = 0L

    fun current(context: Context): DeviceState {
        val wifiManager = context.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

        val wifiEnabled = runCatching { wifiManager?.isWifiEnabled == true }.getOrDefault(false)
        val wifiConnected = wifiConnected(connectivity)
        val ssid = if (wifiConnected) ssid(wifiManager) else ""
        val dataEnabled = dataEnabled(connectivity)

        return DeviceState(
            wifiEnabled = wifiEnabled,
            wifiConnected = wifiConnected,
            ssid = ssid,
            dataEnabled = dataEnabled,
            now = Calendar.getInstance().timeInMillis
        )
    }

    fun invalidateCache() {
        cachedSsidAt = 0L
        cachedDataAt = 0L
    }

    private fun wifiConnected(connectivity: ConnectivityManager?): Boolean = runCatching {
        connectivity?.allNetworks?.any { network ->
            val caps = connectivity.getNetworkCapabilities(network) ?: return@any false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } == true
    }.getOrDefault(false)

    private fun ssid(wifiManager: WifiManager?): String {
        val now = System.currentTimeMillis()
        val ttl = if (cachedSsid.isNotBlank()) SSID_TTL_MS else 3_000L
        if (now - cachedSsidAt < ttl) return cachedSsid

        var value = runCatching {
            @Suppress("DEPRECATION")
            wifiManager?.connectionInfo?.ssid?.trim('"') ?: ""
        }.getOrDefault("")

        if (!isUsableSsid(value)) {
            val status = RootShell.exec("cmd wifi status", timeoutMs = 4000)
            if (status.ok) {
                value = status.stdout.lineSequence().mapNotNull { line ->
                    val trimmed = line.trim()
                    if (trimmed.startsWith("SSID:", ignoreCase = true)) {
                        trimmed.substringAfter(':').trim().trim('"')
                    } else {
                        null
                    }
                }.firstOrNull { isUsableSsid(it) } ?: value
            }
        }

        if (isUsableSsid(value)) {
            cachedSsid = value
            cachedSsidAt = now
            return value
        }
        // 读不到时短暂缓存空值，避免每个 tick 都去 fork 子进程
        cachedSsid = ""
        cachedSsidAt = now
        return ""
    }

    private fun isUsableSsid(value: String): Boolean =
        value.isNotBlank() && value != "<unknown ssid>" && value != "0x"

    private fun dataEnabled(connectivity: ConnectivityManager?): Boolean {
        val now = System.currentTimeMillis()
        if (now - cachedDataAt < DATA_TTL_MS) return cachedData

        val setting = RootShell.exec("settings get global mobile_data", timeoutMs = 4000)
        val value = if (setting.ok && setting.stdout.trim().isNotEmpty()) {
            setting.stdout.trim() == "1"
        } else {
            runCatching {
                val network = connectivity?.activeNetwork
                val caps = network?.let { connectivity?.getNetworkCapabilities(it) }
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
            }.getOrDefault(false)
        }
        cachedData = value
        cachedDataAt = now
        return value
    }
}
