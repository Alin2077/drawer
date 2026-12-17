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
import android.content.res.Configuration
import android.graphics.Color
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
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.io.File

class MainActivity : Activity() {

    private lateinit var web: WebView
    private var fileCb: ValueCallback<Array<Uri>>? = null
    private var photoUri: Uri? = null
    private var pendingInstall: File? = null
    private var safeBottom = 0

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

        // 全面屏：内容铺到状态栏/导航栏下面，再按真实安全区给页面留白
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT < 35) {
            @Suppress("DEPRECATION")
            window.statusBarColor = Color.TRANSPARENT
            @Suppress("DEPRECATION")
            window.navigationBarColor = Color.TRANSPARENT
        }
        applySystemBarStyle()
        ViewCompat.setOnApplyWindowInsetsListener(web) { _, insets ->
            applyInsets(insets)
            insets
        }
        ViewCompat.requestApplyInsets(web)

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

            override fun onPageCommitVisible(view: WebView, url: String) {
                super.onPageCommitVisible(view, url)
                refreshInsets()
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                refreshInsets()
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

        // 第一次打开就要通知权限：规则触发全靠系统通知，没权限的话后台提醒会静默丢失
        if (Build.VERSION.SDK_INT >= 33 && !Notifier.canNotify(this) && !Store.askedNotify(this)) {
            Store.setAskedNotify(this, true)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_PERM_NOTIFY)
        }
    }

    override fun onResume() {
        super.onResume()
        AppForeground.active = true
        refreshInsets()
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

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applySystemBarStyle()
        refreshInsets()
    }

    // ---------- 安全区 ----------

    private fun isNight(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    /** 状态栏/导航栏图标跟随主题；背景透明，由页面自己留白 */
    private fun applySystemBarStyle() {
        val night = isNight()
        val ctl = WindowCompat.getInsetsController(window, web)
        ctl.isAppearanceLightStatusBars = !night
        ctl.isAppearanceLightNavigationBars = !night
        // 页面还没铺到的地方（安全区、加载那一瞬间）用顶栏同色，避免闪白
        web.setBackgroundColor(if (night) 0xFF1A1D22.toInt() else 0xFFFFFFFF.toInt())
    }

    private fun refreshInsets() {
        val ins = ViewCompat.getRootWindowInsets(web) ?: return
        applyInsets(ins)
    }

    private fun applyInsets(insets: WindowInsetsCompat) {
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        val cut = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        // 减去窗口已经让出来的距离：老系统若已避开状态栏，这里算出来就是 0，不会重复留白
        val loc = IntArray(2)
        web.getLocationOnScreen(loc)
        val root = web.rootView
        val top = (bars.top - loc[1]).coerceAtLeast(0)
        safeBottom = (bars.bottom - (root.height - (loc[1] + web.height))).coerceAtLeast(0)
        val pl = (cut.left - loc[0]).coerceAtLeast(0)
        val pr = (cut.right - (root.width - (loc[0] + web.width))).coerceAtLeast(0)
        // 顶部直接给内边距：正好是状态栏高度，不多不少
        if (web.paddingTop != top || web.paddingLeft != pl || web.paddingRight != pr) {
            web.setPadding(pl, top, pr, web.paddingBottom)
        }
        pushSafeBottom()
    }

    /** 底部安全区交给页面（按钮、提示条自己往上抬）；页面没接住就退回内边距 */
    private fun pushSafeBottom() {
        val js = "(function(){var d=document.documentElement;if(!d)return false;" +
            "d.style.setProperty('--safe-bottom','" + safeBottom + "px');" +
            "return getComputedStyle(d).getPropertyValue('--safe-bottom').trim()==='" + safeBottom + "px';})()"
        web.evaluateJavascript(js) { v ->
            val pb = if (v == "true") 0 else safeBottom
            if (web.paddingBottom != pb) {
                web.setPadding(web.paddingLeft, web.paddingTop, web.paddingRight, pb)
            }
        }
    }

    // ---------- WiFi 选择 ----------

    /** 跳系统 WiFi 设置页：系统页不会把选中的网络回传，这里只用于让用户先连上某个网络。 */
    fun openWifiSettings() {
        val panel = if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_WIFI else null
        val candidates = listOfNotNull(
            panel,
            Settings.ACTION_WIFI_SETTINGS,
            Settings.ACTION_WIRELESS_SETTINGS
        )
        for (a in candidates) {
            try {
                startActivity(Intent(a))
                return
            } catch (e: Exception) {
                // 这个系统没有该设置页，试下一个
            }
        }
        toast("这台手机打不开 WiFi 设置")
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
        if (req == REQ_PERM_NOTIFY) return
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
        private const val REQ_PERM_NOTIFY = 106
    }
}
