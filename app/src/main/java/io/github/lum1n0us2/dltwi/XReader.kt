package io.github.lum1n0us2.dltwi

import android.app.AlertDialog
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceError
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.Executors

/** One WebView profile, with a bounded read of just the requested status. */
internal class XReader(
    val browser: WebView,
    val id: String,
    val selectedUrl: String,
    private val notice: (String) -> Unit,
    private val blocked: ((String) -> Unit)? = null,
    private val found: (String) -> Unit
) {
    companion object {
        private val cookieWrites = Executors.newSingleThreadExecutor()
    }
    private val managing get() = id.isEmpty()
    private var disposed = false
    private val videos = linkedSetOf<String>()
    private var generation = 0
    var loginInProgress = false
    private var active = false
    var clearing = false
    private var attempts = 0
    private var previous: String? = null
    private val scan = Runnable { readPost(false) }
    private val script by lazy { browser.context.assets.open("visible-post.js").bufferedReader().use { it.readText() } }

    private fun persist() {
        if (clearing) return
        // WebView owns its persistent cookies. Do not read or duplicate their values.
        val cookies = CookieManager.getInstance()
        cookieWrites.execute { cookies.flush() }
    }

    init {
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
                if (!allowed) notice("X 안에서만 이동할 수 있어요. X 계정으로 직접 로그인해 주세요.")
                return !allowed
            }
            override fun onPageStarted(view: WebView, url: String, icon: android.graphics.Bitmap?) {
                stopScanning()
                videos.clear()
                if (!XPage.navigable(url)) view.stopLoading()
                else if (blocked != null) visited(url)
            }
            override fun onLoadResource(view: WebView, url: String) {
                if (disposed || managing || !XPage.playable(url) || XPage.key(url) == null) return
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
                    (blocked ?: notice)("X에 연결하지 못했어요. 네트워크를 확인하고 다시 시도해 주세요.")
                }
            }
        }
    }

    fun login() {
        stopScanning()
        loginInProgress = true
        browser.loadUrl("https://x.com/i/flow/login")
    }

    private fun visited(url: String) {
        if (disposed || clearing || !XPage.navigable(url)) return
        val path = URI(url).path.trimEnd('/')
        if (path == "/login" || path.startsWith("/i/flow/login")) loginInProgress = true
        if (blocked != null && (loginInProgress || path == "/home")) {
            blocked.invoke("X 계정에서 로그인한 뒤 다시 찾아보세요.")
            return
        }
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
            notice("미디어를 찾으면 선택 화면으로 돌아가요.")
            schedule()
        } else {
            notice(if (loginInProgress) "로그인하면 원래 게시물로 돌아가요."
                else "원문 열기를 눌러 선택한 게시물로 돌아가세요.")
        }
    }

    private fun stopScanning() {
        generation++
        browser.removeCallbacks(scan)
        previous = null
        attempts = 0
    }

    private fun schedule() {
        if (managing || !active || clearing || disposed || attempts >= 25) return
        browser.removeCallbacks(scan)
        browser.postDelayed(scan, 700L)
    }

    fun readPost(manual: Boolean) {
        if (!active || managing || disposed || clearing) return
        browser.removeCallbacks(scan)
        if (!XPage.matches(browser.url.orEmpty(), id)) {
            notice("로그인한 다음 원문 열기를 눌러 주세요.")
            return
        }
        if (!manual) attempts++
        val before = ++generation
        browser.evaluateJavascript(script + "('$id')") { value ->
            if (!active || disposed || before != generation || !XPage.matches(browser.url.orEmpty(), id))
                return@evaluateJavascript
            val data = runCatching { JSONObject(value) }.getOrNull()
            val media = data?.optJSONArray("media")
            if (data == null || media == null || media.length() !in 1..4) {
                previous = null
                if (manual || attempts >= 12)
                    notice("사진이나 영상이 보이지 않으면 로그인과 팔로우 승인 여부를 확인하세요.")
                if (!manual) schedule()
                return@evaluateJavascript
            }
            val result = runCatching { XPage.attach(id, data, videos) }.getOrNull()
            if (result == null) {
                notice("원문을 다시 열어 주세요.")
                return@evaluateJavascript
            }
            val missing = (0 until media.length()).count { i ->
                media.getJSONObject(i).optJSONArray("links")?.length() == 0
            }
            fun done() {
                stopScanning()
                found(result)
            }
            if (missing == 0) {
                if (manual || previous == result) done()
                else {
                    previous = result
                    schedule()
                }
            } else if (!manual || missing == media.length()) {
                previous = null
                notice("원문에서 영상을 재생해 주세요. 찾지 못하면 다시 찾기를 누르세요.")
                if (!manual) schedule()
            } else AlertDialog.Builder(browser.context).setTitle("아직 읽지 못한 영상이 " + missing + "개 있어요")
                .setMessage("각 영상을 한 번씩 재생하고 다시 찾거나, 지금 보이는 파일만 선택할 수 있어요.")
                .setPositiveButton("찾은 파일 보기") { _, _ -> done() }
                .setNegativeButton("돌아가기", null).show()
        }
    }

    fun pause() {
        active = false
        stopScanning()
        browser.onPause()
        persist()
    }

    fun resume() {
        active = true
        browser.onResume()
        if (!managing && XPage.matches(browser.url.orEmpty(), id)) schedule()
    }

    fun close() {
        if (disposed) return
        disposed = true
        if (active) pause()
        browser.stopLoading()
        browser.webViewClient = WebViewClient()
        (browser.parent as? ViewGroup)?.removeView(browser)
        browser.destroy()
    }
}
