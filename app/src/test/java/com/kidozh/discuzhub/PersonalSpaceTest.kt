package com.kidozh.discuzhub

import com.kidozh.discuzhub.entities.Discuz
import com.kidozh.discuzhub.hub.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class PersonalSpaceTest {
    private val site = Discuz("https://forum.example/bbs", "Forum", "X3.5", "UTF-8", 5, "", 0, 0, "", 0, "", "", "", false, false)
    private val writes = mutableListOf<Request>()
    private var owner = 7
    private var uid = 7
    private var state = -4
    private var title = "Original"
    private var message = "First\nSecond"
    private var challenge = ""
    private var action = "forum.php?mod=post&action=edit&editsubmit=yes"
    private var response = ""
    private var price = 0
    private var timeout = false
    private var ignore = false
    private var moderator = 0
    private val api = DiscuzApi(site, 7, OkHttpClient.Builder().addInterceptor { chain ->
        val req = chain.request()
        assertEquals("forum.example", req.url.host)
        assertTrue(req.url.encodedPath.startsWith("/bbs/"))
        val data = when {
            req.url.queryParameter("module") == "topicadmin" -> {
                writes.add(req)
                """{"Message":{"messageval":"admin_succeed"}}"""
            }
            req.method == "POST" -> {
                writes.add(req)
                if (timeout) throw IOException("Unknown outcome")
                val fields = req.body as FormBody
                val map = (0 until fields.size).associate { fields.name(it) to fields.value(it) }
                assertEquals("0", map["delattachop"])
                assertEquals("3", map["typeid"])
                assertFalse(map.containsKey("delete"))
                assertFalse(map.containsKey("attachnew[7][description]"))
                if (!ignore) {
                    if (map["save"] != "1") state = 0
                    title = map.getValue("subject")
                    message = map.getValue("message")
                }
                "<div>OK</div>"
            }
            req.url.queryParameter("module") == "profile" -> """{"Variables":{"member_uid":$uid,"formhash":"HASH"}}"""
            req.url.queryParameter("module") == "viewthread" -> """
                {"Variables":{"member_uid":$uid,"ismoderator":$moderator,"formhash":"HASH","fid":3,
                    "thread":{"tid":17,"authorid":$owner,"displayorder":$state,"subject":"$title"},
                    "postlist":[{"tid":17,"pid":51,"first":1,"authorid":$owner,
                    "attachments":{"84":{"aid":84,"tid":17,"pid":51,"price":$price,"filename":"paper.pdf","aidencode":"temp+/="}}}]}}"""
            req.url.queryParameter("action") == "edit" -> """
                <form id=postform method=post action="$action">
                <input name=formhash value=HASH><input name=tid value=17><input name=fid value=3><input name=pid value=51>
                <input name=subject value="$title"><textarea name=message>$message</textarea>
                <select name=typeid><option value=1>Other</option><option selected value=3>Normal</option></select>
                <input type=checkbox name=save checked value=1><input name=delete value=1>
                <input name="attachnew[7][description]" value=bad>$challenge</form>"""
            else -> response
        }
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(data.toResponseBody()).build()
    }.build())

    @Test fun saveThenPublishRequiresTwoExplicitActions() {
        val first = api.draft(17, 3)
        assertEquals("First\nSecond", first.message)
        api.updateDraft(first, "Changed", "Body\nline", false)
        assertEquals(-4, state)
        val second = api.draft(17, 3)
        assertEquals("Changed", second.subject)
        api.updateDraft(second, second.subject, second.message, true)
        assertEquals(0, state)
        assertEquals(2, writes.size)
        assertThrows(IllegalStateException::class.java) { api.draft(17, 3) }
    }

    @Test fun staleOrForeignDraftNeverWrites() {
        val first = api.draft(17, 3)
        message = "Server changed"
        assertThrows(IllegalStateException::class.java) { api.updateDraft(first, "Title", "Mine", true) }
        owner = 10
        assertThrows(IllegalStateException::class.java) { api.draft(17, 3) }
        owner = 7
        challenge = "<input name=secanswer>"
        assertThrows(IOException::class.java) { api.draft(17, 3) }
        challenge = ""
        action = "https://other.example/bbs/$action"
        assertThrows(IllegalStateException::class.java) { api.draft(17, 3) }
        assertTrue(writes.isEmpty())
    }

    @Test fun serverMustActuallyPublishAndTimeoutNeverRetries() {
        val draft = api.draft(17, 3)
        ignore = true
        assertThrows(IllegalStateException::class.java) { api.updateDraft(draft, "Title", "Mine", true) }
        timeout = true
        assertThrows(IOException::class.java) { api.updateDraft(draft, "Title", "Mine", true) }
        assertEquals(2, writes.size)
    }

    @Test fun draftsAndActivitiesRequireCurrentAccountAndScopedLinks() {
        response = """<div id=ct><div class=mn><div class=tl><table>
        <tr><th><a href="forum.php?mod=viewthread&tid=17">Hello</a></th><td><a href="forum.php?mod=forumdisplay&fid=3">Board</a></td></tr>
        <tr><th><a href="https://other.example/forum.php?mod=viewthread&tid=18">Bad</a></th></tr></table></div>
        <table class=acl><caption><h3>2030-03-05</h3></caption><tr><td><h4><a href="thread-51-1-1.html">Walk</a></h4></td>
        <td class=addr>Hilltop</td></tr></table></div></div>"""
        assertEquals(3, api.shelf(Shelf.Drafts, 7, 1).items.single().fid)
        assertEquals("2030-03-05 · Hilltop", api.shelf(Shelf.Joined, 7, 1).items.single().subtitle)
        assertThrows(IllegalArgumentException::class.java) { api.shelf(Shelf.Joined, 8, 1) }
        assertTrue(Shelf.Joined.path(7, 1).contains("type=apply"))
        uid = 8
        assertThrows(ExpiredSession::class.java) { api.shelf(Shelf.Drafts, 7, 1) }
    }

    @Test fun downloadsOnlyRefreshTheOriginalAccountPostAndFile() {
        val ref = DownloadRef(17, 51, 84, "paper.pdf")
        val url = api.reloadFile(ref)
        assertEquals("/bbs/forum.php", url.encodedPath)
        assertEquals("temp+/=", url.queryParameter("aid"))
        assertFalse(ref.encode().contains("temp"))
        assertEquals(ref, DownloadRef.decode(ref.encode()))
        assertThrows(NoSuchElementException::class.java) { api.reloadFile(ref.copy(pid = 52)) }
        assertThrows(IllegalStateException::class.java) { api.reloadFile(ref.copy(name = "different.pdf")) }
        price = 10
        assertThrows(IllegalStateException::class.java) { api.reloadFile(ref) }
        uid = 9
        assertThrows(ExpiredSession::class.java) { api.reloadFile(ref) }
    }

    @Test fun serverFilenamesCannotEscapePrivateDirectory() {
        assertEquals("notes.pdf", safeFilename("../folder/../notes\u202e.pdf"))
        assertEquals("attachment", safeFilename(".."))
        assertEquals("a.txt", safeFilename("C:\\files\\a.txt"))
        assertThrows(IllegalArgumentException::class.java) { DownloadRef(17, 51, 3, "../secret") }
        assertNull(attachmentUrl(api.base, null, "", "file:///etc/test"))
        assertNull(attachmentUrl(api.base, null, "", "https://name:secret@cdn.example/test"))
    }

    @Test fun moderationValidatesOptionsBeforeSubmitting() {
        val end = java.time.LocalDate.now().plusDays(4)
        val fields = Moderation(ModAction.Highlight, "Notice", color = 6, expiry = end).fields()
        assertEquals("6", fields["highlight_color"])
        assertEquals("1", fields["highlight_style[1]"])
        assertEquals(end.toString(), fields["expirationhighlight"])
        assertEquals("0", Moderation(ModAction.Unpin, "Normal").fields()["sticklevel"])
        assertEquals("1", Moderation(ModAction.Recommend, "Event").fields()["isrecommend"])
        assertThrows(IllegalArgumentException::class.java) { Moderation(ModAction.Pin, "Test", level = 4).fields() }
        assertThrows(IllegalArgumentException::class.java) { Moderation(ModAction.Delete, " ").fields() }
        assertThrows(IllegalArgumentException::class.java) { Moderation(ModAction.Down, "Old", expiry = end).fields() }
    }

    @Test fun moderationRequiresFreshPrivilegesAndOneMatchingBoard() {
        state = 0
        val change = Moderation(ModAction.Bump, "New details")
        assertThrows(IllegalStateException::class.java) { api.moderate(3, 17, change) }
        moderator = 1
        assertThrows(IllegalStateException::class.java) { api.moderate(5, 17, change) }
        assertThrows(IllegalStateException::class.java) { api.moderate(3, 18, change) }
        assertTrue(writes.isEmpty())
        api.moderate(3, 17, change)
        val request = writes.single()
        assertEquals("17", request.url.queryParameter("tid"))
        val form = request.body as FormBody
        val fields = (0 until form.size).associate { form.name(it) to form.value(it) }
        assertEquals("bump", fields["operations[]"])
        assertEquals("17", fields["moderate[]"])
        assertEquals("HASH", fields["formhash"])
    }
}
