package com.kidozh.discuzhub

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.kidozh.discuzhub.database.ThreadDraftDatabase
import com.kidozh.discuzhub.entities.ThreadDraft
import org.junit.Assert.*
import org.junit.Test
import java.util.Date

class EditorStorageTest {
    @Test fun scopedDraftsSurviveReopeningAndClearOnlyCurrentAccount() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "editor-storage-test.db"
        fun open() = Room.databaseBuilder(context, ThreadDraftDatabase::class.java, name).build()
        context.deleteDatabase(name)
        val clip = ByteArray(250000) { it.toByte() }
        var db = open()
        try {
            fun save(uid: Int?) = db.getbbsThreadDraftDao().insert(
                ThreadDraft("", "正文", Date(), 4, "2", "版块", "0", "", "").apply {
                    ownerUid = uid
                    replyTid = 42
                    voiceClip = clip
                }).toInt()
            val id = save(7)
            val other = save(8)
            val legacy = save(null)
            db.close()
            db = open()
            val dao = db.getbbsThreadDraftDao()
            assertNull(dao.find(4, 8, id))
            assertNull(dao.find(5, 7, id))
            assertNull(dao.find(4, 0, id))
            assertArrayEquals(clip, dao.find(4, 7, id).voiceClip)
            assertEquals(42, dao.find(4, 7, id).replyTid.toInt())
            dao.clearAccount(4, 7)
            assertNull(dao.find(4, 7, id))
            assertEquals("正文", dao.find(4, 8, other).content)
            assertNull(dao.find(4, 7, legacy).ownerUid)
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
