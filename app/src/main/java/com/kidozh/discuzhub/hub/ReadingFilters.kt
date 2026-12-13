package com.kidozh.discuzhub.hub

import android.content.Context
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import java.util.Locale

class ReadingFilters(context: Context, site: Int, user: Int) {
    private val prefs = context.getSharedPreferences("reading.$site.$user", 0)
    private fun words(fid: Int) = prefs.getString("words.$fid", "").orEmpty()
    private fun ids() = prefs.getStringSet("threads", emptySet()).orEmpty()
    fun muted(tid: Int) = tid.toString() in ids()
    fun toggle(tid: Int) {
        if (tid <= 0) return
        val next = ids().toMutableSet()
        if (!next.add("$tid")) next.remove("$tid")
        prefs.edit().putStringSet("threads", next).apply()
    }
    fun hidden(tid: Int, fid: Int, title: String): Boolean {
        if (tid <= 0) return false
        return muted(tid) || matches(title, words(0)) || (fid > 0 && matches(title, words(fid)))
    }
    fun edit(context: Context, fid: Int, changed: () -> Unit) {
        val zh = Locale.getDefault().language == "zh"
        val editor = EditText(context).apply {
            setText(words(fid))
            minLines = 3
            maxLines = 10
            hint = if (zh) "每行一个标题关键词" else "One title keyword per line"
        }
        val title = if (fid > 0) (if (zh) "本版块屏蔽词" else "Forum keywords")
            else (if (zh) "全站屏蔽词" else "Site-wide keywords")
        AlertDialog.Builder(context).setTitle(title).setView(editor)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                prefs.edit().putString("words.$fid", editor.text.toString().trim()).apply()
                changed()
            }.show()
    }
    fun resetMuted(context: Context) {
        val zh = Locale.getDefault().language == "zh"
        AlertDialog.Builder(context).setTitle(if (zh) "恢复显示全部静音主题？" else "Show all muted threads again?")
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> prefs.edit().remove("threads").apply() }.show()
    }
    companion object {
        fun matches(title: String, words: String) = words.isNotBlank() && words.lineSequence().map(String::trim)
            .any { it.isNotEmpty() && title.contains(it, ignoreCase = true) }
    }
}
