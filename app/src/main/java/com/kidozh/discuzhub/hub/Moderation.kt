package com.kidozh.discuzhub.hub

import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONObject
import java.time.LocalDate

internal enum class ModAction(val zh: String, val en: String, val op: String, val timed: Boolean = false) {
    Pin("置顶", "Pin", "stick", true), Unpin("取消置顶", "Unpin", "stick"),
    Digest("精华", "Feature", "digest", true), Undigest("取消精华", "Unfeature", "digest"),
    Highlight("高亮", "Highlight", "highlight", true), Reset("取消高亮", "Clear highlight", "highlight"),
    Recommend("推荐", "Recommend", "recommend", true), Unrecommend("取消推荐", "Undo recommendation", "recommend"),
    Bump("提升", "Bump", "bump", true), Down("下沉", "Sink", "down"),
    Close("关闭", "Close thread", "close", true), Open("打开", "Reopen", "open", true),
    Delete("删除", "Delete", "delete")
}

internal data class Moderation(val action: ModAction, val reason: String, val level: Int = 1,
    val color: Int = 1, val expiry: LocalDate? = null) {
    fun fields(): Map<String, String> {
        require(reason.isNotBlank())
        val values = mutableMapOf("operations[]" to action.op, "modsubmit" to "yes", "reason" to reason.trim())
        when (action) {
            ModAction.Pin, ModAction.Digest -> {
                require(level in 1..3)
                values["${action.op}level"] = "$level"
            }
            ModAction.Unpin, ModAction.Undigest -> values["${action.op}level"] = "0"
            ModAction.Highlight, ModAction.Reset -> {
                require(color in 1..8)
                values["highlight_color"] = if (action == ModAction.Highlight) "$color" else "0"
                values["highlight_style[1]"] = if (action == ModAction.Highlight) "1" else "0"
            }
            ModAction.Recommend, ModAction.Unrecommend ->
                values["isrecommend"] = if (action == ModAction.Recommend) "1" else "0"
            else -> Unit
        }
        if (expiry != null) {
            require(action.timed && expiry.isAfter(LocalDate.now()))
            val key = if (action == ModAction.Open) "close" else action.op
            values["expiration$key"] = expiry.toString()
        }
        return values
    }
}

internal fun DiscuzApi.moderate(fid: Int, tid: Int, change: Moderation) {
    require(uid != null && uid > 0 && fid > 0 && tid > 0)
    val fields = change.fields()
    require(encoding.newEncoder().canEncode(change.reason))
    if (change.action == ModAction.Delete) {
        val flag = request("forumindex").getJSONObject("group").optString("allowdelpost")
        check(flag in listOf("1", "true"))
    }
    val current = request("viewthread", mapOf("tid" to "$tid"), 5)
    val thread = current.getJSONObject("thread")
    check(current.optString("ismoderator") == "true" || current.optInt("ismoderator") > 0)
    check(current.getInt("fid") == fid && thread.optInt("fid", fid) == fid &&
        thread.getInt("tid") == tid && thread.optInt("displayorder") >= 0)
    val hash = current.text("formhash")
    check(hash.isNotBlank())
    val form = FormBody.Builder(encoding).add("formhash", hash).add("fid", "$fid").add("moderate[]", "$tid")
    fields.forEach { (key, value) -> form.add(key, value) }
    val url = base.resolve("api/mobile/index.php?version=4&module=topicadmin&action=moderate&modsubmit=yes&fid=$fid&tid=$tid")!!
    http.newCall(Request.Builder().url(url).post(form.build()).build()).execute().use {
        check(it.isSuccessful)
        val response = JSONObject(checkNotNull(it.body).string().trimStart('\uFEFF'))
        check(response.getJSONObject("Message").getString("messageval").substringBefore("//") == "admin_succeed")
    }
}
