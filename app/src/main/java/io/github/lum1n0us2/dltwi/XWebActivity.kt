package io.github.lum1n0us2.dltwi

import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceError
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.Executors

class XWebActivity : ThemedActivity() {
    companion object {
        const val ACCOUNT = 13
        const val POST = 14
        const val CLEARED = RESULT_FIRST_USER
        const val OTHER_METHOD = RESULT_FIRST_USER + 1
        private val cookieWrites = Executors.newSingleThreadExecutor()
    }

    private lateinit var browser: WebView
    private lateinit var hint: TextView
    private lateinit var id: String
    private val managing get() = id.isEmpty()
    private val selectedUrl get() = if (managing) "https://x.com/home" else "https://x.com/i/status/$id"
    private val videos = linkedSetOf<String>()
    private var generation = 0
    private var loginInProgress = false
    private var active = false
    private var clearing = false
    private var attempts = 0
    private var previous: String? = null
    private val scan = Runnable { readPost(false) }
    private val script by lazy { assets.open("visible-post.js").bufferedReader().use { it.readText() } }

    private fun persist() {
        if (clearing) return
        // WebView owns its persistent cookies. Do not read or duplicate their values.
        val cookies = CookieManager.getInstance()
        cookieWrites.execute { cookies.flush() }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        id = intent.getStringExtra("id").orEmpty()
        if (intent.hasExtra("id") && !id.matches(Regex("[1-9][0-9]{0,19}"))) return finish()
        loginInProgress = state?.getBoolean("login") == true
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val root = column().apply { setBackgroundColor(getColor(R.color.page)) }
        if (Build.VERSION.SDK_INT >= 30) {
            if (Build.VERSION.SDK_INT < 35) window.setDecorFitsSystemWindows(false)
            root.setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or
                    WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        val bar = root.put(row())
        bar.put(action("닫기") { finish() }, width = ViewGroup.LayoutParams.WRAP_CONTENT)
        bar.put(label("x.com", 16, bold = true), width = 0, weight = 1f, left = 4)
        bar.put(action("로그인") {
            loginInProgress = true
            stopScanning()
            browser.loadUrl("https://x.com/i/flow/login")
        },
            width = ViewGroup.LayoutParams.WRAP_CONTENT)
        if (managing) bar.put(action("로그아웃") { clearLogin() }, width = ViewGroup.LayoutParams.WRAP_CONTENT)
        else bar.put(action("다른 방법") { setResult(OTHER_METHOD); finish() }, width = ViewGroup.LayoutParams.WRAP_CONTENT)
        val web = runCatching { WebView(this) }.getOrElse {
            Toast.makeText(this, "Android 시스템 WebView를 업데이트해 주세요.", Toast.LENGTH_LONG).show()
            if (!managing) setResult(OTHER_METHOD)
            return finish()
        }
        browser = root.put(web, height = 0, weight = 1f)
        val controls = root.put(column()).apply { setPadding(dp(16), dp(8), dp(16), dp(10)) }
        hint = controls.put(label(if (managing) "같은 계정을 계속 사용해요. 로그인한 뒤 닫기를 누르세요."
            else "원문에서 미디어를 찾고 있어요.", 14, R.color.muted))
        hint.accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
        if (!managing) {
            val actions = controls.put(row(), top = 6)
            actions.put(action("원문 열기") { browser.loadUrl(selectedUrl) }, width = ViewGroup.LayoutParams.WRAP_CONTENT)
            actions.put(action("다시 찾기", true) { readPost(true) }, width = 0, weight = 1f, left = 6)
        }
        setContentView(root)

        browser.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mediaPlaybackRequiresUserGesture = true
            cacheMode = WebSettings.LOAD_NO_CACHE
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(browser, false)
        }
        browser.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                val allowed = XPage.navigable(request.url.toString())
                if (!allowed) hint.text = "X 안에서만 이동할 수 있어요. X 계정으로 직접 로그인해 주세요."
                return !allowed
            }
            override fun onPageStarted(view: WebView, url: String, icon: android.graphics.Bitmap?) {
                stopScanning()
                videos.clear()
                if (!XPage.navigable(url)) view.stopLoading()
            }
            override fun onLoadResource(view: WebView, url: String) {
                if (!XPage.playable(url) || XPage.key(url) == null) return
                if (videos.size >= 96) videos.remove(videos.first())
                if (videos.add(url) && !managing && active && XPage.matches(view.url.orEmpty(), id)) {
                    if (attempts >= 24) attempts = 20
                    schedule()
                }
            }
            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                visited(url)
            }
            override fun onPageFinished(view: WebView, url: String) {
                if (url == view.url) visited(url)
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    stopScanning()
                    hint.text = "X에 연결하지 못했어요. 네트워크를 확인하고 다시 시도해 주세요."
                }
            }
        }
        browser.loadUrl(selectedUrl)
    }

    override fun onSaveInstanceState(out: Bundle) {
        out.putBoolean("login", loginInProgress)
        super.onSaveInstanceState(out)
    }

    private fun visited(url: String) {
        if (isFinishing || isDestroyed || clearing || !XPage.navigable(url)) return
        val path = URI(url).path.trimEnd('/')
        if (path == "/login" || path.startsWith("/i/flow/login")) loginInProgress = true
        if (path == "/home") {
            persist()
            if (!managing && loginInProgress) {
                loginInProgress = false
                browser.loadUrl(selectedUrl)
                return
            }
        }
        if (managing) return
        stopScanning()
        if (XPage.matches(url, id)) {
            loginInProgress = false
            hint.text = "미디어를 찾으면 선택 화면으로 돌아가요."
            schedule()
        } else {
            hint.text = if (loginInProgress) "로그인하면 원래 게시물로 돌아가요."
                else "원문 열기를 눌러 선택한 게시물로 돌아가세요."
        }
    }

    private fun stopScanning() {
        generation++
        browser.removeCallbacks(scan)
        previous = null
        attempts = 0
    }

    private fun schedule() {
        if (managing || !active || clearing || isFinishing || isDestroyed || attempts >= 25) return
        browser.removeCallbacks(scan)
        browser.postDelayed(scan, 700L)
    }

    private fun readPost(manual: Boolean) {
        if (!active || managing || isFinishing || isDestroyed || clearing) return
        browser.removeCallbacks(scan)
        if (!XPage.matches(browser.url.orEmpty(), id)) {
            hint.text = "로그인한 다음 원문 열기를 눌러 주세요."
            return
        }
        if (!manual) attempts++
        val before = ++generation
        browser.evaluateJavascript(script + "('$id')") { value ->
            if (!active || isFinishing || isDestroyed || before != generation || !XPage.matches(browser.url.orEmpty(), id))
                return@evaluateJavascript
            val data = runCatching { JSONObject(value) }.getOrNull()
            val media = data?.optJSONArray("media")
            if (data == null || media == null || media.length() !in 1..4) {
                previous = null
                if (manual || attempts >= 12)
                    hint.text = "사진이나 영상이 보이지 않으면 로그인과 팔로우 승인 여부를 확인하세요."
                if (!manual) schedule()
                return@evaluateJavascript
            }
            val result = runCatching { XPage.attach(id, data, videos) }.getOrNull()
            if (result == null) {
                hint.text = "원문을 다시 열어 주세요."
                return@evaluateJavascript
            }
            val missing = (0 until media.length()).count { i ->
                media.getJSONObject(i).optJSONArray("links")?.length() == 0
            }
            fun done() {
                stopScanning()
                setResult(RESULT_OK, Intent().putExtra("media", result))
                finish()
            }
            if (missing == 0) {
                if (manual || previous == result) done()
                else {
                    previous = result
                    schedule()
                }
            } else if (!manual || missing == media.length()) {
                previous = null
                hint.text = "원문에서 영상을 재생해 주세요. 찾지 못하면 다시 찾기를 누르세요."
                if (!manual) schedule()
            } else AlertDialog.Builder(this).setTitle("아직 읽지 못한 영상이 " + missing + "개 있어요")
                .setMessage("각 영상을 한 번씩 재생하고 다시 찾거나, 지금 보이는 파일만 선택할 수 있어요.")
                .setPositiveButton("찾은 파일 보기") { _, _ -> done() }
                .setNegativeButton("돌아가기", null).show()
        }
    }

    private fun clearLogin() {
        AlertDialog.Builder(this).setTitle("이 앱의 X 로그인 기록을 지울까요?")
            .setMessage("dlTwi의 웹 로그인 정보와 캐시를 삭제해요. 다운로드 기록과 파일은 남아요.")
            .setNeutralButton("취소", null).setPositiveButton("지우기") { _, _ ->
                clearing = true
                stopScanning()
                browser.stopLoading()
                browser.clearCache(true)
                browser.clearHistory()
                WebStorage.getInstance().deleteAllData()
                CookieManager.getInstance().removeAllCookies {
                    CookieManager.getInstance().flush()
                    setResult(CLEARED)
                    finish()
                }
            }.show()
    }

    override fun onPause() {
        active = false
        if (::browser.isInitialized) {
            stopScanning()
            browser.onPause()
            persist()
        }
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        active = true
        if (::browser.isInitialized) {
            browser.onResume()
            if (!managing && XPage.matches(browser.url.orEmpty(), id)) schedule()
        }
    }

    override fun onDestroy() {
        generation++
        if (::browser.isInitialized) {
            (browser.parent as? ViewGroup)?.removeView(browser)
            browser.destroy()
        }
        super.onDestroy()
    }
}
