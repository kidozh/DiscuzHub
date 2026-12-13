package com.kidozh.discuzhub

import com.kidozh.discuzhub.entities.*
import com.kidozh.discuzhub.hub.*
import com.kidozh.discuzhub.results.PostParameterResult.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.util.Date

class EditorTest {
    @Test fun quoteAndFilesRoundTripWithoutCredentials() {
        val draft = ThreadDraft("", "reply", Date(), 1, "34", "board", "0", "", "")
        val post = Post().apply {
            author = "名字"
            pid = 43
            message = "A".repeat(400)
            publishAt = Date(44444)
        }
        draft.replyTid = 32
        draft.editorData = EditorDrafts.encode(post, listOf(UploadAttachment(2, "a.txt"),
            UploadAttachment(7, "b.zip", "说明"), UploadAttachment(2, "a.txt")), "19")
        val restored = EditorDrafts.quote(draft)!!
        assertEquals(32, restored.tid)
        assertEquals(43, restored.pid)
        assertEquals("名字", restored.author)
        assertEquals(300, restored.message.length)
        assertEquals(44444L, restored.publishAt.time)
        assertEquals(listOf(2, 7), EditorDrafts.files(draft).map { it.aid })
        assertEquals("说明", EditorDrafts.files(draft).last().description)
        assertEquals("19", EditorDrafts.category(draft))
        draft.replyTid = null
        assertNull(EditorDrafts.quote(draft))
        draft.editorData = null
        assertTrue(EditorDrafts.files(draft).isEmpty())
        assertNull(EditorDrafts.category(draft))
    }

    @Test fun recoveredInlineImagesAreBoundOnlyOnce() {
        assertEquals(listOf("91"), EditorUpload.imageIds("[attachimg]91[/attachimg][attachimg]91[/attachimg][attachimg]999x[/attachimg]"))
    }

    @Test fun capacityHonorsFileQuotaAndDailyQuota() {
        val permissions = AllowPermission()
        permissions.uploadHash = "a"
        assertEquals(0, voiceCapacity(permissions))
        permissions.uploadSize.m4a = -1
        assertEquals(60, voiceSeconds(voiceCapacity(permissions)))
        permissions.remainedAttachment = RemainedAttachment().apply { count = 1; size = 24096 }
        assertEquals(5, voiceSeconds(voiceCapacity(permissions)))
        permissions.uploadSize.m4a = 12096
        assertEquals(2, voiceSeconds(voiceCapacity(permissions)))
        permissions.remainedAttachment!!.count = 0
        assertEquals(0, voiceCapacity(permissions))
    }

    @Test fun sendBindsAudioToOriginalReplyWithoutReencodingOrPostingOnUploadFailure() {
        val permission = AllowPermission().apply { uploadSize.m4a = -1; uploadHash = "test" }
        var result = "72"
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("/upload", request.url.encodedPath)
            assertTrue(request.body is MultipartBody)
            Response.Builder().code(200).message("OK").protocol(Protocol.HTTP_1_1).request(request)
                .body(result.toResponseBody()).build()
        }.build()
        val request = Request.Builder().url("https://example.org/reply?tid=42")
            .post(FormBody.Builder().addEncoded("message", "%C4%E3").add("reppid", "88").build()).build()
        fun attach() = VoiceNote.attach(request, client, "https://example.org/upload", 7, permission, byteArrayOf(1))
        val sent = attach()
        assertEquals(request.url, sent.url)
        val form = sent.body as FormBody
        assertEquals("%C4%E3%0A%5Battach%5D72%5B%2Fattach%5D", form.encodedValue(0))
        assertEquals("88", form.value(1))
        assertEquals("attachnew[72][description]", form.name(2))
        result = "-4"
        assertThrows(IllegalArgumentException::class.java) { attach() }
    }
}
