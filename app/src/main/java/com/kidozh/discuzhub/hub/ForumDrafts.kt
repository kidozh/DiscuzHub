package com.kidozh.discuzhub.hub

import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.Request
import org.jsoup.nodes.Element

internal data class DraftForm(val tid: Int, val fid: Int, val pid: Int, val action: HttpUrl,
    val fields: Map<String, List<String>>, val subject: String, val message: String)

private fun Element.preservedFields(): Map<String, List<String>> {
    val ignored = setOf("save", "delete", "delattachop", "handlekey", "message", "subject", "wysiwyg",
        "imglocalid[]", "localid[]", "posttime")
    val fields = mutableListOf<Pair<String, String>>()
    for (node in select("input[name],select[name],textarea[name]")) {
        val name = node.attr("name")
        val type = node.attr("type").lowercase()
        if (node.hasAttr("disabled") || name.isBlank() || name in ignored ||
            name.startsWith("attachnew[") || name.startsWith("attachupdate[") ||
            type in setOf("submit", "file", "image", "password", "button", "reset")) continue
        if (type in setOf("checkbox", "radio") && !node.hasAttr("checked")) continue
        if (node.tagName() == "select") {
            val selected = node.select("option[selected]:not([disabled])")
            selected.forEach { fields.add(name to it.attr("value")) }
            if (selected.isEmpty() && !node.hasAttr("multiple"))
                node.selectFirst("option:not([disabled])")?.let { fields.add(name to it.attr("value")) }
        } else fields.add(name to node.valValue())
    }
    return fields.groupBy({ it.first }, { it.second })
}

private fun Element.valValue() = if (tagName() == "textarea") wholeText() else attr("value")

internal fun DiscuzApi.draft(tid: Int, fid: Int): DraftForm {
    require(uid != null && uid > 0 && tid > 0 && fid > 0)
    val data = request("viewthread", mapOf("tid" to "$tid", "page" to "1"), 5)
    val thread = data.getJSONObject("thread")
    check(thread.getInt("tid") == tid && thread.getInt("displayorder") == -4 && thread.getInt("authorid") == uid &&
        data.optInt("fid", thread.optInt("fid")) == fid && thread.optInt("fid", fid) == fid)
    val first = data.rows("postlist").single { it.optInt("first") == 1 }
    val pid = first.getInt("pid")
    check(pid > 0 && first.getInt("tid") == tid && first.getInt("authorid") == uid)
    val doc = page("forum.php?mod=post&action=edit&fid=$fid&tid=$tid&pid=$pid")
    val form = checkNotNull(doc.selectFirst("form#postform"))
    val action = form.requireForm(base, data.text("formhash"), "mod" to "post", "action" to "edit", "editsubmit" to "yes")
    check(action.queryParameterNames.none { it in setOf("delete", "save", "delattachop", "formhash") })
    val fields = form.preservedFields()
    mapOf("tid" to tid, "fid" to fid, "pid" to pid).forEach { (key, value) ->
        check(fields[key]?.distinct()?.singleOrNull() == "$value" &&
            (action.queryParameter(key) ?: "$value") == "$value")
    }
    check(listOf("special", "sortid").all { key -> fields[key].orEmpty().all { it == "0" || it.isBlank() } })
    check(form.selectFirst("input[name=save]:not([disabled])") != null)
    val title = form.select("input[name=subject]:not([disabled])").single().attr("value")
    val text = form.select("textarea[name=message]:not([disabled])").single().wholeText()
    return DraftForm(tid, fid, pid, action, fields, title, text)
}

/** Never replay changes or infer publication merely from a successful HTTP status. */
internal fun DiscuzApi.updateDraft(original: DraftForm, title: String, body: String, publish: Boolean) {
    require(title.isNotBlank() && body.isNotBlank() && encoding.newEncoder().canEncode(title + body))
    val fresh = draft(original.tid, original.fid)
    check(fresh == original)
    val form = FormBody.Builder(encoding)
    for ((key, values) in fresh.fields) values.forEach { form.add(key, it) }
    form.add("subject", title.trim()).add("message", body).add("wysiwyg", "0").add("delattachop", "0")
    if (!publish) form.add("save", "1")
    val target = fresh.action.newBuilder().setQueryParameter("mobile", "no").build()
    val post = Request.Builder().url(target).post(form.build()).build()
    http.newCall(post).execute().use { check(it.isSuccessful || it.code in setOf(301, 302, 303)) }
    if (publish) {
        val result = request("viewthread", mapOf("tid" to "${fresh.tid}", "page" to "1"), 5)
        val thread = result.getJSONObject("thread")
        check(thread.getInt("tid") == fresh.tid && thread.getInt("authorid") == uid &&
            thread.getInt("displayorder") >= 0 && thread.text("subject") == title.trim().plain() &&
            result.rows("postlist").any { it.optInt("pid") == fresh.pid && it.optInt("first") == 1 && it.optInt("authorid") == uid })
    } else {
        val result = draft(original.tid, original.fid)
        check(result.pid == fresh.pid && result.subject == title.trim() &&
            result.message.replace("\r\n", "\n") == body.replace("\r\n", "\n"))
    }
}
