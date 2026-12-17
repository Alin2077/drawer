package com.chouti.drawer

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.view.View
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File

class MainActivity : Activity() {

    private lateinit var web: WebView
    private var fileCb: ValueCallback<Array<Uri>>? = null
    private var photoUri: Uri? = null
    private var pendingInstall: File? = null

    private val dlReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val id = i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            if (id != Store.pendingDownload(this@MainActivity)) return
            val f = downloadedFile() ?: return
            installOrAsk(f)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        setContentView(web)
        Notifier.ensureChannel(this)
        WebView.setWebContentsDebuggingEnabled(true)

        val s = web.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.allowFileAccess = true
        s.allowContentAccess = true
        s.setSupportZoom(false)
        s.displayZoomControls = false
        s.textZoom = 100
        s.mediaPlaybackRequiresUserGesture = false
        if (Build.VERSION.SDK_INT >= 33) {
            s.setAlgorithmicDarkeningAllowed(true)
        } else if (Build.VERSION.SDK_INT >= 29) {
            @Suppress("DEPRECATION")
            s.forceDark = WebSettings.FORCE_DARK_AUTO
        }
        web.overScrollMode = View.OVER_SCROLL_NEVER

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val url = req.url?.toString() ?: return false
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    return try {
                        startActivity(Intent(Intent.ACTION_VIEW, req.url))
                        true
                    } catch (e: Exception) {
                        true
                    }
                }
                return false
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                w: WebView,
                cb: ValueCallback<Array<Uri>>,
                params: FileChooserParams
            ): Boolean {
                fileCb?.onReceiveValue(null)
                fileCb = cb
                val accept = params.acceptTypes.joinToString(",")
                if (accept.contains("image")) chooseImage() else chooseFile()
                return true
            }
        }

        web.addJavascriptInterface(JsBridge(this), "DrawerNative")
        web.loadUrl("file:///android_asset/index.html")

        ContextCompat.registerReceiver(
            this, dlReceiver,
            IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            ContextCompat.RECEIVER_EXPORTED
        )

        // 启动时最多每 6 小时查一次更新，避免打扰
        if (System.currentTimeMillis() - Store.lastCheck(this) > 6 * 3600_000L) {
            checkUpdate(false)
        }
    }

    override fun onResume() {
        super.onResume()
        AppForeground.active = true
        // 回到前台重排一次闹钟：权限变化、规则改动都能立刻生效
        Scheduler.reschedule(this)
        // 授权「安装未知来源应用」后回来，继续安装
        val f = pendingInstall
        if (f != null && canInstall()) {
            pendingInstall = null
            install(f)
        }
        // 应用被杀期间下载完成的更新，回到前台时补一次安装
        checkPendingDownload()
    }

    override fun onPause() {
        AppForeground.active = false
        super.onPause()
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(dlReceiver)
        } catch (e: Exception) {
            // 已注销
        }
        super.onDestroy()
    }

    override fun onBackPressed() {
        web.evaluateJavascript(
            "(function(){try{return window.onNativeBack?window.onNativeBack():false;}catch(e){return false;}})()"
        ) { v ->
            if (v != "true") finish()
        }
    }

    // ---------- 照片与文件 ----------

    private fun chooseImage() {
        AlertDialog.Builder(this)
            .setItems(arrayOf("拍照", "从相册选")) { _, which ->
                if (which == 0) launchCamera() else launchPicker("image/*", REQ_IMAGE)
            }
            .setOnCancelListener { clearFileCb() }
            .show()
    }

    private fun chooseFile() {
        launchPicker("application/json", REQ_FILE)
    }

    private fun launchPicker(mime: String, req: Int) {
        val i = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = mime
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        try {
            startActivityForResult(Intent.createChooser(i, "选择文件"), req)
        } catch (e: Exception) {
            toast("没有可用的文件管理器")
            clearFileCb()
        }
    }

    private fun launchCamera() {
        val dir = getExternalFilesDir(Environment.DIRECTORY_PICTURES)
        if (dir == null) {
            toast("存储不可用")
            clearFileCb()
            return
        }
        val f = File(dir, "cam_" + System.currentTimeMillis() + ".jpg")
        val uri = try {
            FileProvider.getUriForFile(this, packageName + ".fileprovider", f)
        } catch (e: Exception) {
            toast("相机准备失败")
            clearFileCb()
            return
        }
        photoUri = uri
        val i = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
            putExtra(MediaStore.EXTRA_OUTPUT, uri)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivityForResult(i, REQ_CAMERA)
        } catch (e: Exception) {
            toast("没有相机应用")
            clearFileCb()
        }
    }

    private fun clearFileCb() {
        fileCb?.onReceiveValue(null)
        fileCb = null
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        when (req) {
            REQ_CAMERA -> {
                val uri = photoUri
                if (res == RESULT_OK && uri != null) fileCb?.onReceiveValue(arrayOf(uri))
                else fileCb?.onReceiveValue(null)
                fileCb = null
            }
            REQ_IMAGE, REQ_FILE -> {
                val uri = data?.data
                if (res == RESULT_OK && uri != null) fileCb?.onReceiveValue(arrayOf(uri))
                else fileCb?.onReceiveValue(null)
                fileCb = null
            }
        }
    }

    // ---------- 权限 ----------

    fun askPermissions() {
        // 精确闹钟不是运行时权限，只能跳到系统设置里开
        val needExact = Build.VERSION.SDK_INT >= 31 && !Scheduler.canExact(this)
        if (needExact) {
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:" + packageName)
                    )
                )
            } catch (e: Exception) {
                // 有的系统没有这个设置页，忽略
            }
        }
        val want = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            want.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            want.add(Manifest.permission.ACCESS_FINE_LOCATION)
            want.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (Build.VERSION.SDK_INT < 29 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            want.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        if (want.isEmpty()) {
            if (!needExact) toast("权限都开好了")
            return
        }
        requestPermissions(want.toTypedArray(), REQ_PERM)
    }

    override fun onRequestPermissionsResult(
        req: Int,
        perms: Array<out String>,
        res: IntArray
    ) {
        super.onRequestPermissionsResult(req, perms, res)
        WifiWatcher.start(this)
        if (req == REQ_PERM && Build.VERSION.SDK_INT >= 29 && WifiWatcher.hasLocation(this) &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            // 后台读 SSID 需要「始终允许」，单独再问一次
            requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), REQ_PERM_BG)
            return
        }
        WifiWatcher.check(this)
    }

    // ---------- 自动更新 ----------

    fun checkUpdate(manual: Boolean) {
        Store.setLastCheck(this, System.currentTimeMillis())
        Updater.check { rel ->
            if (rel == null) {
                if (manual) toast("检查失败，稍后再试")
                return@check
            }
            if (!Updater.isNewer(rel.tag, BuildConfig.VERSION_NAME)) {
                if (manual) toast("已经是最新版")
                return@check
            }
            var notes = rel.notes.trim()
            if (notes.length > 400) notes = notes.substring(0, 400) + "…"
            val msg = (if (notes.isEmpty()) "" else notes + "\n\n") +
                "下载完成后会拉起安装；首次需要允许「安装未知来源应用」。"
            AlertDialog.Builder(this)
                .setTitle("发现新版本 " + rel.tag)
                .setMessage(msg)
                .setPositiveButton("下载") { _, _ -> startDownload(rel) }
                .setNegativeButton("稍后", null)
                .show()
        }
    }

    private fun startDownload(rel: Updater.Release) {
        try {
            Updater.download(this, rel)
            toast("开始下载，下载完回到应用即可安装")
        } catch (e: Exception) {
            toast("下载失败：" + e.message)
        }
    }

    private fun downloadedFile(): File? {
        val name = Store.downloadName(this)
        if (name.isEmpty()) return null
        val dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return null
        val f = File(dir, name)
        return if (f.exists() && f.length() > 0) f else null
    }

    private fun checkPendingDownload() {
        val id = Store.pendingDownload(this)
        if (id < 0) return
        try {
            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val cur = dm.query(DownloadManager.Query().setFilterById(id)) ?: return
            cur.use {
                if (!it.moveToFirst()) return
                val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                if (status != DownloadManager.STATUS_SUCCESSFUL) return
            }
        } catch (e: Exception) {
            return
        }
        val f = downloadedFile() ?: return
        installOrAsk(f)
    }

    fun canInstall(): Boolean =
        if (Build.VERSION.SDK_INT >= 26) packageManager.canRequestPackageInstalls() else true

    private fun installOrAsk(f: File) {
        // 交给安装流程后就不再反复检查
        Store.setPendingDownload(this, -1L)
        if (canInstall()) {
            install(f)
            return
        }
        pendingInstall = f
        AlertDialog.Builder(this)
            .setTitle("需要允许安装")
            .setMessage("系统要求先允许「抽屉」安装未知来源应用。打开设置把开关打开，回来后会自动继续安装。")
            .setPositiveButton("去设置") { _, _ ->
                try {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + packageName)
                        )
                    )
                } catch (e: Exception) {
                    toast("打不开设置页")
                }
            }
            .setNegativeButton("稍后", null)
            .show()
    }

    private fun install(f: File) {
        try {
            val uri = FileProvider.getUriForFile(this, packageName + ".fileprovider", f)
            val i = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(i)
        } catch (e: Exception) {
            toast("安装失败：" + e.message)
        }
    }

    private fun toast(m: String) {
        Toast.makeText(this, m, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val REQ_CAMERA = 101
        private const val REQ_IMAGE = 102
        private const val REQ_FILE = 103
        private const val REQ_PERM = 104
        private const val REQ_PERM_BG = 105
    }
}
