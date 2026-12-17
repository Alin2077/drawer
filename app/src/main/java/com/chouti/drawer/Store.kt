package com.chouti.drawer

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 网页层数据的原生镜像。网页每次保存都会同步一份精简数据过来（不含照片），
 * 后台触发时原生层就靠这份数据拼通知文案。
 */
object Store {
    private const val PREF = "drawer"
    private const val K_DATA = "data"
    private const val K_LOGS = "logs"
    private const val K_ONCE = "fired_once"
    private const val K_SCHEDULED = "scheduled"
    private const val K_SSID = "last_ssid"
    private const val K_CHECK = "last_check"
    private const val K_DOWNLOAD = "pending_download"
    private const val K_DNAME = "download_name"
    private const val K_ASKED = "asked_notify"

    private fun sp(c: Context) = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun saveData(c: Context, json: String) {
        sp(c).edit().putString(K_DATA, json).apply()
    }

    /** 网页侧浏览器存储被清空时，用这份镜像把文字数据找回来（不含照片）。 */
    fun rawData(c: Context): String = sp(c).getString(K_DATA, "") ?: ""

    fun askedNotify(c: Context): Boolean = sp(c).getBoolean(K_ASKED, false)

    fun setAskedNotify(c: Context, v: Boolean) {
        sp(c).edit().putBoolean(K_ASKED, v).apply()
    }

    private fun data(c: Context): JSONObject? {
        val raw = sp(c).getString(K_DATA, null) ?: return null
        return try { JSONObject(raw) } catch (e: Exception) { null }
    }

    fun rules(c: Context): JSONArray = data(c)?.optJSONArray("rules") ?: JSONArray()
    fun items(c: Context): JSONArray = data(c)?.optJSONArray("items") ?: JSONArray()
    fun places(c: Context): JSONArray = data(c)?.optJSONArray("places") ?: JSONArray()

    fun rule(c: Context, id: String): JSONObject? {
        val arr = rules(c)
        for (i in 0 until arr.length()) {
            val r = arr.optJSONObject(i) ?: continue
            if (r.optString("id") == id) return r
        }
        return null
    }

    fun item(c: Context, id: String): JSONObject? {
        val arr = items(c)
        for (i in 0 until arr.length()) {
            val it = arr.optJSONObject(i) ?: continue
            if (it.optString("id") == id) return it
        }
        return null
    }

    fun placeName(c: Context, id: String): String {
        val arr = places(c)
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i) ?: continue
            if (p.optString("id") == id) return p.optString("name", "（位置已删除）")
        }
        return "（位置已删除）"
    }

    // ---- 触发记录：后台触发产生的记录先攒着，网页回到前台时取走 ----
    fun addLog(c: Context, log: JSONObject) {
        val old = JSONArray(sp(c).getString(K_LOGS, "[]") ?: "[]")
        val out = JSONArray()
        out.put(log)
        for (i in 0 until minOf(old.length(), 59)) {
            val o = old.optJSONObject(i) ?: continue
            out.put(o)
        }
        sp(c).edit().putString(K_LOGS, out.toString()).apply()
    }

    fun drainLogs(c: Context): String {
        val raw = sp(c).getString(K_LOGS, "[]") ?: "[]"
        sp(c).edit().putString(K_LOGS, "[]").apply()
        return raw
    }

    // ---- 只触发一次的规则 ----
    private fun stringSet(c: Context, key: String): MutableSet<String> =
        (sp(c).getStringSet(key, emptySet()) ?: emptySet()).toMutableSet()

    fun markOnceFired(c: Context, id: String) {
        val s = stringSet(c, K_ONCE)
        s.add(id)
        sp(c).edit().putStringSet(K_ONCE, s).apply()
    }

    fun isOnceFired(c: Context, id: String): Boolean = stringSet(c, K_ONCE).contains(id)

    // ---- 已排期的闹钟 id，用来取消已经不存在或被关掉的规则 ----
    fun scheduledIds(c: Context): Set<String> = stringSet(c, K_SCHEDULED)

    fun setScheduledIds(c: Context, ids: Set<String>) {
        sp(c).edit().putStringSet(K_SCHEDULED, ids).apply()
    }

    fun lastSsid(c: Context): String = sp(c).getString(K_SSID, "") ?: ""

    fun setLastSsid(c: Context, v: String) {
        sp(c).edit().putString(K_SSID, v).apply()
    }

    fun lastCheck(c: Context): Long = sp(c).getLong(K_CHECK, 0L)

    fun setLastCheck(c: Context, v: Long) {
        sp(c).edit().putLong(K_CHECK, v).apply()
    }

    fun pendingDownload(c: Context): Long = sp(c).getLong(K_DOWNLOAD, -1L)

    fun setPendingDownload(c: Context, v: Long) {
        sp(c).edit().putLong(K_DOWNLOAD, v).apply()
    }

    fun downloadName(c: Context): String = sp(c).getString(K_DNAME, "") ?: ""

    fun setDownloadName(c: Context, v: String) {
        sp(c).edit().putString(K_DNAME, v).apply()
    }
}
