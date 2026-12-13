package com.kidozh.discuzhub

import android.content.Intent
import android.widget.EditText
import android.view.View
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.kidozh.discuzhub.activities.PublishActivity
import com.kidozh.discuzhub.database.ThreadDraftDatabase
import com.kidozh.discuzhub.entities.*
import com.kidozh.discuzhub.hub.EditorDrafts
import com.kidozh.discuzhub.hub.parsePollRules
import org.jsoup.Jsoup
import com.kidozh.discuzhub.utilities.ConstUtils
import com.kidozh.discuzhub.viewModels.PostThreadViewModel
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Date
import kotlin.concurrent.thread

class EditorFlowTest {
    // Android uses ICU. A literal closing brace in a Java regex can fail only on device.
    @Test fun parsesPollLimitsOnAndroidWithAndWithoutPictureSupport() {
        val settings = """var maxoptions = parseInt("7");"""
        fun form(script: String) = Jsoup.parse("<form id=postform><script>$settings $script</script></form>")
        val plain = parsePollRules(form(""), 2, 7)
        assertEquals(7, plain.max)
        assertNull(plain.key)
        val hash = "ab".repeat(16)
        val picture = form("""var options = {
            upload_url: SITEURL + 'misc.php?mod=swfupload&action=swfupload&operation=poll&fid=2',
            post_params: {"uid":"7","hash":"$hash"}, file_size_limit: "64", file_types: "*.jpg;*.png" };
        """)
        assertTrue(parsePollRules(picture, 2, 7).imageAllowed("jpg", 65536))
        assertNull(parsePollRules(picture, 2, 8).key)
    }

    @Test fun replyRestoresEditorAndSavesCurrentTextUnderCorrectAccount() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val fixture = thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (_: java.io.IOException) { break }
                socket.use {
                    it.soTimeout = 10000
                    val input = it.getInputStream().bufferedReader()
                    val header = input.readLine().orEmpty()
                    while (!input.readLine().isNullOrBlank()) { }
                    val body = if (header.contains("module=checkpost") && header.contains("fid=2")) {
                        """{"Variables":{"member_uid":"7","member_username":"River","formhash":"test","allowperm":{"allowreply":"1","uploadhash":"token","allowupload":{"m4a":"-1"}}}}"""
                    } else """{"Variables":{}}"""
                    it.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n" +
                        "Content-Length: ${body.length}\r\nConnection: close\r\n\r\n$body").toByteArray())
                }
            }
        }
        val site = Discuz("http://127.0.0.1:${server.localPort}", "Test", "X3.5", "UTF-8", 5, "",
            0, 0, "", 0, "", "", "", false, false).apply { id = -server.localPort }
        val user = User(null, "", 7, "River", "", 0, 0).apply { id = site.id; belongedBBSID = site.id }
        val dao = ThreadDraftDatabase.getInstance(context).getbbsThreadDraftDao()
        val draft = ThreadDraft("", "first", Date(), site.id, "2", "Test", "0", "", "").apply {
            ownerUid = 7
            replyTid = 42
            editorData = EditorDrafts.encode(Post().apply { pid = 51; author = "Sky"; message = "Quote" },
                listOf(UploadAttachment(9, "doc.txt")), null)
        }
        draft.id = dao.insert(draft).toInt()
        val intent = Intent(context, PublishActivity::class.java)
            .putExtra(ConstUtils.PASS_BBS_ENTITY_KEY, site)
            .putExtra(ConstUtils.PASS_BBS_USER_KEY, user)
            .putExtra(ConstUtils.PASS_THREAD_DRAFT_KEY, draft)
            .putExtra(ConstUtils.PASS_POST_TYPE, ConstUtils.TYPE_POST_REPLY)
            .putExtra(ConstUtils.PASS_REPLY_POST, EditorDrafts.quote(draft))
            .putExtra("tid", 42).putExtra("fid", "2").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ActivityScenario.launch<PublishActivity>(intent).use { editor ->
                var ready = false
                val start = System.currentTimeMillis()
                while (!ready && System.currentTimeMillis() - start < 30000) {
                    editor.onActivity { ready = it.findViewById<View>(R.id.voice_note).visibility == View.VISIBLE }
                    if (!ready) java.lang.Thread.sleep(150)
                }
                assertTrue("valid forum voice permission should enable recording", ready)
                editor.onActivity {
                    val model = ViewModelProvider(it)[PostThreadViewModel::class.java]
                    assertEquals(9, model.uploadAttachmentListLiveData.value!!.single().aid)
                    val text = it.findViewById<EditText>(R.id.bbs_post_thread_message)
                    assertEquals("first", text.text.toString())
                    text.setText("second")
                    val bar = it.findViewById<androidx.appcompat.widget.Toolbar>(R.id.toolbar)
                    it.onOptionsItemSelected(bar.menu.findItem(R.id.bbs_post_thread_toolbar_save_draft))
                }
            }
            val until = System.currentTimeMillis() + 15000
            while (dao.find(site.id, 7, draft.id).content != "second" && System.currentTimeMillis() < until) java.lang.Thread.sleep(100)
            val saved = dao.find(site.id, 7, draft.id)
            assertEquals("second", saved.content)
            assertEquals(42, saved.replyTid.toInt())
            assertEquals(51, EditorDrafts.quote(saved)!!.pid)
            assertEquals("doc.txt", EditorDrafts.files(saved).single().fileName)
            assertNull(dao.find(site.id, 8, draft.id))
        } finally {
            server.close()
            fixture.join(2000)
            dao.delete(draft)
        }
    }
}
