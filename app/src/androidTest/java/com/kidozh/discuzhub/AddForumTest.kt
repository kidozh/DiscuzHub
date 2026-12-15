package com.kidozh.discuzhub

import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.kidozh.discuzhub.activities.AddIntroActivity
import com.kidozh.discuzhub.database.DiscuzDatabase
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Test

class AddForumTest {
    @Test fun pastedPageChecksAndStoresOnlyTheSubdirectory() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = DiscuzDatabase.getInstance(context).forumInformationDao
        ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { server ->
            val base = "http://127.0.0.1:${server.localPort}/bbs"
            thread(isDaemon = true) {
                while (!server.isClosed) {
                    val socket = try { server.accept() } catch (_: java.io.IOException) { break }
                    socket.use {
                        it.soTimeout = 6000
                        val input = it.getInputStream().bufferedReader()
                        val request = input.readLine().orEmpty()
                        while (!input.readLine().isNullOrBlank()) { }
                        val body = if (request.startsWith("GET /bbs/api/mobile/index.php?version=4&module=check "))
                            """{"sitename":"Local Test","discuzversion":"X3.5","version":"4","charset":"UTF-8"}"""
                        else "{}"
                        it.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n" +
                            "Content-Length: ${body.length}\r\nConnection: close\r\n\r\n$body").toByteArray())
                    }
                }
            }
            try {
                ActivityScenario.launch(AddIntroActivity::class.java).use { scenario ->
                    scenario.onActivity {
                        it.findViewById<CheckBox>(R.id.auto_add_bbs).isChecked = false
                        it.findViewById<EditText>(R.id.bbs_add_intro_url_edittext).setText("$base/forum.php?mod=viewthread&tid=12")
                        it.findViewById<View>(R.id.bbs_add_intro_continue_button).performClick()
                    }
                    for (i in 1..100) {
                        if (dao.getBBSInformationsByBaseURL(base).isNotEmpty()) break
                        Thread.sleep(100)
                    }
                    val stored = dao.getBBSInformationsByBaseURL(base).single()
                    assertEquals("Local Test", stored.site_name)
                    assertEquals(base, stored.base_url)
                }
            } finally {
                for (site in dao.getBBSInformationsByBaseURL(base)) dao.delete(site)
            }
        }
    }
}
