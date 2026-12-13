package com.kidozh.discuzhub

import com.kidozh.discuzhub.entities.Discuz
import com.kidozh.discuzhub.hub.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

/** Exercise the actual HTTP request builders without contacting a forum. */
class CommunityWorkflowTest {
    private val site = Discuz("https://example.org/bbs", "Forum", "X3.5", "UTF-8", 5, "", 0, 0, "", 0, "", "", "", false, false)
    private var uid = 7
    private val writes = mutableListOf<Request>()
    private fun api(handler: (Request) -> String) = DiscuzApi(site, 7, OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        assertEquals("example.org", request.url.host)
        assertTrue(request.url.encodedPath.startsWith("/bbs/"))
        val module = request.url.queryParameter("module")
        if (request.method == "POST" || request.url.queryParameter("do") in listOf("apply", "draw") ||
            request.url.queryParameter("action") == "follow") writes.add(request)
        val body = if (module in listOf("profile", "viewthread"))
            """{"Variables":{"member_uid":"$uid","formhash":"HASH","thread":{"tid":"18"}}}"""
            else handler(request)
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(body.toResponseBody()).build()
    }.build())

    private fun task(button: String = "apply", progress: Int? = null, origin: String = "", extra: String = "") =
        """<div id=ct><div class=mn><table><tr><td><h1 class=xs2>Daily</h1><div>Complete this</div>
        ${progress?.let { "<span id=csc_8>$it%</span>" }.orEmpty()}
        <a class=taskbtn href="${origin}home.php?mod=task&do=$button&id=8&formhash=HASH">Go</a>$extra</td></tr></table></div></div>"""

    @Test fun applyAndClaimAreSeparateAndVerified() {
        var state = 0
        val api = api {
            when (it.url.queryParameter("do")) {
                "apply" -> { state = 1; "" }
                "draw" -> { state = 2; "" }
                "view" -> when (state) { 0 -> task(); 1 -> task("draw", 100); else -> task("none") }
                else -> """<div id=ct><h3><a href="home.php?mod=task&do=view&id=8">Daily</a></h3></div>"""
            }
        }
        val start = api.task(8)
        assertEquals(TaskAction.Apply, start.action)
        val active = api.changeTask(start)
        assertEquals(TaskAction.Claim, active.action)
        assertThrows(IllegalStateException::class.java) { api.changeTask(start) }
        assertEquals(1, writes.size)
        assertNull(api.changeTask(active).action)
        assertEquals(2, writes.size)
        assertTrue(writes.all { it.url.queryParameter("formhash") == "HASH" })
    }

    @Test fun rejectChallengesOffsiteActionsAndChangedAccounts() {
        var html = task()
        val api = api { html }
        val original = api.task(8)
        html = task("draw", 99)
        assertNull(api.task(8).action)
        html = task(origin = "https://other.org/bbs/")
        assertNull(api.task(8).action)
        html = task(extra = "<input name=secanswer>")
        assertThrows(IOException::class.java) { api.changeTask(original) }
        html = task()
        uid = 8
        assertThrows(ExpiredSession::class.java) { api.changeTask(original) }
        assertTrue(writes.isEmpty())
    }

    private fun album(follow: Boolean, hasThread: Boolean) = """<div id=ct>
        <h1><a href="forum.php?mod=collection&action=view&ctid=6">Album</a></h1>
        <a id=followlink>${if (follow) "<i class=u></i>" else ""}</a>
        <form method=post action="forum.php?mod=collection&action=edit&op=delthread">
        <input name=ctid value=6><input name=formhash value=HASH>
        ${if (hasThread) """<input name="delthread[]" value="18"><a class=xst href="forum.php?mod=viewthread&tid=18">Thread</a>""" else ""}
        </form></div>"""

    @Test fun followAndRemoveOnlyTheSelectedThread() {
        var following = false
        var contains = true
        val api = api {
            if (it.url.queryParameter("action") == "follow") following = true
            if (it.method == "POST") {
                val form = it.body as FormBody
                assertEquals(mapOf("ctid" to "6", "delthread[]" to "18", "formhash" to "HASH"),
                    (0 until form.size).associate { i -> form.name(i) to form.value(i) })
                contains = false
            }
            album(following, contains)
        }
        val original = api.album(6)
        val updated = api.follow(original)
        assertEquals(true, updated.following)
        val row = updated.threads.single()
        assertThrows(IllegalStateException::class.java) { api.remove(updated, row.copy(tid = 4)) }
        assertTrue(api.remove(updated, row).threads.isEmpty())
        assertEquals(2, writes.size)
    }

    @Test fun pickerRechecksTheThreadAndAvailableAlbums() {
        var contains = false
        var id = 6
        val api = api {
            if (it.method == "POST") contains = true
            if (it.url.queryParameter("action") == "view") album(false, contains) else
                """<form id=form_addcollectionthread method=post action="forum.php?mod=collection&action=edit&op=addthread">
                <input name="tids[]" value=18><input name=formhash value=HASH><input name=reason><input name=addthread value=1>
                <select name=ctid><option value=$id>Album</option></select></form>"""
        }
        val original = api.picker(18)
        id = 9
        assertThrows(IllegalStateException::class.java) { api.addToAlbum(original, 6, "test") }
        id = 6
        api.addToAlbum(original, 6, "推荐")
        assertEquals(1, writes.size)
    }

    @Test fun editorRejectsConcurrentChangesAndConfirmsSave() {
        var title = "Original"
        val api = api {
            if (it.method == "POST") title = "Saved"
            """<div id=ct><form method=post action="forum.php?mod=collection&action=edit">
            <input name=formhash value=HASH><input name=op value=edit><input name=ctid value=6>
            <input name=submitcollection value=1><button name=collectionsubmit>OK</button>
            <input name=title value="$title"><textarea name=desc>Intro</textarea><input name=keyword value="test"></form></div>"""
        }
        val original = api.editor(6)
        title = "Concurrent"
        assertThrows(IllegalStateException::class.java) { api.save(original, "Saved", "Intro", "test") }
        assertEquals(6, api.save(api.editor(6), "Saved", "Intro", "test"))
        assertEquals(1, writes.size)
    }
}
