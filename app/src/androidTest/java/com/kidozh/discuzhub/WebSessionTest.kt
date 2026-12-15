package com.kidozh.discuzhub

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.kidozh.discuzhub.activities.InternalWebViewActivity
import com.kidozh.discuzhub.activities.SearchPostsActivity
import com.kidozh.discuzhub.activities.WebViewLoginActivity
import com.kidozh.discuzhub.entities.Discuz
import com.kidozh.discuzhub.utilities.ConstUtils
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Test

class WebSessionTest {
    @Test fun login() = exercise(WebViewLoginActivity::class.java, R.id.login_by_web_webview)
    @Test fun search() = exercise(SearchPostsActivity::class.java, R.id.search_post_webview)
    @Test fun browser() = exercise(InternalWebViewActivity::class.java, R.id.webview)

    private fun <T : Activity> exercise(type: Class<T>, id: Int) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).use { server ->
            val base = "http://127.0.0.1:${server.localPort}"
            val site = Discuz(base, "Test", "X3.5", "UTF-8", 5, "", 0, 0, "", 0, "", "", "", false, false)
            thread(isDaemon = true) {
                while (!server.isClosed) {
                    val socket = try { server.accept() } catch (_: java.io.IOException) { break }
                    thread(isDaemon = true) {
                        try {
                            socket.use {
                                it.soTimeout = 8000
                                val input = it.getInputStream().bufferedReader()
                                val path = input.readLine() ?: return@use
                                while (!input.readLine().isNullOrBlank()) { }
                                val page = if ("GET /second " in path) "second" else "first"
                                val body = "<html><title>$page</title><body>$page</body></html>"
                                it.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\n" +
                                    "Content-Length: ${body.length}\r\nConnection: close\r\n\r\n$body").toByteArray())
                            }
                        } catch (_: java.io.IOException) { /* WebView may close speculative sockets. */ }
                    }
                }
            }
            val intent = Intent(context, type).putExtra(ConstUtils.PASS_BBS_ENTITY_KEY, site)
                .putExtra(ConstUtils.PASS_URL_KEY, "$base/start").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ActivityScenario.launch<T>(intent).use { scenario ->
                fun awaitPage(name: String, rotated: Boolean = false) {
                    var state = ""
                    repeat(150) {
                        var ready = false
                        scenario.onActivity {
                            val web = it.findViewById<WebView>(id)
                            val landscape = it.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                            state = "${web.url} ${web.title} ${web.progress} landscape=$landscape"
                            ready = web.title == name && web.progress == 100 && (!rotated || landscape)
                        }
                        if (ready) return
                        Thread.sleep(100)
                    }
                    fail("Expected $name in ${type.simpleName}, got $state")
                }
                awaitPage("first")
                scenario.onActivity { it.findViewById<WebView>(id).loadUrl("$base/second") }
                awaitPage("second")
                lateinit var original: WebView
                scenario.onActivity {
                    original = it.findViewById(id)
                    it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                }
                awaitPage("second", rotated = true)
                scenario.onActivity { assertSame(original, it.findViewById<WebView>(id)) }
                scenario.recreate()
                awaitPage("second")
                scenario.onActivity {
                    val web = it.findViewById<WebView>(id)
                    assertEquals("$base/second", web.url)
                    assertTrue(web.canGoBack())
                }
            }
        }
    }
}
