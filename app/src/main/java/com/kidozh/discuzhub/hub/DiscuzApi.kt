package com.kidozh.discuzhub.hub

import com.kidozh.discuzhub.entities.Discuz
import com.kidozh.discuzhub.utilities.bbsParseUtils
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.IOException

enum class Section(val zh: String, val en: String, val module: String, val view: String = "") {
    Boards("版块", "Forums", "forumindex"),
    New("最新主题", "Latest", "newthreads"),
    Hot("热门", "Trending", "hotthread"),
    Replies("新回复", "Active", "forumguide", "new"),
    Digest("精华", "Digest", "forumguide", "digest"),
    Unanswered("待回复", "Unanswered", "forumguide", "sofa"),
    HotBoards("热门版块", "Top forums", "hotforum"),
    Micro("微社区", "Community", "wsqindex"),
    Groups("群组", "Groups", "group"),
    Alerts("全部提醒", "Alerts", "mynotelist"),
    Responses("回复", "Replies", "mynotelist", "post"),
    Mentions("提到我", "Mentions", "mynotelist", "at"),
    Comments("点评", "Comments", "mynotelist", "pcomment"),
    Private("私信", "Messages", "mypm"),
    Public("公共消息", "Bulletins", "publicpm"),
    Mine("我的主题", "My threads", "mythread"),
    MyReplies("我的回复", "My replies", "mythread", "reply"),
    MyComments("我的点评", "My comments", "mythread", "postcomment"),
    Stars("收藏主题", "Saved threads", "myfavthread"),
    StarBoards("收藏版块", "Saved forums", "myfavforum");

    val paged get() = this != Boards && this != HotBoards
}

data class Entry(
    val title: String, val subtitle: String, val tid: Int = 0, val fid: Int = 0,
    val pid: Int = 0, val unread: Boolean = false,
    val chat: bbsParseUtils.privateMessage? = null, val link: String? = null,
    val replyCount: Int = 0
)

fun JSONObject.rows(key: String): List<JSONObject> = when (val items = opt(key)) {
    is JSONArray -> (0 until items.length()).mapNotNull(items::optJSONObject)
    is JSONObject -> items.keys().asSequence().mapNotNull(items::optJSONObject).toList()
    else -> emptyList()
}

fun String.plain() = Jsoup.parseBodyFragment(this).text()
fun JSONObject.text(key: String) = if (isNull(key)) "" else optString(key).plain()

class DiscuzApi(val site: Discuz, val uid: Int?, client: OkHttpClient) {
    internal val http = client.newBuilder().followRedirects(false).retryOnConnectionFailure(false).build()
    val base = (site.base_url.trimEnd('/') + "/").toHttpUrl()

    fun request(module: String, params: Map<String, String> = emptyMap(), version: Int = 4, body: Map<String, String>? = null): JSONObject {
        val url = base.newBuilder().addPathSegments("api/mobile/index.php")
            .addQueryParameter("version", version.toString()).addQueryParameter("module", module)
        params.forEach { (key, value) -> url.addQueryParameter(key, value) }
        val builder = Request.Builder().url(url.build())
        if (body != null) {
            val form = okhttp3.FormBody.Builder(encoding)
            body.forEach { (name, value) -> form.add(name, value) }
            builder.post(form.build())
        }
        return http.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val root = JSONObject(response.body!!.string().trimStart('\uFEFF'))
            val vars = root.optJSONObject("Variables")
            val message = root.optJSONObject("Message")
            if (message != null && message.text("messageval").isNotEmpty()) {
                val code = message.text("messageval").substringBefore("//")
                if (code == "module_not_exists" || module == "check" && version == 5 && code == "param_error") throw MissingModule()
                throw IOException(message.text("messagestr").ifBlank { message.text("messageval") })
            }
            if (module == "check") return@use root
            if (module == "portalcomment" && root.has("commentlist")) return@use root
            if (vars == null) throw IOException(module)
            if (uid != null && vars.optInt("member_uid") != uid) throw ExpiredSession()
            vars
        }
    }

    fun feed(section: Section, page: Int, keyword: String = ""): List<Entry> {
        val params = mutableMapOf("page" to page.toString())
        when (section.module) {
            "newthreads" -> {
                params["start"] = ((page - 1) * 20).toString()
                params["limit"] = "20"
                params["fids"] = request("forumindex").rows("forumlist")
                    .map { it.optInt("fid") }.filter { it > 0 }.joinToString(",")
            }
            "mynotelist" -> if (section.view.isNotBlank()) {
                params["view"] = "mypost"
                params["type"] = section.view
            }
            "group" -> {
                params["tpp"] = "20"
                if (keyword.isNotBlank()) params["kw"] = keyword.trim()
            }
            "mythread" -> params["type"] = section.view.ifBlank { "thread" }
            "forumguide" -> params["view"] = section.view
        }
        val vars = try {
            request(section.module, params, if (section.module in setOf("forumguide", "group")) 5 else 4)
        } catch (error: IOException) {
            val identifier = when (section) {
                Section.Replies -> "dz_newreply"
                Section.Digest -> "dz_digest"
                else -> throw error
            }
            val ext = request("extends", mapOf("identifier" to identifier, "page" to "$page"))
            return (ext.optJSONObject("extends_data") ?: ext.getJSONObject(identifier)).rows("list")
                .filter { it.optInt("clickvalue") > 0 && it.text("clicktype") in listOf("", "tid") }
                .map { Entry(it.text("title"), it.rows("fields").joinToString(" · ") { field -> field.text("value") }, it.optInt("clickvalue")) }
        }
        return entries(section, vars)
    }
}

class ExpiredSession : IOException()
class MissingModule : IOException()

fun entries(section: Section, vars: JSONObject): List<Entry> {
    val key = when (section) {
        Section.Boards -> "forumlist"
        Section.Groups -> "grouplist"
        Section.Micro -> "forum_threadlist"
        Section.HotBoards, Section.Mine, Section.MyComments, Section.MyReplies, Section.New, Section.Hot,
        Section.Digest, Section.Replies, Section.Unanswered -> "data"
        else -> "list"
    }
    val groups = vars.rows("catlist").associate { it.optInt("fid") to it.text("name") }
    return vars.rows(key).mapNotNull { row ->
        val fid = row.optInt("fid")
        val tid = row.optInt("tid")
        val author = row.text("author")
        val name = row.text("name")
        val title = row.text("subject").ifBlank { row.text("title") }
        val replies = row.text("replies")
        when (section) {
            Section.Groups -> if (fid > 0 && name.isNotBlank()) Entry(name, row.text("description"),
                link = "forum.php?mod=group&fid=$fid") else null
            Section.MyReplies, Section.MyComments -> if (tid > 0) Entry(title.ifBlank { "#$tid" },
                row.text("message").ifBlank { row.text("comment") }, tid, fid, row.optInt("pid")) else null
            Section.Boards, Section.HotBoards -> if (fid > 0) Entry(name,
                listOfNotNull(groups[row.optInt("fup")], row.text("description").take(100))
                    .filter(String::isNotBlank).joinToString(" · "), fid = fid, replyCount = row.optInt("todayposts")) else null
            Section.Stars, Section.StarBoards -> {
                val id = row.optInt("id")
                if (id <= 0) null else Entry(title, author, tid = if (section == Section.Stars) id else 0,
                    fid = if (section == Section.StarBoards) id else 0)
            }
            Section.Private -> {
                val peer = row.text("tousername")
                val pm = bbsParseUtils.privateMessage(row.optInt("plid"), row.optInt("isnew") == 1,
                    title, row.optInt("touid"), row.optInt("pmid"), row.optInt("msgfromid"),
                    row.text("msgfrom"), row.text("message"), peer, row.text("vdateline"))
                Entry(if (pm.toUid == 0 && title.isNotBlank()) title else peer.ifBlank { title }, pm.message, unread = pm.isNew, chat = pm)
            }
            Section.Public -> Entry(title, row.text("message"), link = "home.php?mod=space&do=pm&subop=viewg&pmid=${row.optInt("pmid")}")
            Section.Alerts, Section.Responses, Section.Mentions, Section.Comments -> {
                val note = row.optJSONObject("notevar")
                Entry(row.text("note"), note?.text("subject").orEmpty().ifEmpty { author },
                    note?.optInt("tid") ?: tid, pid = note?.optInt("pid") ?: 0,
                    unread = row.optInt("new") == 1, link = "home.php?mod=space&do=notice")
            }
            else -> if (tid > 0 && title.isNotEmpty()) Entry(title,
                listOf(author, row.text("dateline")).filter(String::isNotBlank).joinToString(" · "),
                tid, fid, replyCount = replies.toIntOrNull() ?: 0) else null
        }
    }
}
