package com.kidozh.discuzhub

import com.fasterxml.jackson.databind.ObjectMapper
import com.kidozh.discuzhub.hub.*
import com.kidozh.discuzhub.results.AddCheckResult
import com.kidozh.discuzhub.works.Snapshot
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class ForumRegressionTest {
    @Test fun tolerateSiteExtensions() {
        val site = ObjectMapper().readValue("""{"version":"4","sitename":"Test","siteName":"legacy","extra":true}""", AddCheckResult::class.java)
        assertEquals("Test", site.siteName)
        assertEquals(4, site.apiVersion)
    }

    @Test fun parseSparseForumMapAndList() {
        val item = """{"fid":"9","fup":1,"name":"A &amp; B","todayposts":"7"}"""
        for (rows in listOf("[null,{},$item]", """{"9":$item}""")) {
            val vars = JSONObject("""{"catlist":[{"fid":"1","name":"Category"}],"forumlist":$rows}""")
            assertEquals(Entry("A & B", "Category", fid = 9, replyCount = 7), entries(Section.Boards, vars).single())
        }
    }

    @Test fun replyNotificationPreservesTarget() {
        val vars = JSONObject("""{"list":[{"new":"1","note":"<b>A</b> replied","notevar":{"tid":"22","pid":43}}]}""")
        val note = entries(Section.Responses, vars).single()
        assertEquals("A replied", note.title)
        assertEquals(22, note.tid)
        assertEquals(43, note.pid)
        assertTrue(note.unread)
    }

    @Test fun suppressDuplicateAndOlderNotifications() {
        val saved = Snapshot(2, mapOf(10 to 3, 16 to 4))
        assertEquals(saved, Snapshot.decode(saved.encode()))
        val now = Snapshot(2, mapOf(16 to 4, 9 to 2, 10 to 5, 20 to 1))
        assertEquals(listOf(10), now.changes(saved, true))
        assertEquals(listOf(20), now.changes(saved, false))
        assertTrue(now.changes(now, true).isEmpty())
    }

    private val page = "https://example.org/bbs/forum.php?mod=post&action=reply&fid=21&tid=87&repquote=76".toHttpUrl()
    private val form = """<![CDATA[<form method="post" id="postform" action="forum.php?mod=post&action=reply&fid=21&tid=87&replysubmit=yes">
        <input name="reppid" value="76"><input name="formhash" value="hash">
        <input name="noticeauthor" value="A&amp;B"></form>]]>"""

    @Test fun extractRecipientFromSubdirectory() {
        assertEquals("A&B", ReplyNotice.recipient(page, form, "hash", 76))
        assertNull(ReplyNotice.recipient(page, "<html/>", "hash", 76))
    }

    @Test fun rejectMismatchedReplyForms() {
        for (other in listOf(form.replace("forum.php","//other.org/bbs/forum.php"), form.replace("87", "32"),
            form.replace("76", "90"), form.replace("value=\"hash", "value=\"abc"))) {
            assertThrows(IOException::class.java) { ReplyNotice.recipient(page, other, "hash", 76) }
        }
    }
}
