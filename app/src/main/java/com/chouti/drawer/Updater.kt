package com.chouti.drawer

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 自动更新：查 GitHub Releases 的 latest，比对版本号，下载 APK 后拉起安装。
 * 仓库是公开的，所以不用带 token。
 */
object Updater {
    data class Release(val tag: String, val url: String, val notes: String)

    private const val API = "https://api.github.com/repos/%s/%s/releases/latest"

    fun check(onResult: (Release?) -> Unit) {
        Thread {
            var rel: Release? = null
            try {
                val u = URL(String.format(API, BuildConfig.UPDATE_OWNER, BuildConfig.UPDATE_REPO))
                val conn = u.openConnection() as HttpURLConnection
                conn.connectTimeout = 10000
                conn.readTimeout = 10000
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                conn.setRequestProperty("User-Agent", "drawer-app")
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()

                val j = JSONObject(body)
                val tag = j.optString("tag_name", "")
                val assets = j.optJSONArray("assets")
                var url = ""
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        if (a.optString("name", "").endsWith(".apk")) {
                            url = a.optString("browser_download_url", "")
                            break
                        }
                    }
                }
                if (tag.isNotEmpty() && url.isNotEmpty()) {
                    rel = Release(tag, url, j.optString("body", ""))
                }
            } catch (e: Exception) {
                rel = null
            }
            val out = rel
            Handler(Looper.getMainLooper()).post { onResult(out) }
        }.start()
    }

    /** v1.2.3 > 1.2.0 这种比较，缺省段按 0 算。 */
    fun isNewer(tag: String, current: String): Boolean {
        fun parse(s: String) = s.trim().trimStart('v', 'V').split(".").map { it.toIntOrNull() ?: 0 }
        val a = parse(tag)
        val b = parse(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    fun download(c: Context, rel: Release): Long {
        val name = "drawer-" + rel.tag.trim().trimStart('v', 'V') + ".apk"
        Store.setDownloadName(c, name)
        val req = DownloadManager.Request(Uri.parse(rel.url))
            .setTitle("抽屉更新 " + rel.tag)
            .setDescription("下载完成后回到应用即可安装")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(c, Environment.DIRECTORY_DOWNLOADS, name)
            .setAllowedOverMetered(true)
        val dm = c.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val id = dm.enqueue(req)
        Store.setPendingDownload(c, id)
        return id
    }
}
