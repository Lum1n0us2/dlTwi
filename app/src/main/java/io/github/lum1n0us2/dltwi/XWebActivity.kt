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

class XWebActivity : ThemedActivity() {
    private lateinit var browser: WebView
    private lateinit var hint: TextView
    private lateinit var id: String
    private val selectedUrl get() = "https://x.com/i/status/$id"
    private val videos = linkedSetOf<String>()
    private var generation = 0

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        id = intent.getStringExtra("id").orEmpty()
        if (!id.matches(Regex("[1-9][0-9]{0,19}"))) return finish()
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
        bar.put(action("로그인") { browser.loadUrl("https://x.com/i/flow/login") },
            width = ViewGroup.LayoutParams.WRAP_CONTENT)
        bar.put(action("로그아웃") { clearLogin() }, width = ViewGroup.LayoutParams.WRAP_CONTENT)
        val web = runCatching { WebView(this) }.getOrElse {
            Toast.makeText(this, "Android 시스템 WebView를 업데이트해 주세요.", Toast.LENGTH_LONG).show()
            return finish()
        }
        browser = root.put(web, height = 0, weight = 1f)
        val controls = root.put(column()).apply { setPadding(dp(16), dp(8), dp(16), dp(10)) }
        hint = controls.put(label("로그인 후 원문을 여세요. 영상은 먼저 재생해 주세요.", 13, R.color.muted))
        hint.accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
        val actions = controls.put(row(), top = 6)
        actions.put(action("원문 열기") { browser.loadUrl(selectedUrl) }, width = ViewGroup.LayoutParams.WRAP_CONTENT)
        actions.put(action("이 게시물에서 찾기", true) { readPost() }, width = 0, weight = 1f, left = 6)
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
        CookieManager.getInstance().setAcceptThirdPartyCookies(browser, false)
        browser.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                val allowed = XPage.navigable(request.url.toString())
                if (!allowed) hint.text = "X 안에서만 이동할 수 있어요. X 계정으로 직접 로그인해 주세요."
                return !allowed
            }
            override fun onPageStarted(view: WebView, url: String, icon: android.graphics.Bitmap?) {
                generation++
                videos.clear()
                if (!XPage.navigable(url)) view.stopLoading()
            }
            override fun onLoadResource(view: WebView, url: String) {
                if (!XPage.playable(url) || XPage.key(url) == null) return
                if (videos.size >= 96) videos.remove(videos.first())
                videos.add(url)
            }
            override fun onPageFinished(view: WebView, url: String) {
                if (XPage.navigable(url)) {
                    hint.text = if (XPage.matches(url, id)) "이 계정으로 볼 수 있는 사진과 영상만 찾아요. 영상은 먼저 재생해 주세요."
                        else "X 로그인을 마친 뒤 원문 열기를 눌러 주세요."
                }
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) hint.text = "X에 연결하지 못했어요. 네트워크를 확인하고 원문을 다시 열어 주세요."
            }
        }
        browser.loadUrl(selectedUrl)
    }

    private fun readPost() {
        if (!XPage.matches(browser.url.orEmpty(), id)) {
            hint.text = "로그인한 다음 원문 열기를 눌러 주세요."
            return
        }
        val before = ++generation
        val script = assets.open("visible-post.js").bufferedReader().use { it.readText() }
        browser.evaluateJavascript(script + "('$id')") { value ->
            if (isFinishing || isDestroyed || before != generation || !XPage.matches(browser.url.orEmpty(), id))
                return@evaluateJavascript
            val data = runCatching { JSONObject(value) }.getOrNull()
            val media = data?.optJSONArray("media")
            if (data == null || media == null || media.length() !in 1..4) {
                hint.text = "원문에 사진이나 영상이 보이는지 확인해 주세요. 비공개 계정은 팔로우 승인이 필요해요."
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
                setResult(RESULT_OK, Intent().putExtra("media", result))
                finish()
            }
            if (missing == 0) done()
            else if (missing == media.length()) hint.text = "원문의 동영상을 재생하고 다시 눌러 주세요. 일부 스트리밍 형식은 지원하지 않아요."
            else AlertDialog.Builder(this).setTitle("아직 읽지 못한 영상이 " + missing + "개 있어요")
                .setMessage("각 영상을 한 번씩 재생하고 다시 찾거나, 지금 보이는 파일만 선택할 수 있어요.")
                .setPositiveButton("찾은 파일 보기") { _, _ -> done() }
                .setNegativeButton("돌아가기", null).show()
        }
    }

    private fun clearLogin() {
        AlertDialog.Builder(this).setTitle("이 앱의 X 로그인 기록을 지울까요?")
            .setMessage("dlTwi의 웹 로그인 정보와 캐시를 삭제해요. 다운로드 기록과 파일은 남아요.")
            .setNeutralButton("취소", null).setPositiveButton("지우기") { _, _ ->
                generation++
                browser.stopLoading()
                browser.clearCache(true)
                browser.clearHistory()
                WebStorage.getInstance().deleteAllData()
                CookieManager.getInstance().removeAllCookies {
                    CookieManager.getInstance().flush()
                    finish()
                }
            }.show()
    }

    override fun onPause() {
        if (::browser.isInitialized) browser.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::browser.isInitialized) browser.onResume()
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
