package com.chouti.drawer

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject

/**
 * 规则编辑页「从手机里选 WiFi」的数据源。
 *
 * 系统 WiFi 设置页不会把选中的网络回传给第三方应用，所以只能在应用内自己列：
 * 读当前已连接的 SSID + 系统缓存的扫描结果（同名多路由只留信号最强的那个）。
 * 隐藏网络不会出现在扫描结果里，所以手动输入仍然保留。
 */
object WifiScanner {

    private fun wm(c: Context): WifiManager =
        c.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager

    fun hasLocation(c: Context): Boolean =
        ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION")
    fun wifiEnabled(c: Context): Boolean = try {
        wm(c).isWifiEnabled
    } catch (e: Exception) {
        false
    }

    /** 扫描结果依赖系统定位服务，定位总开关关掉时列表会是空的。 */
    fun locationEnabled(c: Context): Boolean {
        val lm = c.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return try {
            if (Build.VERSION.SDK_INT >= 28) {
                lm.isLocationEnabled
            } else {
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }
        } catch (e: Exception) {
            false
        }
    }

    /**
     * 触发一次扫描。系统限流（约 2 分钟 4 次），返回 false 表示这次没排上，
     * 页面仍然可以先用缓存结果选。
     */
    fun requestScan(c: Context): Boolean {
        if (!hasLocation(c) || !wifiEnabled(c) || !locationEnabled(c)) return false
        return try {
            @Suppress("DEPRECATION")
            wm(c).startScan()
        } catch (e: Exception) {
            false
        }
    }

    /**
     * 返回给页面的 JSON：
     * { hasLocation, wifiOn, locationOn, connected, list:[{ssid, level}] }
     * level 是 dBm，页面自己换算成信号格。
     */
    fun snapshot(c: Context): String {
        val j = JSONObject()
        val loc = hasLocation(c)
        j.put("hasLocation", loc)
        j.put("wifiOn", wifiEnabled(c))
        j.put("locationOn", locationEnabled(c))
        j.put("connected", WifiWatcher.currentSsid(c))

        val arr = JSONArray()
        if (loc && wifiEnabled(c)) {
            // 同名多路由（2.4G/5G 同名、Mesh）只留信号最强的
            val best = LinkedHashMap<String, Int>()
            try {
                @Suppress("DEPRECATION")
                val results = wm(c).scanResults ?: emptyList()
                for (r in results) {
                    val s = (r.SSID ?: "").trim()
                    if (s.isEmpty() || s == "<unknown ssid>") continue // 隐藏网络
                    val lv = r.level
                    val prev = best[s]
                    if (prev == null || lv > prev) best[s] = lv
                }
            } catch (e: Exception) {
                // 没权限或系统限制时按空列表处理
            }
            best.entries.sortedByDescending { it.value }.forEach {
                arr.put(JSONObject().put("ssid", it.key).put("level", it.value))
            }
        }
        j.put("list", arr)
        return j.toString()
    }
}
