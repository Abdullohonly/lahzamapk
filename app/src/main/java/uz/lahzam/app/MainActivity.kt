package uz.lahzam.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.media.MediaScannerConnection
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.max

class MainActivity : ComponentActivity() {

    private val siteHost = BuildConfig.SITE_HOST
    private val brand = Color.parseColor("#FF5A1F")

    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var scrim: View
    private var errorView: View? = null
    private var customView: View? = null
    private var customCb: WebChromeClient.CustomViewCallback? = null

    private var pageReady = false
    private val startedAt = SystemClock.uptimeMillis()
    private var docStartScript = false
    private var bridgeJs = ""

    // fayl tanlash
    private var filePathCb: ValueCallback<Array<Uri>>? = null
    private var chooserParams: WebChromeClient.FileChooserParams? = null
    private var camPhoto: File? = null
    private var camVideo: File? = null
    private var camAsked = false

    // kamera/mikrofon
    private var pendingPerm: PermissionRequest? = null
    private var pendingStorage: (() -> Unit)? = null

    // bo'laklab kelayotgan fayllar (galereya / ulashish)
    private val io = Executors.newSingleThreadExecutor()
    private class Incoming(val name: String, val mime: String, val mode: String, val group: String, val file: File, val out: FileOutputStream)
    private class ShareGroup(val n: Int, val title: String, val text: String) {
        val files = mutableListOf<Pair<File, String>>()
        var finished = 0
    }
    private val incoming = HashMap<String, Incoming>()
    private val groups = HashMap<String, ShareGroup>()

    private var netCb: ConnectivityManager.NetworkCallback? = null

    private val mediaPerms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onMediaPermResult(it) }
    private val cameraForChooser = registerForActivityResult(ActivityResultContracts.RequestPermission()) { openChooser() }
    private val storagePerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val job = pendingStorage
        pendingStorage = null
        if (ok) job?.invoke() else toast("Saqlash uchun xotiraga ruxsat bering")
    }
    private val fileResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { onFileResult(it.resultCode, it.data) }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { !pageReady && SystemClock.uptimeMillis() - startedAt < 3000 }

        WindowCompat.setDecorFitsSystemWindows(window, false)
        root = FrameLayout(this)
        web = WebView(this)
        scrim = View(this)
        root.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(scrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, Gravity.TOP))
        setContentView(root)
        applyColors(brand, brand)

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            (web.layoutParams as FrameLayout.LayoutParams).let {
                it.setMargins(bars.left, bars.top, bars.right, max(bars.bottom, ime.bottom))
                web.layoutParams = it
            }
            (scrim.layoutParams as FrameLayout.LayoutParams).let {
                it.height = bars.top
                scrim.layoutParams = it
            }
            insets
        }

        setupWeb()
        if (savedInstanceState != null && web.restoreState(savedInstanceState) != null) {
            pageReady = true
        } else {
            web.loadUrl(startUrl(intent))
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    customView != null -> hideCustomView()
                    web.canGoBack() -> web.goBack()
                    else -> moveTaskToBack(true)
                }
            }
        })

        watchNetwork()
        checkUpdate()
    }

    private fun startUrl(i: Intent?): String {
        val d = i?.data
        if (d != null && d.scheme == "https" && d.host == siteHost) return d.toString()
        return BuildConfig.SITE_URL + "?source=app"
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val d = intent.data
        if (d != null && d.scheme == "https" && d.host == siteHost) web.loadUrl(d.toString())
    }

    // ---------------- WebView ----------------

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWeb() {
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        val s = web.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        @Suppress("DEPRECATION")
        s.databaseEnabled = true
        s.mediaPlaybackRequiresUserGesture = false
        s.allowFileAccess = false
        s.allowContentAccess = true
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
        s.setSupportZoom(false)
        s.builtInZoomControls = false
        s.displayZoomControls = false
        s.javaScriptCanOpenWindowsAutomatically = true
        s.setSupportMultipleWindows(false)
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        s.cacheMode = WebSettings.LOAD_DEFAULT
        s.textZoom = 100
        s.userAgentString = userAgent(s.userAgentString)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(s, false)
        }

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)

        web.overScrollMode = View.OVER_SCROLL_NEVER
        web.isVerticalScrollBarEnabled = false
        web.setBackgroundColor(Color.TRANSPARENT)

        setupBridge()
        web.webViewClient = Client()
        web.webChromeClient = Chrome()
        web.setDownloadListener { url, ua, cd, mime, _ -> download(url, ua, cd, mime) }
    }

    /** Google "embedded WebView" deb bloklamasligi uchun "; wv" belgisi olib tashlanadi; sayt ilovani taniydi */
    private fun userAgent(def: String): String {
        val ua = def.replace("; wv)", ")").replace(Regex("Version/\\d+(\\.\\d+)* "), "")
        return "$ua LahzamApp/${BuildConfig.VERSION_NAME}"
    }

    private inner class JsBridge {
        @JavascriptInterface
        fun postMessage(s: String) {
            runOnUiThread { if (Uri.parse(web.url ?: "").host == siteHost) onBridge(s) }
        }
    }

    private fun setupBridge() {
        bridgeJs = assets.open("lahzam-bridge.js").bufferedReader().use { it.readText() }
            .replace("%VERSION%", BuildConfig.VERSION_NAME)
        val origins = setOf("https://$siteHost")
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(web, "LahzamAndroid", origins) { _, message, _, isMainFrame, _ ->
                val d = message.data
                if (isMainFrame && d != null) onBridge(d)
            }
        } else {
            web.addJavascriptInterface(JsBridge(), "LahzamAndroid")
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, bridgeJs, origins)
            docStartScript = true
        }
    }

    private fun injectFallback(url: String?) {
        if (!docStartScript && Uri.parse(url ?: "").host == siteHost) web.evaluateJavascript(bridgeJs, null)
    }

    private fun isInApp(host: String?): Boolean {
        val h = host?.lowercase() ?: return false
        return h == siteHost || h == "img.lahzam.uz" ||
            Regex("^accounts\\.google\\.[a-z.]+$").matches(h) ||
            h == "accounts.youtube.com" || h.endsWith(".gstatic.com")
    }

    private fun route(uri: Uri): Boolean {
        when (uri.scheme?.lowercase()) {
            null, "javascript", "about", "blob", "data" -> return false
            "http", "https" -> {
                if (isInApp(uri.host)) return false
                openExternal(uri)
                return true
            }
            "intent" -> {
                try {
                    val i = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME)
                    val d = i.data
                    if (d != null && d.host == siteHost) {
                        web.loadUrl(d.toString())
                        return true
                    }
                    i.addCategory(Intent.CATEGORY_BROWSABLE)
                    i.component = null
                    i.selector = null
                    try {
                        startActivity(i)
                    } catch (e: ActivityNotFoundException) {
                        val fb = i.getStringExtra("browser_fallback_url")
                        if (fb != null) openExternal(Uri.parse(fb)) else toast("Bu havolani ochadigan ilova topilmadi")
                    }
                } catch (e: Exception) {
                    toast("Havolani ochib bo‘lmadi")
                }
                return true
            }
            else -> {
                openExternal(uri)
                return true
            }
        }
    }

    private fun openExternal(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (e: ActivityNotFoundException) {
            toast("Bu havolani ochadigan ilova topilmadi")
        }
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            return route(request.url)
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            hideError()
            injectFallback(url)
        }

        override fun onPageCommitVisible(view: WebView, url: String?) {
            pageReady = true
        }

        override fun onPageFinished(view: WebView, url: String?) {
            pageReady = true
            injectFallback(url)
            CookieManager.getInstance().flush()
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) {
                pageReady = true
                showError()
            }
        }

        @androidx.annotation.RequiresApi(26)
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            // WebView jarayoni to'xtadi: ilovani yopmasdan yangidan ochamiz
            root.removeView(web)
            web.destroy()
            recreate()
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onPermissionRequest(request: PermissionRequest) {
            runOnUiThread { handlePermission(request) }
        }

        override fun onPermissionRequestCanceled(request: PermissionRequest) {
            if (pendingPerm == request) pendingPerm = null
        }

        override fun onShowFileChooser(view: WebView, cb: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            filePathCb?.onReceiveValue(null)
            filePathCb = cb
            chooserParams = params
            if (wantsMedia(params) && !granted(Manifest.permission.CAMERA) && !camAsked) {
                camAsked = true
                cameraForChooser.launch(Manifest.permission.CAMERA)
            } else {
                openChooser()
            }
            return true
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (customView != null) {
                callback.onCustomViewHidden()
                return
            }
            customView = view
            customCb = callback
            view.setBackgroundColor(Color.BLACK)
            (window.decorView as FrameLayout).addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            WindowInsetsControllerCompat(window, window.decorView).apply {
                hide(WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }

        override fun onHideCustomView() {
            hideCustomView()
        }

        override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean = false
    }

    private fun hideCustomView() {
        val v = customView ?: return
        (window.decorView as FrameLayout).removeView(v)
        customView = null
        customCb?.onCustomViewHidden()
        customCb = null
        WindowInsetsControllerCompat(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
    }

    // ---------------- Kamera va mikrofon ----------------

    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun handlePermission(request: PermissionRequest) {
        if (request.origin?.host != siteHost) {
            request.deny()
            return
        }
        val supported = request.resources.filter {
            it == PermissionRequest.RESOURCE_VIDEO_CAPTURE || it == PermissionRequest.RESOURCE_AUDIO_CAPTURE
        }
        if (supported.isEmpty()) {
            request.deny()
            return
        }
        val need = supported.map {
            if (it == PermissionRequest.RESOURCE_VIDEO_CAPTURE) Manifest.permission.CAMERA else Manifest.permission.RECORD_AUDIO
        }.filter { !granted(it) }
        if (need.isEmpty()) {
            request.grant(supported.toTypedArray())
            return
        }
        pendingPerm?.deny()
        pendingPerm = request
        mediaPerms.launch(need.toTypedArray())
    }

    private fun onMediaPermResult(result: Map<String, Boolean>) {
        val req = pendingPerm
        pendingPerm = null
        if (req != null) {
            val ok = req.resources.filter {
                (it == PermissionRequest.RESOURCE_VIDEO_CAPTURE && granted(Manifest.permission.CAMERA)) ||
                    (it == PermissionRequest.RESOURCE_AUDIO_CAPTURE && granted(Manifest.permission.RECORD_AUDIO))
            }
            if (ok.isEmpty()) req.deny() else req.grant(ok.toTypedArray())
        }
        val blocked = result.filter { !it.value && !shouldShowRequestPermissionRationale(it.key) }.keys
        if (blocked.isNotEmpty()) settingsDialog(blocked)
    }

    private fun settingsDialog(perms: Collection<String>) {
        val what = perms.joinToString(" va ") { if (it == Manifest.permission.CAMERA) "kamera" else "mikrofon" }
        AlertDialog.Builder(this)
            .setTitle("Ruxsat o‘chirilgan")
            .setMessage("Lahzam’ga $what ruxsati berilmagan. Sozlamalar → Ruxsatlar bo‘limida yoqing.")
            .setPositiveButton("Sozlamalarni ochish") { _, _ ->
                try {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
                } catch (_: Exception) {}
            }
            .setNegativeButton("Bekor qilish", null)
            .show()
    }

    // ---------------- Fayl tanlash (rasm, video) ----------------

    private fun mimeList(accept: Array<String>?): List<String> {
        val out = mutableListOf<String>()
        accept?.forEach { a ->
            a.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.forEach { t ->
                if (t.startsWith(".")) {
                    MimeTypeMap.getSingleton().getMimeTypeFromExtension(t.substring(1))?.let { out += it }
                } else {
                    out += t
                }
            }
        }
        return out.distinct()
    }

    private fun wantsMedia(p: WebChromeClient.FileChooserParams): Boolean {
        val m = mimeList(p.acceptTypes)
        return m.isEmpty() || m.any { it.startsWith("image/") || it.startsWith("video/") || it == "*/*" }
    }

    private fun camFile(name: String): File {
        val dir = File(cacheDir, "camera").apply { mkdirs() }
        return File(dir, name)
    }

    private fun uriFor(f: File): Uri = FileProvider.getUriForFile(this, "$packageName.files", f)

    private fun captureIntent(action: String, file: File): Intent? {
        val i = Intent(action)
        if (i.resolveActivity(packageManager) == null) return null
        val u = uriFor(file)
        i.putExtra(MediaStore.EXTRA_OUTPUT, u)
        i.clipData = ClipData.newRawUri("", u)
        i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return i
    }

    private fun openChooser() {
        val p = chooserParams ?: return
        val cb = filePathCb ?: return
        val mimes = mimeList(p.acceptTypes)
        val img = mimes.isEmpty() || mimes.any { it.startsWith("image/") || it == "*/*" }
        val vid = mimes.isEmpty() || mimes.any { it.startsWith("video/") || it == "*/*" }
        val ts = System.currentTimeMillis()
        camPhoto = null
        camVideo = null
        val cams = mutableListOf<Intent>()
        if (granted(Manifest.permission.CAMERA)) {
            if (img) {
                val f = camFile("IMG_$ts.jpg")
                captureIntent(MediaStore.ACTION_IMAGE_CAPTURE, f)?.let { cams += it; camPhoto = f }
            }
            if (vid) {
                val f = camFile("VID_$ts.mp4")
                captureIntent(MediaStore.ACTION_VIDEO_CAPTURE, f)?.let { cams += it; camVideo = f }
            }
        }
        try {
            if (p.isCaptureEnabled && cams.isNotEmpty()) {
                fileResult.launch(cams.first())
                return
            }
            val pick = Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = if (mimes.size == 1) mimes[0] else "*/*"
                if (mimes.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, mimes.toTypedArray())
                if (p.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
            val chooser = Intent.createChooser(pick, "Tanlang")
            if (cams.isNotEmpty()) chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, cams.toTypedArray())
            fileResult.launch(chooser)
        } catch (e: ActivityNotFoundException) {
            cb.onReceiveValue(null)
            filePathCb = null
            toast("Fayl tanlash oynasini ochib bo‘lmadi")
        }
    }

    private fun onFileResult(code: Int, data: Intent?) {
        val cb = filePathCb ?: return
        filePathCb = null
        var result: Array<Uri>? = null
        if (code == RESULT_OK) {
            val list = mutableListOf<Uri>()
            data?.clipData?.let { c -> for (i in 0 until c.itemCount) c.getItemAt(i).uri?.let { list += it } }
            if (list.isEmpty()) data?.data?.let { list += it }
            if (list.isEmpty()) {
                listOf(camPhoto, camVideo).forEach { f -> if (f != null && f.exists() && f.length() > 0) list += uriFor(f) }
            }
            if (list.isNotEmpty()) result = list.toTypedArray()
        }
        cb.onReceiveValue(result)
    }

    // ---------------- Sayt bilan aloqa (saqlash, ulashish, rang) ----------------

    private fun onBridge(raw: String) {
        val j = try { JSONObject(raw) } catch (e: Exception) { return }
        when (j.optString("t")) {
            "fs" -> {
                val id = j.optString("id")
                val mime = j.optString("mime")
                val name = fileName(j.optString("name"), mime)
                val mode = j.optString("mode")
                val group = j.optString("g")
                io.execute {
                    try {
                        val dir = File(cacheDir, "share").apply { mkdirs() }
                        val f = File(dir, "${id}_$name")
                        synchronized(incoming) { incoming[id] = Incoming(name, mime, mode, group, f, FileOutputStream(f)) }
                    } catch (_: Exception) {}
                }
            }
            "fc" -> {
                val id = j.optString("id")
                val d = j.optString("d")
                io.execute {
                    val inc = synchronized(incoming) { incoming[id] } ?: return@execute
                    try { inc.out.write(Base64.decode(d, Base64.DEFAULT)) } catch (_: Exception) {}
                }
            }
            "fx" -> {
                val id = j.optString("id")
                io.execute {
                    val inc = synchronized(incoming) { incoming.remove(id) } ?: return@execute
                    try { inc.out.close() } catch (_: Exception) {}
                    inc.file.delete()
                }
                toast("Faylni olib bo‘lmadi")
            }
            "fe" -> {
                val id = j.optString("id")
                io.execute {
                    val inc = synchronized(incoming) { incoming.remove(id) } ?: return@execute
                    try { inc.out.close() } catch (_: Exception) {}
                    runOnUiThread { fileDone(inc) }
                }
            }
            "sg" -> groups[j.optString("g")] = ShareGroup(j.optInt("n"), j.optString("title"), j.optString("text"))
            "share" -> shareText(j.optString("title"), j.optString("text"))
            "theme" -> {
                val top = parseColor(j.optString("top")) ?: brand
                val bottom = parseColor(j.optString("bottom")) ?: top
                applyColors(top, bottom)
            }
            "toast" -> toast(j.optString("m"))
        }
    }

    private fun fileDone(inc: Incoming) {
        if (inc.mode == "share") {
            val g = groups[inc.group] ?: ShareGroup(1, "", "").also { groups[inc.group] = it }
            g.files += inc.file to inc.mime
            g.finished++
            if (g.finished >= g.n) {
                groups.remove(inc.group)
                shareFiles(g)
            }
            return
        }
        val job = { io.execute { val ok = saveToGallery(inc.file, inc.name, inc.mime); runOnUiThread { toast(if (ok) "✅ Galereyaga saqlandi" else "Saqlab bo‘lmadi") } } }
        if (Build.VERSION.SDK_INT < 29 && !granted(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
            pendingStorage = { job() }
            storagePerm.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            job()
        }
    }

    private fun fileName(raw: String, mime: String): String {
        var n = raw.replace(Regex("[\\\\/:*?\"<>|\\n\\r]"), "_").trim().take(80)
        if (n.isEmpty()) n = "lahzam-${System.currentTimeMillis()}"
        if (!n.contains('.')) {
            MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)?.let { n += ".$it" }
        }
        return n
    }

    private fun mimeOf(name: String, mime: String): String {
        if (mime.isNotBlank()) return mime
        val ext = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    private fun publicDir(mime: String): String = when {
        mime.startsWith("image/") -> Environment.DIRECTORY_PICTURES
        mime.startsWith("video/") -> Environment.DIRECTORY_MOVIES
        mime.startsWith("audio/") -> Environment.DIRECTORY_MUSIC
        else -> Environment.DIRECTORY_DOWNLOADS
    }

    private fun saveToGallery(src: File, name: String, mime0: String): Boolean {
        val mime = mimeOf(name, mime0)
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val collection = when {
                    mime.startsWith("image/") -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    mime.startsWith("video/") -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    mime.startsWith("audio/") -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                    else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI
                }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, publicDir(mime) + "/Lahzam")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(collection, values) ?: return false
                contentResolver.openOutputStream(uri)?.use { o -> src.inputStream().use { it.copyTo(o) } }
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                contentResolver.update(uri, values, null, null)
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(publicDir(mime)), "Lahzam").apply { mkdirs() }
                var f = File(dir, name)
                var k = 1
                while (f.exists()) f = File(dir, name.substringBeforeLast('.') + " (${k++})." + name.substringAfterLast('.', "bin"))
                src.copyTo(f, overwrite = true)
                MediaScannerConnection.scanFile(this, arrayOf(f.absolutePath), arrayOf(mime), null)
            }
            true
        } catch (e: Exception) {
            false
        } finally {
            src.delete()
        }
    }

    private fun shareText(title: String, text: String) {
        if (text.isBlank()) return
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            if (title.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, title)
        }
        try { startActivity(Intent.createChooser(i, "Ulashish")) } catch (_: Exception) {}
    }

    private fun shareFiles(g: ShareGroup) {
        val uris = ArrayList(g.files.map { uriFor(it.first) })
        if (uris.isEmpty()) return
        val mimes = g.files.map { mimeOf(it.first.name, it.second) }.distinct()
        val type = if (mimes.size == 1) mimes[0] else mimes.map { it.substringBefore('/') }.distinct().let { if (it.size == 1) "${it[0]}/*" else "*/*" }
        val i = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        i.type = type
        if (g.text.isNotBlank()) i.putExtra(Intent.EXTRA_TEXT, g.text)
        val clip = ClipData.newRawUri("", uris[0])
        for (k in 1 until uris.size) clip.addItem(ClipData.Item(uris[k]))
        i.clipData = clip
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { startActivity(Intent.createChooser(i, "Ulashish")) } catch (_: Exception) { toast("Ulashib bo‘lmadi") }
    }

    private fun download(url: String, ua: String, cd: String?, mime: String?) {
        if (url.startsWith("blob:") || url.startsWith("data:")) {
            web.evaluateJavascript("window.__lzSaveUrl && window.__lzSaveUrl(${JSONObject.quote(url)}, '')", null)
            return
        }
        if (!url.startsWith("https://") && !url.startsWith("http://")) return
        if (Build.VERSION.SDK_INT < 29 && !granted(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
            pendingStorage = { download(url, ua, cd, mime) }
            storagePerm.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        try {
            val name = URLUtil.guessFileName(url, cd, mime)
            val m = mimeOf(name, mime ?: "")
            val req = DownloadManager.Request(Uri.parse(url)).apply {
                setMimeType(m)
                addRequestHeader("User-Agent", ua)
                CookieManager.getInstance().getCookie(url)?.let { addRequestHeader("Cookie", it) }
                setTitle(name)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(publicDir(m), "Lahzam/$name")
            }
            (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            toast("⬇️ Yuklab olinmoqda…")
        } catch (e: Exception) {
            openExternal(Uri.parse(url))
        }
    }

    // ---------------- Ranglar ----------------

    private fun parseColor(s: String?): Int? {
        val v = s?.trim()?.lowercase() ?: return null
        if (v.isEmpty()) return null
        return try {
            if (v.startsWith("#")) {
                val hex = if (v.length == 4) "#" + v.substring(1).map { "$it$it" }.joinToString("") else v
                Color.parseColor(hex)
            } else {
                val m = Regex("rgba?\\(([^)]+)\\)").find(v) ?: return null
                val p = m.groupValues[1].split(',', ' ', '/').filter { it.isNotBlank() }
                if (p.size < 3) return null
                val a = if (p.size >= 4) p[3].toFloat() else 1f
                if (a < 0.05f) return null
                Color.rgb(p[0].toFloat().toInt(), p[1].toFloat().toInt(), p[2].toFloat().toInt())
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun isLight(c: Int): Boolean {
        fun ch(x: Int): Double { val v = x / 255.0; return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4) }
        val l = 0.2126 * ch(Color.red(c)) + 0.7152 * ch(Color.green(c)) + 0.0722 * ch(Color.blue(c))
        return l > 0.45
    }

    private fun applyColors(top: Int, bottom: Int) {
        scrim.setBackgroundColor(top)
        root.setBackgroundColor(bottom)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLight(top)
            isAppearanceLightNavigationBars = isLight(bottom)
        }
    }

    // ---------------- Internet yo'q ----------------

    private fun showError() {
        if (errorView != null) return
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(brand)
            setPadding(64, 64, 64, 64)
            isClickable = true
        }
        box.addView(TextView(this).apply {
            text = "📡"
            textSize = 48f
            gravity = Gravity.CENTER
        })
        box.addView(TextView(this).apply {
            text = "Internet bilan aloqa yo‘q"
            setTextColor(Color.WHITE)
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 8)
        })
        box.addView(TextView(this).apply {
            text = "Internetni tekshiring. Ulangan zahoti Lahzam o‘zi qayta ochiladi."
            setTextColor(Color.WHITE)
            alpha = 0.9f
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 40)
        })
        box.addView(Button(this).apply {
            text = "Qayta urinish"
            isAllCaps = false
            setOnClickListener { retry() }
        })
        errorView = box
        root.addView(box, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        applyColors(brand, brand)
    }

    private fun hideError() {
        errorView?.let { root.removeView(it) }
        errorView = null
    }

    private fun retry() {
        hideError()
        val u = web.url
        if (u.isNullOrEmpty() || u.startsWith("about:") || u.startsWith("data:")) web.loadUrl(startUrl(null)) else web.reload()
    }

    private fun watchNetwork() {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                runOnUiThread { if (errorView != null) retry() }
            }
        }
        try {
            cm.registerDefaultNetworkCallback(cb)
            netCb = cb
        } catch (_: Exception) {}
    }

    // ---------------- Ilova yangilanishi ----------------

    private fun checkUpdate() {
        val prefs = getSharedPreferences("lahzam", MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("upd_at", 0) < 6 * 3600_000L) return
        Thread {
            try {
                val c = URL(BuildConfig.UPDATE_API).openConnection() as HttpURLConnection
                c.connectTimeout = 8000
                c.readTimeout = 8000
                c.setRequestProperty("Accept", "application/vnd.github+json")
                if (c.responseCode != 200) return@Thread
                val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                val tag = j.optString("tag_name")
                val code = tag.substringAfterLast('.').toIntOrNull() ?: return@Thread
                prefs.edit().putLong("upd_at", now).apply()
                if (code > BuildConfig.VERSION_CODE) runOnUiThread { if (!isFinishing) showUpdate(tag.removePrefix("v")) }
            } catch (_: Exception) {}
        }.start()
    }

    private fun showUpdate(ver: String) {
        AlertDialog.Builder(this)
            .setTitle("Lahzam ilovasi yangilandi")
            .setMessage("Yangi versiya $ver tayyor. Yuklab oling va o‘rnating: akkauntingiz va yozishmalaringiz joyida qoladi.")
            .setPositiveButton("Yuklab olish") { _, _ -> openExternal(Uri.parse(BuildConfig.APK_URL)) }
            .setNegativeButton("Keyinroq", null)
            .show()
    }

    // ---------------- Hayot sikli ----------------

    private fun toast(m: String) {
        if (m.isNotBlank()) Toast.makeText(this, m, Toast.LENGTH_SHORT).show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
    }

    override fun onPause() {
        web.onPause()
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onDestroy() {
        netCb?.let { cb -> try { (getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(cb) } catch (_: Exception) {} }
        io.shutdown()
        try { web.destroy() } catch (_: Exception) {}
        super.onDestroy()
    }
}
