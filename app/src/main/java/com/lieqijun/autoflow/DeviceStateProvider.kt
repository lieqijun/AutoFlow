package com.lieqijun.autoflow

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.provider.Settings
import java.util.Calendar

/**
 * 设备状态采集。
 *
 * 早期实现每 5 秒会 fork 两次 root shell（cmd wifi status / settings get），
 * 在长期驻留场景下开销明显。这里改为：
 *  - Wi-Fi/蜂窝连接状态走系统 API（无子进程）；
 *  - 只有存在用到 SSID 的规则时才去读 SSID，读不到时短缓存，避免反复 fork；
 *  - 移动数据开关优先读系统设置（无子进程），读不到才退回 root。
 */
object DeviceStateProvider {
    private const val SSID_TTL_MS = 20_000L
    private const val DATA_TTL_MS = 2_000L

    private var cachedSsid: String = ""
    private var cachedSsidAt: Long = 0L
    private var cachedData: Boolean = false
    private var cachedDataAt: Long = 0L

    /** 系统设置读不到时才会走 root 兜底；兜底结果自己缓存一段时间，避免每个 tick 都 fork 子进程 */
    private var cachedRootedData: Boolean = false
    private var rootedDataExpireAt: Long = 0L

    /**
     * @param needSsid 当前是否有规则依赖 SSID；为 false 时跳过读取，避免无意义的子进程
     */
    fun current(context: Context, needSsid: Boolean = true): DeviceState {
        val wifiManager = context.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

        val wifiEnabled = runCatching { wifiManager?.isWifiEnabled == true }.getOrDefault(false)
        val wifiConnected = wifiConnected(connectivity)
        val ssid = if (wifiConnected && needSsid) ssid(wifiManager) else ""
        val dataEnabled = dataEnabled(context, connectivity)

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
        // 故意不清 rootedData 缓存：连接变化广播可能连续来好几次，别每次都 fork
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

    private fun dataEnabled(context: Context, connectivity: ConnectivityManager?): Boolean {
        val now = System.currentTimeMillis()
        if (now - cachedDataAt < DATA_TTL_MS) return cachedData

        // 先读系统设置（普通读取权限即可，不 fork 子进程），读不到才退回 root
        val fromSettings = runCatching {
            Settings.Global.getInt(context.contentResolver, "mobile_data", -1)
        }.getOrDefault(-1)

        val value = when (fromSettings) {
            0 -> false
            1 -> true
            else -> rootedFallback(connectivity, now)
        }
        cachedData = value
        cachedDataAt = now
        return value
    }

    /** 系统设置读不到时（个别 ROM 限制）才走 root；结果缓存 30 秒，宁可稍旧也不反复 fork su */
    private fun rootedFallback(connectivity: ConnectivityManager?, now: Long): Boolean {
        if (now >= rootedDataExpireAt) {
            cachedRootedData = rootedDataEnabled(connectivity)
            rootedDataExpireAt = now + 30_000L
        }
        return cachedRootedData
    }

    /** 读不到系统设置时的兜底：root 读一次，或看当前有没有蜂窝网络 */
    private fun rootedDataEnabled(connectivity: ConnectivityManager?): Boolean {
        val setting = RootShell.exec("settings get global mobile_data", timeoutMs = 4000)
        if (setting.ok && setting.stdout.trim().isNotEmpty()) {
            return setting.stdout.trim() == "1"
        }
        return runCatching {
            val network = connectivity?.activeNetwork
            val caps = network?.let { connectivity?.getNetworkCapabilities(it) }
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        }.getOrDefault(false)
    }
}
