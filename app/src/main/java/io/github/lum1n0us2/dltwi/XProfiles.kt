package io.github.lum1n0us2.dltwi

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/** Only the selected slot number is stored here. Each login belongs to WebView. */
internal object XProfiles {
    private const val KEY = "xProfile"
    val labels = arrayOf("계정 1", "계정 2", "계정 3")
    private fun prefs(context: Context) = context.getSharedPreferences("options", Context.MODE_PRIVATE)
    fun selected(context: Context) = prefs(context).getInt(KEY, 0)
    fun supported() = runCatching {
        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
    }.getOrDefault(false)

    fun select(context: Context, slot: Int) {
        require(slot in labels.indices && (slot == 0 || supported()))
        prefs(context).edit().putInt(KEY, slot).apply()
    }

    fun open(context: Context): Session {
        val slot = selected(context)
        require(slot in labels.indices && (slot == 0 || supported()))
        val web = WebView(context)
        try {
            if (slot == 0) return Session(web, CookieManager.getInstance(), WebStorage.getInstance())
            // The profile must be applied to a fresh instance, before settings or navigation.
            WebViewCompat.setProfile(web, "LumiTwiTake-${slot + 1}")
            val profile = WebViewCompat.getProfile(web)
            return Session(web, profile.cookieManager, profile.webStorage)
        } catch (error: Throwable) {
            web.destroy()
            throw error
        }
    }

    class Session(val web: WebView, val cookies: CookieManager, val storage: WebStorage)
}
