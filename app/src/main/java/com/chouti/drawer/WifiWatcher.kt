package com.chouti.drawer

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

/**
 * WiFi 触发：监听 WiFi 连接，连上后读 SSID，匹配到规则就触发。
 * 读 SSID 需要定位权限；同一个 SSID 只在「刚连上」时触发一次，避免应用重启反复提醒。
 */
object WifiWatcher {
    private var registered = false
    private var callback: ConnectivityManager.NetworkCallback? = null

    fun start(c: Context) {
        if (registered) return
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // 刚连上时 SSID 可能还没读到，稍等一下再查
                Handler(Looper.getMainLooper()).postDelayed({ check(c) }, 1500)
            }

            override fun onLost(network: Network) {
                // 断开后清掉记录，下次连上同一个 WiFi 才能再触发
                Store.setLastSsid(c, "")
            }
        }
        try {
            cm.registerNetworkCallback(req, cb)
            callback = cb
            registered = true
        } catch (e: Exception) {
            // 注册失败就不监听，时间触发不受影响
        }
    }

    fun hasLocation(c: Context): Boolean =
        ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun currentSsid(c: Context): String {
        if (!hasLocation(c)) return ""
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (Build.VERSION.SDK_INT >= 29) {
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            val info = caps?.transportInfo as? WifiInfo
            val s = info?.ssid
            if (!s.isNullOrEmpty() && s != "<unknown ssid>") return s.trim('"')
        }
        val wm = c.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val s2 = try {
            wm.connectionInfo?.ssid
        } catch (e: Exception) {
            null
        }
        return (s2 ?: "").trim('"')
    }

    fun check(c: Context) {
        val ssid = currentSsid(c)
        if (ssid.isEmpty() || ssid == "<unknown ssid>") return
        if (ssid == Store.lastSsid(c)) return
        Store.setLastSsid(c, ssid)
        val rules = Store.rules(c)
        for (i in 0 until rules.length()) {
            val r = rules.optJSONObject(i) ?: continue
            if (!r.optBoolean("enabled", false)) continue
            val t = r.optJSONObject("trigger") ?: continue
            if (t.optString("type") != "WIFI") continue
            if (t.optString("ssid", "") != ssid) continue
            RuleEngine.fire(c, r)
        }
    }
}
