package io.github.lum1n0us2.dltwi

import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast

class XWebActivity : ThemedActivity() {
    companion object {
        const val ACCOUNT = 13
        const val POST = 14
        const val CLEARED = RESULT_FIRST_USER
    }

    private lateinit var reader: XReader
    private val browser get() = reader.browser
    private lateinit var hint: TextView
    private lateinit var id: String
    private val managing get() = id.isEmpty()
    private val selectedUrl get() = if (managing) "https://x.com/home" else intent.getStringExtra("url")
        ?.takeIf { XPage.matches(it, id) } ?: "https://x.com/i/status/$id"
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        id = intent.getStringExtra("id").orEmpty()
        if (intent.hasExtra("id") && !id.matches(Regex("[1-9][0-9]{0,19}"))) return finish()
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
        val slot = XProfiles.selected(this)
        val multiple = XProfiles.supported()
        if (managing && slot != 0 && !multiple) {
            AlertDialog.Builder(this).setTitle("이 WebView는 계정 전환을 지원하지 않아요")
                .setMessage("WebView를 업데이트하거나 계정 1을 선택하세요. 다른 계정 정보는 남아요.")
                .setPositiveButton("계정 1 사용") { _, _ -> XProfiles.select(this, 0); recreate() }
                .setNegativeButton("닫기") { _, _ -> finish() }
                .setOnCancelListener { finish() }.show()
            return
        }
        val bar = root.put(row())
        bar.put(action("닫기") { finish() }, width = ViewGroup.LayoutParams.WRAP_CONTENT)
        bar.put(label("x.com", 16, bold = true), width = 0, weight = 1f, left = 4)
        bar.put(action("로그인") { reader.login() }, width = ViewGroup.LayoutParams.WRAP_CONTENT)
        if (managing) bar.put(action("로그아웃") { clearLogin() }, width = ViewGroup.LayoutParams.WRAP_CONTENT)
        if (managing && multiple) {
            val switcher = root.put(row()).apply { setPadding(dp(12), 0, dp(12), 0) }
            switcher.put(label("사용할 X 계정", 14, R.color.muted), width = 0, weight = 1f)
            switcher.put(action(XProfiles.labels[slot] + "  ▾") {
                AlertDialog.Builder(this).setTitle("X 계정 선택")
                    .setSingleChoiceItems(XProfiles.labels, slot) { dialog, next ->
                        dialog.dismiss()
                        if (next != slot && !reader.clearing) {
                            XProfiles.select(this, next)
                            reader.loginInProgress = false
                            recreate()
                        }
                    }.setNegativeButton("취소", null).show()
            }, width = ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val session = runCatching { XProfiles.open(this) }.getOrElse {
            Toast.makeText(this, "Android 시스템 WebView를 업데이트해 주세요.", Toast.LENGTH_LONG).show()
            return finish()
        }
        val web = session.web
        root.put(web, height = 0, weight = 1f)
        val controls = root.put(column()).apply { setPadding(dp(16), dp(8), dp(16), dp(10)) }
        hint = controls.put(label(if (managing) "같은 계정을 계속 사용해요. 로그인한 뒤 닫기를 누르세요."
            else "원문에서 미디어를 찾고 있어요.", 14, R.color.muted))
        hint.accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
        if (!managing) {
            val actions = controls.put(row(), top = 6)
            actions.put(action("원문 열기") { browser.loadUrl(selectedUrl) }, width = ViewGroup.LayoutParams.WRAP_CONTENT)
            actions.put(action("다시 찾기", true) { reader.readPost(true) }, width = 0, weight = 1f, left = 6)
        }
        setContentView(root)

        reader = XReader(session, id, selectedUrl, { hint.text = it }) { result ->
            setResult(RESULT_OK, Intent().putExtra("media", result))
            finish()
        }
        reader.loginInProgress = state?.getBoolean("login") == true
        browser.loadUrl(selectedUrl)
    }

    override fun onSaveInstanceState(out: Bundle) {
        if (::reader.isInitialized) out.putBoolean("login", reader.loginInProgress)
        super.onSaveInstanceState(out)
    }

    private fun clearLogin() {
        val name = XProfiles.labels[XProfiles.selected(this)]
        AlertDialog.Builder(this).setTitle("$name 로그인 정보를 지울까요?")
            .setMessage("선택한 계정의 웹 로그인 정보와 캐시를 삭제해요. 다운로드 기록과 파일은 남아요.")
            .setNeutralButton("취소", null).setPositiveButton("지우기") { _, _ ->
                reader.clearing = true
                reader.pause()
                browser.stopLoading()
                browser.clearCache(true)
                browser.clearHistory()
                reader.session.storage.deleteAllData()
                val cookies = reader.session.cookies
                cookies.removeAllCookies {
                    cookies.flush()
                    setResult(CLEARED)
                    finish()
                }
            }.show()
    }

    override fun onPause() {
        if (::reader.isInitialized) reader.pause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::reader.isInitialized) reader.resume()
    }

    override fun onDestroy() {
        if (::reader.isInitialized) reader.close()
        super.onDestroy()
    }
}
