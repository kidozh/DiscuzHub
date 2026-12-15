package com.kidozh.discuzhub.utilities

import android.os.Bundle
import android.webkit.CookieManager
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import android.webkit.WebView
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

/** Switch WebView's process-wide cookie jar before the first request, including guest mode. */
object ForumWebSession {
    // Rotation is handled in-place to preserve forms and POST results. For other
    // configuration changes keep history in memory only, never across accounts.
    class History : ViewModel() {
        var session: Any? = null
        var state: Bundle? = null
    }

    private var activeSession: Any? = null

    fun close(owner: FragmentActivity) {
        val session = ViewModelProvider(owner)[History::class.java].session ?: return
        if (session === activeSession) {
            activeSession = null
            CookieManager.getInstance().removeAllCookies(null)
        }
    }

    @JvmStatic
    fun open(owner: FragmentActivity, web: WebView, client: OkHttpClient?, address: String) {
        val url = address.toHttpUrlOrNull() ?: return
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return
        web.settings.allowFileAccess = false
        web.settings.allowContentAccess = false
        web.settings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
        val manager = CookieManager.getInstance()
        manager.setAcceptThirdPartyCookies(web, false)
        val history = ViewModelProvider(owner)[History::class.java]
        val token = history.session
        val state = history.state
        history.state = null
        owner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                if ((owner as FragmentActivity).isChangingConfigurations && history.session === activeSession) {
                    val saved = Bundle()
                    if (web.saveState(saved) != null) history.state = saved
                }
            }
        })
        if (token != null && token === activeSession && state != null && web.restoreState(state) != null) return
        val current = Any()
        history.session = current
        activeSession = current
        manager.removeAllCookies {
            if (activeSession !== current || owner.isDestroyed) return@removeAllCookies
            val cookies = client?.cookieJar?.loadForRequest(url).orEmpty()
            fun install(index: Int) {
                if (!web.isAttachedToWindow || activeSession !== current || owner.isDestroyed) return
                if (index == cookies.size) web.loadUrl(url.toString())
                else manager.setCookie(url.toString(), cookies[index].toString()) { install(index + 1) }
            }
            web.post { install(0) }
        }
    }
}
