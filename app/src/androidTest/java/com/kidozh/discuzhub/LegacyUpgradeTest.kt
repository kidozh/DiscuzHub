package com.kidozh.discuzhub

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.platform.app.InstrumentationRegistry
import com.kidozh.discuzhub.database.*
import org.junit.Assert.*
import org.junit.Test

class LegacyUpgradeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun <T : RoomDatabase> upgrade(type: Class<T>, schema: LegacyTables, field: String, value: String) {
        val name = "migration-test-${schema.table}.db"
        for (old in 1 until schema.version) {
            context.deleteDatabase(name)
            try {
                val source = if (old == 1) schema.legacy else schema.table
                context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use {
                    it.execSQL("CREATE TABLE $source (id INTEGER PRIMARY KEY, $field TEXT, extra TEXT)")
                    it.execSQL("INSERT INTO $source VALUES (8, ?, 'old')", arrayOf(value))
                    it.version = old
                }
                val room = Room.databaseBuilder(context, type, name).addMigrations(*schema.migrations()).build()
                try {
                    val db = room.openHelper.writableDatabase
                    db.query("SELECT $field FROM ${schema.table} WHERE id=8").use {
                        assertTrue(it.moveToFirst())
                        assertEquals(value, it.getString(0))
                    }
                    db.query("SELECT extra FROM original_${schema.table}_$old").use {
                        assertTrue(it.moveToFirst())
                        assertEquals("old", it.getString(0))
                    }
                } finally { room.close() }
            } finally { context.deleteDatabase(name) }
        }
    }

    @Test fun upgradePersonalData() {
        upgrade(DiscuzDatabase::class.java, LegacyTables.Discuz, "base_url", "https://example.org/bbs")
        upgrade(UserDatabase::class.java, LegacyTables.User, "uid", "72")
        upgrade(ThreadDraftDatabase::class.java, LegacyTables.ThreadDraft, "content", "草稿正文")
        upgrade(ViewHistoryDatabase::class.java, LegacyTables.ViewHistory, "tid", "42")
    }
}
