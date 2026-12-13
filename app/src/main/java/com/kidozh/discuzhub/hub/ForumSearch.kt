package com.kidozh.discuzhub.hub

import org.json.JSONObject
import java.io.Serializable

internal data class SearchOptions(
    val keyword: String = "", val author: String = "", val since: String = "0",
    val order: String = "lastpost", val fullText: Boolean = false, val ascending: Boolean = false,
    val older: Boolean = false, val board: Int = 0
) : Serializable {
    val fields get() = mapOf("srchtxt" to keyword.trim(), "srchuname" to author.trim(),
        "srchtype" to if (fullText) "fulltext" else "title", "srchfrom" to since, "orderby" to order,
        "ascdesc" to if (ascending) "asc" else "desc", "before" to if (older) "1" else "0")
    fun encode() = JSONObject(fields).put("srchfid", board)
    companion object {
        fun decode(data: JSONObject) = SearchOptions(data.getString("srchtxt"), data.getString("srchuname"),
            data.getString("srchfrom"), data.getString("orderby"), data.getString("srchtype") == "fulltext",
            data.getString("ascdesc") == "asc", data.getString("before") == "1", data.optInt("srchfid"))
    }
}

internal data class SearchForm(val hash: String, val notice: String, val fullText: Boolean,
    val times: Map<String, String>, val orders: Map<String, String>, val boards: Map<Int, String>)

internal data class SearchPage(val options: SearchOptions, val number: Int, val hits: List<Entry>, val hasMore: Boolean)

internal fun DiscuzApi.searchForm(): SearchForm {
    val doc = page("search.php?mod=forum&adv=1")
    doc.checkChallenge()
    check(doc.selectFirst("#messagetext") == null)
    val form = checkNotNull(doc.selectFirst("input[name=srchuname]")?.closest("form"))
    check(form.route(base, "search.php", "mod" to "forum") != null)
    val hash = checkNotNull(form.input("formhash")?.takeIf { it.isNotBlank() })
    fun options(name: String) = form.select("select[name=\"$name\"]:not([disabled]) option[value]:not([disabled])")
        .associate { it.attr("value") to it.text().trim() }
    return SearchForm(hash, form.selectFirst("p")?.text().orEmpty(),
        form.selectFirst("input[name=srchtype][value=fulltext]:not([disabled])") != null,
        options("srchfrom").filterKeys { it in setOf("0", "86400", "172800", "604800", "2592000", "7776000", "15552000", "31536000") },
        options("orderby").filterKeys { it in setOf("lastpost", "dateline", "replies", "views") },
        (options("srchfid") + options("srchfid[]")).mapNotNull { (id, label) ->
            id.toIntOrNull()?.takeIf { it > 0 }?.let { it to label }
        }.toMap())
}

internal fun DiscuzApi.search(original: SearchForm, options: SearchOptions, page: Int): SearchPage {
    require(options.board == 0 && options.keyword.isNotBlank() && page > 0)
    val current = searchForm()
    check(original == current && (!options.fullText || current.fullText) &&
        (options.order == "lastpost" || options.order in current.orders) &&
        (options.since == "0" || options.since in current.times))
    val fields = options.fields.filterValues(String::isNotEmpty) + ("formhash" to current.hash)
    require(fields.values.all { encoding.newEncoder().canEncode(it) })
    val response = request("search", mapOf("mod" to "forum", "page" to "$page"), 5, fields)
    check(response.has("threadlist"))
    val rows = response.rows("threadlist").mapNotNull {
        val tid = it.optInt("tid")
        val title = it.text("subject")
        if (tid <= 0 || title.isBlank()) null else Entry(title,
            listOf("forumname", "author", "dateline", "message").map(it::text).filter(String::isNotBlank).joinToString(" · "),
            tid, it.optInt("fid"))
    }.distinctBy(Entry::tid)
    val perPage = response.optInt("tpp")
    return SearchPage(options, page, rows, rows.isNotEmpty() && perPage > 0 && page * perPage < response.optInt("total"))
}
