package com.kidozh.discuzhub

import com.kidozh.discuzhub.hub.*
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class PollPostTest {
    private val hash = "ab".repeat(16)
    private val form = Jsoup.parse("""<form id="postform"><script>
        var maxoptions = parseInt('5');
        var opts = {upload_url: SITEURL + 'misc.php?mod=swfupload&action=swfupload&operation=poll&fid=9',
        post_params: {"uid":"6","hash":"$hash"}, file_size_limit: "64", file_types: "*.jpg;*.png" };
        </script></form>""")
    private val poll = PollPost(listOf(PollChoice("River", "content://photos/1"), PollChoice("Lake")),
        votes = 2, days = 7, hidden = true, publicNames = false)

    @Test fun imagePermissionBindsToCurrentAccountAndBoard() {
        val rule = parsePollRules(form, 9, 6)
        assertEquals(5, rule.max)
        assertEquals(hash, rule.key)
        assertTrue(rule.imageAllowed("jpg", 65536L))
        assertFalse(rule.imageAllowed("jpg", 65537L))
        assertFalse(rule.imageAllowed("gif", 32))
        assertFalse(poll.valid(parsePollRules(form, 8, 6)))
        assertFalse(poll.valid(parsePollRules(form, 9, 7)))
        assertTrue(poll.valid(rule))
        assertThrows(IllegalStateException::class.java) { parsePollRules(Jsoup.parse("<form></form>"), 9, 6) }
    }

    @Test fun pollOptionsAndLocalImageSelectionSurviveDraftRoundTrip() {
        assertEquals(poll, PollPost.decode(poll.encode()))
        assertFalse(poll.encode().contains(hash))
        val rules = PollRules(2, hash)
        assertFalse(poll.copy(choices = poll.choices + PollChoice("Ocean")).valid(rules))
        assertFalse(poll.copy(choices = listOf(PollChoice("A"), PollChoice("A "))).valid(rules))
        assertFalse(poll.copy(votes = 3).valid(rules))
        assertFalse(poll.copy(days = -1).valid(rules))
        assertEquals("River\nLake", poll.fields()["polloptions"])
        assertEquals("2", poll.fields()["maxchoices"])
        assertEquals("1", poll.fields()["visibilitypoll"])
        assertEquals("0", poll.fields()["overt"])
    }
}
