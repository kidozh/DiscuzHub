package com.kidozh.discuzhub.hub

import org.json.JSONObject
import org.jsoup.nodes.Document
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal data class GroupInfo(val fid: Int, val title: String, val description: String, val status: String,
    val join: Int?, val visible: Boolean?, val canRead: Boolean, val categories: List<String>,
    val membership: Boolean?, val manage: Boolean)

internal fun groupPath(fid: Int) = "forum.php?mod=group&fid=$fid"

internal fun DiscuzApi.group(fid: Int): GroupInfo {
    require(fid > 0)
    val doc = page(groupPath(fid))
    val root = checkNotNull(doc.selectFirst("#ct"))
    check(doc.selectFirst("#messagetext") == null)
    val links = root.select("a[href]")
    val read = links.any { it.route(base, "forum.php", "mod" to "forumdisplay", "fid" to "$fid") != null }
    val manage = links.any { it.route(base, "forum.php", "mod" to "group", "fid" to "$fid", "action" to "manage") != null }
    val membership = when {
        root.selectFirst("form[id^=groupexitform_]") != null -> true
        root.selectFirst("form[id^=groupjoinform_]") != null -> false
        else -> null
    }
    val data = try { request("forum", mapOf("fid" to "$fid"), 5).getJSONObject("forum") }
        catch (_: MissingModule) { null }
    if (data != null) check(data.getInt("fid") == fid)
    val categories = if (read && data != null) try {
        request("threadclass", mapOf("fid" to "$fid"), 5).rows("threadtypes")
            .filter { it.optInt("fid") == fid && it.optInt("typeid") > 0 && it.optString("enablechecked").trim() == "checked=\"checked\"" }
            .map { it.text("name") }.filter(String::isNotBlank).distinct()
    } catch (_: MissingModule) { emptyList() } else emptyList()
    return GroupInfo(fid, data?.text("name").orEmpty().ifEmpty { root.selectFirst("#gh h1, h1")?.text().orEmpty() },
        data?.text("description").orEmpty(), root.selectFirst("#gh p.mtm.xi1, .mn .xlda dd.xi1")?.text().orEmpty(),
        data?.optString("jointype")?.toIntOrNull(), when (data?.optString("gviewperm")) {
            "1", "true" -> true
            "0", "false" -> false
            else -> null
        }, read, categories, membership, manage)
}

internal fun DiscuzApi.membership(original: GroupInfo): GroupInfo {
    val fid = original.fid
    val joining = !checkNotNull(original.membership)
    val hash = accountHash()
    val action = if (joining) "join" else "out"
    val field = if (joining) "groupjoin" else "groupexit"
    val doc = page(groupPath(fid))
    val form = doc.select("#ct form[id^=${field}form_]").single()
    form.requireForm(base, hash, "mod" to "group", "action" to action, "fid" to "$fid")
    val submit = form.select("[name=$field]:not([disabled])").single()
    val reply = page("forum.php?mod=group&action=$action&fid=$fid&inajax=1&handlekey=hub_group",
        mapOf("formhash" to hash, field to submit.attr("value").ifBlank { "1" }))
    check(reply.outerHtml().contains("succeedhandle_hub_group("))
    return group(fid).also { check(it.membership != original.membership) }
}

internal data class Article(val title: String, val subtitle: String, val paragraphs: List<String>,
    val related: Map<Int, String>, val comments: List<Entry>)

internal fun articlePath(id: Int) = "portal.php?mod=view&aid=$id"
internal fun commentsPath(id: Int) = "portal.php?mod=comment&id=$id&idtype=aid"

private fun Document.comments() = select("#ct dl[id^=comment_]").mapNotNull {
    val message = it.selectFirst("dd")?.text()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
    val meta = it.selectFirst("dt")?.clone()
    meta?.select(".y")?.remove()
    Entry(meta?.text().orEmpty(), message)
}

internal fun DiscuzApi.article(id: Int): Article {
    require(id > 0)
    val doc = page(articlePath(id))
    check(doc.selectFirst("#messagetext") == null)
    val body = checkNotNull(doc.selectFirst("#article_content")).clone()
    body.select("script,style,iframe").remove()
    body.select("p,br,div,li").forEach { it.after("\n") }
    val paragraphs = body.wholeText().lineSequence().map(String::trim).filter(String::isNotBlank).toList()
    val related = doc.select("#related_article li > a[href]").mapNotNull {
        val aid = it.route(base, "portal.php", "mod" to "view")?.queryParameter("aid")?.toIntOrNull()
        if (aid != null && aid > 0 && aid != id) aid to it.text() else null
    }.toMap()
    return Article(doc.selectFirst("#ct h1.ph")?.text().orEmpty(), doc.selectFirst("#ct .vw .h p.xg1")?.text().orEmpty(),
        paragraphs, related, doc.comments())
}

internal fun parseComments(payload: JSONObject, aid: Int): List<Entry> {
    require(aid > 0 && !payload.isNull("commentlist"))
    val format = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    return payload.rows("commentlist").mapNotNull {
        require((!it.has("id") || it.optInt("id") == aid) && (!it.has("idtype") || it.optString("idtype") == "aid"))
        val message = it.text("message").ifBlank { return@mapNotNull null }
        val seconds = it.optLong("dateline")
        val date = if (seconds in 1..9999999999L) format.format(Date(seconds * 1000)) else it.text("dateline")
        Entry(listOf(it.text("username").ifBlank { it.text("author") }, date).filter(String::isNotBlank).joinToString(" · "), message)
    }
}

internal fun DiscuzApi.comments(aid: Int, number: Int): List<Entry> {
    val params = mapOf("id" to "$aid", "idtype" to "aid", "page" to "$number")
    val response = try { request("portalcomment", params, 5) } catch (_: MissingModule) { null }
    if (response == null || (number == 1 && response.has("commentlist") && response.isNull("commentlist"))) {
        val doc = page(commentsPath(aid) + "&page=$number")
        check(doc.selectFirst("#ct") != null && doc.selectFirst("#messagetext") == null)
        return doc.comments()
    }
    return parseComments(response, aid)
}
