package com.kidozh.discuzhub.utilities

import android.webkit.CookieManager
import android.webkit.WebView
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

/** Switch WebView's process-wide cookie jar before the first request, including guest mode. */
object ForumWebSession {
    @JvmStatic
    fun open(web: WebView, client: OkHttpClient?, address: String) {
        val url = address.toHttpUrlOrNull() ?: return
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return
        web.settings.allowFileAccess = false
        web.settings.allowContentAccess = false
        web.settings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
        val manager = CookieManager.getInstance()
        manager.setAcceptThirdPartyCookies(web, false)
        manager.removeAllCookies {
            val cookies = client?.cookieJar?.loadForRequest(url).orEmpty()
            fun install(index: Int) {
                if (!web.isAttachedToWindow) return
                if (index == cookies.size) web.loadUrl(url.toString())
                else manager.setCookie(url.toString(), cookies[index].toString()) { install(index + 1) }
            }
            web.post { install(0) }
        }
    }
}
