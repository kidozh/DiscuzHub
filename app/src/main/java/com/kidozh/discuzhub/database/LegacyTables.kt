package com.kidozh.discuzhub.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Direct upgrades from the Java tables and intermediate Kotlin layouts.
 * The original table stays in the app-private database for recovery. */
enum class LegacyTables(val version: Int, val table: String, val legacy: String, val create: String) {
    Discuz(5, "Discuz", "bbsInformation",
        """CREATE TABLE IF NOT EXISTS `Discuz` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            `base_url` TEXT NOT NULL,
            `site_name` TEXT NOT NULL,
            `discuz_version` TEXT NOT NULL,
            `version` INTEGER NOT NULL,
            `plugin_version` TEXT NOT NULL,
            `total_posts` INTEGER NOT NULL,
            `total_members` INTEGER NOT NULL,
            `default_fid` INTEGER NOT NULL,
            `mysite_id` TEXT NOT NULL,
            `ucenter_url` TEXT NOT NULL,
            `register_name` TEXT NOT NULL,
            `charset` TEXT NOT NULL,
            `primaryColor` TEXT NOT NULL,
            `hideRegister` INTEGER NOT NULL,
            `qqConnect` INTEGER NOT NULL,
            `isSync` INTEGER NOT NULL,
            `addedTime` INTEGER NOT NULL,
            `updateTime` INTEGER NOT NULL,
            `position` INTEGER NOT NULL)"""),
    ThreadDraft(5, "ThreadDraft", "bbsThreadDraft",
        """CREATE TABLE IF NOT EXISTS `ThreadDraft` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            `subject` TEXT,
            `content` TEXT,
            `lastUpdateAt` INTEGER,
            `belongBBSId` INTEGER NOT NULL,
            `fid` TEXT,
            `forumName` TEXT,
            `typeid` TEXT,
            `typeName` TEXT,
            `apiString` TEXT,
            `password` TEXT,
            `freeMessage` TEXT, `ownerUid` INTEGER, `replyTid` INTEGER, `editorData` TEXT, `voiceClip` BLOB)"""),
    User(4, "User", "forumUserBriefInfo",
        """CREATE TABLE IF NOT EXISTS `User` (`auth` TEXT,
            `saltkey` TEXT NOT NULL,
            `uid` INTEGER NOT NULL,
            `username` TEXT NOT NULL,
            `avatarUrl` TEXT NOT NULL,
            `readPerm` INTEGER NOT NULL,
            `groupId` INTEGER NOT NULL,
            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            `belongedBBSID` INTEGER NOT NULL,
            `position` INTEGER NOT NULL)"""),
    ViewHistory(3, "ViewHistory", "ViewHistory",
        """CREATE TABLE IF NOT EXISTS `ViewHistory` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            `avatarURL` TEXT NOT NULL,
            `name` TEXT NOT NULL,
            `belongedBBSId` INTEGER NOT NULL,
            `description` TEXT NOT NULL,
            `type` INTEGER NOT NULL,
            `fid` INTEGER NOT NULL,
            `tid` INTEGER NOT NULL,
            `recordAt` INTEGER NOT NULL)""");

    fun migrations(): Array<Migration> = (1 until version).map { old ->
        object : Migration(old, version) {
            override fun migrate(db: SupportSQLiteDatabase) {
                fun columns(name: String) = db.query("PRAGMA table_info(`$name`)").use { rows ->
                    buildList { while (rows.moveToNext()) add(rows.getString(1)) }
                }
                val source = if (columns(table).isEmpty()) legacy else table
                val fields = columns(source).map(String::lowercase)
                val archive = "original_${table}_$old"
                if (fields.isNotEmpty()) db.execSQL("ALTER TABLE `$source` RENAME TO `$archive`")
                db.execSQL(create)
                if (fields.isEmpty()) return
                val select = db.query("PRAGMA table_info(`$table`)").use { rows ->
                    buildList {
                        while (rows.moveToNext()) {
                            val column = rows.getString(1)
                            val type = rows.getString(2)
                            val nullable = rows.getInt(3) == 0
                            val value = if (column.lowercase() in fields) "CAST(`$column` AS $type)" else "NULL"
                            val fallback = when {
                                column == "id" -> "rowid"
                                column == "isSync" -> "1"
                                type == "TEXT" -> "''"
                                else -> "0"
                            }
                            add(if (nullable) value else "COALESCE($value,$fallback)")
                        }
                    }.joinToString()
                }
                db.execSQL("INSERT INTO `$table` SELECT $select FROM `$archive`")
            }
        }
    }.toTypedArray()
}
