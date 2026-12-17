package com.chouti.drawer

import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.JavascriptInterface
import org.json.JSONObject
import java.io.File

/** 网页调原生能力的入口，网页里以 window.DrawerNative 访问。 */
class JsBridge(private val act: MainActivity) {

    @JavascriptInterface
    fun syncData(json: String) {
        Store.saveData(act, json)
        Scheduler.reschedule(act)
    }

    @JavascriptInterface
    fun status(): String {
        val j = JSONObject()
        j.put("version", BuildConfig.VERSION_NAME)
        j.put("versionCode", BuildConfig.VERSION_CODE)
        j.put("notify", Notifier.canNotify(act))
        j.put("location", WifiWatcher.hasLocation(act))
        j.put("exactAlarm", Scheduler.canExact(act))
        j.put("canInstall", act.canInstall())
        return j.toString()
    }

    @JavascriptInterface
    fun notify(title: String, text: String): Boolean {
        // 同步返回能不能发出去：页面据此决定是提示「已发到通知栏」还是提示去开权限
        if (!Notifier.canNotify(act)) return false
        act.runOnUiThread { Notifier.show(act, title, text) }
        return true
    }

    /** 浏览器存储被清空时，页面从这里取回文字数据。 */
    @JavascriptInterface
    fun loadData(): String = Store.rawData(act)

    /** 规则编辑页「从手机里选 WiFi」：当前连接 + 附近扫描到的网络。 */
    @JavascriptInterface
    fun wifiSnapshot(): String = WifiScanner.snapshot(act)

    /** 请求一次扫描；系统限流时返回 false，页面仍可用缓存结果。 */
    @JavascriptInterface
    fun wifiScan(): Boolean = WifiScanner.requestScan(act)

    /** 跳系统 WiFi 设置页（用户想先连上某个网络时用）。 */
    @JavascriptInterface
    fun openWifiSettings() {
        act.runOnUiThread { act.openWifiSettings() }
    }

    @JavascriptInterface
    fun launchApp(pkg: String): Boolean = RuleEngine.launchApp(act, pkg)

    @JavascriptInterface
    fun drainLogs(): String = Store.drainLogs(act)

    @JavascriptInterface
    fun requestPermissions() {
        act.runOnUiThread { act.askPermissions() }
    }

    @JavascriptInterface
    fun checkUpdate() {
        act.runOnUiThread { act.checkUpdate(true) }
    }

    /** 导出备份用：返回给用户看的一句话，空串表示失败。 */
    @JavascriptInterface
    fun saveText(name: String, content: String): String {
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues()
                values.put(MediaStore.Downloads.DISPLAY_NAME, name)
                values.put(MediaStore.Downloads.MIME_TYPE, "application/json")
                values.put(MediaStore.Downloads.IS_PENDING, 1)
                val uri = act.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return "保存失败"
                act.contentResolver.openOutputStream(uri)?.use {
                    it.write(content.toByteArray(Charsets.UTF_8))
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                act.contentResolver.update(uri, values, null, null)
                "已存到「下载」文件夹"
            } else {
                val dir = act.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
                    ?: return "保存失败"
                File(dir, name).writeText(content)
                "已存到 " + dir.absolutePath
            }
        } catch (e: Exception) {
            "保存失败：" + e.message
        }
    }
}
