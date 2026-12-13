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
            """{"Variables":{"member_uid":"$uid","formhash":"HASH","thread":{"tid":"18","fid":"4"},"postlist":[{"tid":"18","pid":"22"}]}}"""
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

    @Test fun searchHonorsVerificationBoardAndCreditBoundaries() {
        var captcha = false
        val api = api {
            if (it.method == "GET") """<form action="search.php?mod=forum">
                <input name=srchuname><input name=formhash value=HASH><p>1 credit</p>
                <select name=orderby><option value=replies>Replies</option></select>
                ${if (captcha) "<input name=secanswer>" else ""}</form>"""
            else """{"Variables":{"member_uid":"7","tpp":1,"total":2,"threadlist":[{"tid":"12","subject":"Result"}]}}"""
        }
        val form = api.searchForm()
        val query = SearchOptions("Test", author = "River", order = "replies")
        assertEquals(query, SearchOptions.decode(query.encode()))
        assertThrows(IllegalArgumentException::class.java) { api.search(form, query.copy(board = 1), 1) }
        assertThrows(IllegalStateException::class.java) { api.search(form, query.copy(fullText = true), 1) }
        captcha = true
        assertThrows(IOException::class.java) { api.search(form, query, 1) }
        assertTrue(writes.isEmpty())
        captcha = false
        val first = api.search(form, query, 1)
        assertEquals(12, first.hits.single().tid)
        assertTrue(first.hasMore)
        assertEquals(1, writes.size)
        val request = writes.single()
        assertEquals("5", request.url.queryParameter("version"))
        val data = request.body as FormBody
        val fields = (0 until data.size).associate { i -> data.name(i) to data.value(i) }
        assertEquals("River", fields["srchuname"])
        assertEquals("replies", fields["orderby"])
        assertEquals("HASH", fields["formhash"])
    }

    @Test fun verifyArticleCommentsAndRelatedArticleIds() {
        var aid = 7
        val api = api {
            if (it.url.queryParameter("module") == "portalcomment")
                """{"commentlist":[{"id":"$aid","idtype":"aid","username":"A","message":"<b>Great</b>"}]}"""
            else """<div id=ct><h1 class=ph>Article</h1><div id=article_content><p>First</p><p>Second</p></div>
                <ul id=related_article><li><a href="portal.php?mod=view&aid=8">Next</a></li>
                <li><a href="https://other.org/bbs/portal.php?mod=view&aid=9">Outside</a></li></ul></div>"""
        }
        val article = api.article(7)
        assertEquals(mapOf(8 to "Next"), article.related)
        assertEquals(listOf("First", "Second"), article.paragraphs)
        assertEquals("Great", api.comments(7, 1).single().subtitle)
        aid = 8
        assertThrows(IllegalArgumentException::class.java) { api.comments(7, 1) }
    }

    @Test fun groupCategoriesRequireReadableBoardAndMatchingEnabledClasses() {
        var readable = false
        var categoryCalls = 0
        val api = api {
            when (it.url.queryParameter("module")) {
                "forum" -> """{"Variables":{"member_uid":7,"forum":{"fid":6,"jointype":"2","gviewperm":0}}}"""
                "threadclass" -> {
                    categoryCalls++
                    """{"Variables":{"member_uid":7,"threadtypes":[
                       {"fid":6,"typeid":9,"name":"Local","enablechecked":"checked=\"checked\""},
                       {"fid":8,"typeid":7,"name":"Other","enablechecked":"checked=\"checked\""},
                       {"fid":6,"typeid":8,"name":"Hidden","enablechecked":""}]}}"""
                }
                else -> if (readable) """<div id=ct><a href="forum.php?mod=forumdisplay&fid=6">Read</a></div>""" else "<div id=ct></div>"
            }
        }
        assertFalse(api.group(6).canRead)
        assertEquals(0, categoryCalls)
        readable = true
        assertEquals(listOf("Local"), api.group(6).categories)
        assertEquals(1, categoryCalls)
    }

    @Test fun existingChatUsesGroupAndMessageIdentifiersOnly() {
        var group = 34
        val api = api {
            if (it.url.queryParameter("module") == "mypm")
                """{"Variables":{"member_uid":7,"formhash":"HASH","page":3,"list":[
                    {"plid":$group,"pmid":8,"message":"B"},{"plid":34,"pmid":6,"message":"A"}]}}"""
            else """{"Message":{"messageval":"do_success"}}"""
        }
        val current = api.chat(34)
        assertEquals(2, current.previous)
        assertEquals(listOf("A","B"), current.messages.map { it.text })
        assertTrue(api.sendGroup("Reply", current))
        val data = writes.single().body as FormBody
        val fields = (0 until data.size).associate { i -> data.name(i) to data.value(i) }
        assertEquals("34", fields["plid"])
        assertEquals("8", fields["pmid"])
        assertFalse(fields.containsKey("touid"))
        group = 38
        assertThrows(IllegalStateException::class.java) { api.chat(34) }
        uid = 9
        assertThrows(ExpiredSession::class.java) { api.sendGroup("Reply", current) }
        assertEquals(1, writes.size)
    }

    @Test fun createChatOnlyWithFriendsAndNeverRetryPartialDelivery() {
        val api = api {
            if (it.url.queryParameter("module") == "friend")
                """{"Variables":{"member_uid":7,"count":2,"list":[{"uid":"2","username":"A"},{"uid":"3","username":"B"}]}}"""
            else """{"Message":{"messageval":"message_send_result"}}"""
        }
        assertThrows(IllegalStateException::class.java) { api.sendGroup("Hi", title = "New", recipients = setOf("B", "X")) }
        assertFalse(api.sendGroup("Hi", title = "New", recipients = setOf("A", "B")))
        val body = writes.single().body as FormBody
        assertEquals(listOf("A","B"), (0 until body.size).filter { body.name(it) == "users[]" }.map(body::value))
    }

    @Test fun guardChatMemberChangesAgainstStalePrivileges() {
        var owner = true
        val api = api {
            """<ul class="buddy cl">
              <li><h4><a href="home.php?mod=space&uid=7">Me</a></h4>${if (owner) "<em class=gm></em>" else ""}</li>
              <li><h4><a href="home.php?mod=space&uid=4">Friend</a></h4>
              <a href="home.php?mod=spacecp&ac=pm&op=kickmember&plid=3&memberuid=4">Remove</a></li></ul>"""
        }
        val initial = api.roster(3)
        assertTrue(4 in initial.removable)
        owner = false
        assertThrows(IllegalStateException::class.java) { api.updateMembers(initial, remove = 4) }
        assertTrue(writes.isEmpty())
    }

    @Test fun mentionsRespectCaretAndEmailBoundaries() {
        assertTrue(offerMention("@", 1))
        assertTrue(offerMention("你好@!", 3))
        assertFalse(offerMention("name@example.org", 5))
        assertFalse(offerMention("@@", 2))
        assertFalse(offerMention("", 0))
    }

    @Test fun explicitDenialPreventsSending() {
        val api = api { """{"Variables":{"member_uid":"7","group":{"allowsendpm":"0","allowat":false}}}""" }
        assertThrows(IllegalAccessException::class.java) { api.requirePermission("allowat") }
        assertThrows(IllegalAccessException::class.java) { api.sendGroup("Hi", title = "New", recipients = setOf("A", "B")) }
        assertTrue(writes.isEmpty())
    }

    @Test fun reportChecksTheForumPostAndDoesNotRepeatUncertainWrites() {
        var result = "do_success"
        val api = api {
            if (result == "timeout") throw IOException()
            """{"Message":{"messageval":"$result"}}"""
        }
        assertThrows(IllegalStateException::class.java) { api.report(18, 22, 8, "Spam") }
        assertThrows(IllegalStateException::class.java) { api.report(18, 24, 4, "Spam") }
        assertTrue(writes.isEmpty())
        assertThrows(IOException::class.java) { api.report(18, 22, 4, "Spam") }
        result = "timeout"
        assertThrows(IOException::class.java) { api.report(18, 22, 4, "Spam") }
        assertEquals(2, writes.size)
        result = "report_succeed"
        api.report(18, 22, 4, "Spam")
        assertEquals(3, writes.size)
        val body = writes.last().body as FormBody
        val fields = (0 until body.size).associate { body.name(it) to body.value(it) }
        assertEquals("22", fields["rid"])
        assertEquals("HASH", fields["formhash"])
        assertEquals("Spam", fields["message"])
    }

    @Test fun legacyReportOnlyAfterExplicitUnsupportedModule() {
        val api = api {
            if (it.url.queryParameter("module") == "report")
                """{"Message":{"messageval":"module_not_exists"}}"""
            else """<div class="alert_right" id="messagetext">OK</div>"""
        }
        api.report(18, 22, 4, "Spam")
        assertEquals(listOf("/bbs/api/mobile/index.php", "/bbs/misc.php"), writes.map { it.url.encodedPath })
    }

    @Test fun plainReplyCanNotifyOwnerWithoutQuoting() {
        val http = OkHttpClient.Builder().addInterceptor(ReplyNotice()).addInterceptor { chain ->
            val req = chain.request()
            val response = if (req.method == "GET") {
                assertEquals("22", req.url.queryParameter("reppost"))
                assertNull(req.url.queryParameter("repquote"))
                """<form id=postform method=post action="forum.php?mod=post&action=reply&fid=4&tid=18&replysubmit=yes">
                    <input name=formhash value=HASH><input name=reppid value=22><input name=noticeauthor value=OWNER></form>"""
            } else {
                writes.add(req)
                ""
            }
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(response.toResponseBody()).build()
        }.build()
        val req = Request.Builder().url("https://example.org/bbs/api/mobile/index.php?module=sendreply&fid=4&tid=18")
            .tag(ReplyNotice.Owner::class.java, ReplyNotice.Owner(22))
            .post(FormBody.Builder().add("formhash", "HASH").add("message", "Reply").build()).build()
        http.newCall(req).execute().close()
        val sent = writes.single()
        assertNull(sent.url.queryParameter("repquote"))
        val body = sent.body as FormBody
        val fields = (0 until body.size).associate { body.name(it) to body.value(it) }
        assertFalse("reppid" in fields)
        assertEquals("OWNER", fields["noticeauthor"])
    }

    @Test fun siteCheckPreservesZeroAndNeverWritesTestCookieOnRefresh() {
        var cookie: String? = null
        val api = api {
            when {
                it.url.queryParameter("module") == "checkcookie" -> {
                    cookie = it.url.queryParameter("siteid")
                    "[]"
                }
                it.url.queryParameter("version") == "5" -> """{"Message":{"messageval":"param_error"}}"""
                else -> """{"version":"4","testcookie":"$cookie","totalposts":0,"totalmembers":"-1","totalforums":"2"}"""
            }
        }
        val result = api.forumInfo()
        assertEquals(4, result.api)
        assertEquals(0L, result.posts)
        assertEquals(2L, result.boards)
        assertNull(result.members)
        assertNull(result.topics)
        assertNull(cookie)
        assertTrue(api.testCookie())
    }
}
