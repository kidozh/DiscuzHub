package com.kidozh.discuzhub.hub

import okhttp3.HttpUrl
import org.jsoup.nodes.Document

internal data class Album(
    val id: Int, val title: String, val page: Int, val threads: List<Entry>, val editable: Boolean,
    val following: Boolean?, val removable: Set<Int>, val hasNext: Boolean
)

internal data class AlbumEditor(
    val id: Int?, val title: String, val description: String, val keywords: String,
    val hash: String, val limits: List<Int>
)

internal data class AlbumPicker(val tid: Int, val choices: Map<Int, String>, val hash: String)

internal fun albumPath(id: Int, page: Int = 1) = "forum.php?mod=collection&action=view&ctid=$id&page=$page"

internal fun parseAlbum(base: HttpUrl, doc: Document, id: Int, page: Int): Album {
    require(id > 0 && page > 0 && doc.selectFirst("#messagetext") == null)
    val root = checkNotNull(doc.selectFirst("#ct"))
    val title = checkNotNull(root.selectFirst("h1 a[href]"))
    check(title.route(base, "forum.php", "mod" to "collection", "action" to "view", "ctid" to "$id") != null)
    val edit = root.select("a[href]").any {
        it.route(base, "forum.php", "mod" to "collection", "action" to "edit", "op" to "edit", "ctid" to "$id") != null
    }
    val following = root.selectFirst("a#followlink")?.let { it.selectFirst("i.u") != null }
    val threads = root.select("a.xst[href]").mapNotNull {
        val url = it.route(base, "forum.php", "mod" to "viewthread")
        val tid = url?.queryParameter("tid")?.toIntOrNull()?.takeIf { value -> value > 0 } ?: return@mapNotNull null
        Entry(it.text(), "", tid = tid)
    }.distinctBy(Entry::tid)
    val form = root.selectFirst("form[action*=op=delthread]")
    val removable = if (form?.input("ctid") == "$id") form.select("input[name=\"delthread[]\"]:not([disabled])")
        .mapNotNull { it.attr("value").toIntOrNull() }.toSet() else emptySet()
    val next = root.select(".pg a[href]").any {
        it.route(base, "forum.php", "mod" to "collection", "action" to "view", "ctid" to "$id", "page" to "${page + 1}") != null
    }
    return Album(id, title.text(), page, threads, edit, following, removable, next)
}

internal fun DiscuzApi.album(id: Int, page: Int = 1) = parseAlbum(base, page(albumPath(id, page)), id, page)

internal fun DiscuzApi.follow(original: Album): Album {
    val hash = accountHash()
    val before = album(original.id, original.page)
    check(before.title == original.title && before.following == original.following)
    val desired = !checkNotNull(before.following)
    val op = if (desired) "follow" else "unfo"
    val target = base.resolve("forum.php?mod=collection&action=follow&ctid=${before.id}&op=$op")!!
        .newBuilder().addQueryParameter("formhash", hash).build()
    page(target.toString(), mutation = true)
    return album(before.id, original.page).also { check(it.following == desired) }
}

internal fun DiscuzApi.remove(original: Album, row: Entry): Album {
    val hash = accountHash()
    val id = original.id
    val doc = page(albumPath(id, original.page))
    val before = parseAlbum(base, doc, id, original.page)
    check(before.title == original.title && row in before.threads && row.tid in before.removable)
    val form = checkNotNull(doc.selectFirst("#ct form[action*=op=delthread]"))
    form.requireForm(base, hash, "mod" to "collection", "action" to "edit", "op" to "delthread")
    page("forum.php?mod=collection&action=edit&op=delthread",
        mapOf("ctid" to "$id", "delthread[]" to "${row.tid}", "formhash" to hash))
    return album(id, original.page).also { updated ->
        check(row.tid !in updated.removable && updated.threads.none { it.tid == row.tid })
    }
}

internal fun DiscuzApi.editor(id: Int?): AlbumEditor {
    val hash = accountHash()
    val op = if (id == null) "add" else "edit"
    val doc = page("forum.php?mod=collection&action=edit&op=$op" + (id?.let { "&ctid=$it" } ?: ""))
    val form = checkNotNull(doc.selectFirst("#ct form[action*=action=edit]"))
    form.requireForm(base, hash, "mod" to "collection", "action" to "edit")
    check(form.input("op") == op && (id == null || form.input("ctid") == "$id") &&
        form.selectFirst("[name=collectionsubmit]") != null && !form.input("submitcollection").isNullOrBlank())
    val fields = listOf("title", "desc", "keyword").map { key ->
        form.select("input[name=$key]:not([disabled]),textarea[name=$key]:not([disabled])").single()
    }
    return AlbumEditor(id, fields[0].`val`(), fields[1].`val`(), fields[2].`val`(), hash,
        fields.map { it.attr("maxlength").toIntOrNull()?.takeIf { n -> n > 0 } ?: Int.MAX_VALUE })
}

private fun DiscuzApi.owned(title: String): Set<Int> {
    val doc = page(Directory.MyCollections.path)
    check(doc.selectFirst("#ct") != null && doc.selectFirst("#messagetext") == null)
    return doc.select("#ct a[href]").filter { it.text() == title }.mapNotNull {
        it.route(base, "forum.php", "mod" to "collection", "action" to "view")
            ?.queryParameter("ctid")?.toIntOrNull()?.takeIf { value -> value > 0 }
    }.toSet()
}

internal fun DiscuzApi.save(original: AlbumEditor, title: String, desc: String, keywords: String): Int {
    val id = original.id
    val previous = if (id == null) owned(title) else emptySet()
    val fresh = editor(id)
    check(fresh == original && title.isNotBlank())
    check(listOf(title, desc, keywords).zip(fresh.limits).all { (value, limit) ->
        value.length <= limit && encoding.newEncoder().canEncode(value)
    })
    val body = mutableMapOf("formhash" to fresh.hash, "title" to title, "desc" to desc, "keyword" to keywords,
        "op" to if (id == null) "add" else "edit", "submitcollection" to "1", "collectionsubmit" to "submit")
    if (id != null) body["ctid"] = "$id"
    page("forum.php?mod=collection&action=edit", body)
    if (id == null) return (owned(title) - previous).single()
    val saved = editor(id)
    check(saved.title == title && saved.description.replace("\r\n", "\n") == desc.replace("\r\n", "\n") && saved.keywords == keywords)
    return id
}

internal fun DiscuzApi.picker(tid: Int): AlbumPicker {
    require(tid > 0)
    val hash = accountHash(tid)
    val doc = page("forum.php?mod=collection&action=edit&op=addthread&tid=$tid")
    val form = checkNotNull(doc.selectFirst("#form_addcollectionthread"))
    form.requireForm(base, hash, "mod" to "collection", "action" to "edit", "op" to "addthread")
    check(form.input("tids[]") == "$tid" && !form.input("addthread").isNullOrBlank() &&
        form.selectFirst("[name=reason]:not([disabled])") != null)
    val choices = form.select("select[name=ctid]:not([disabled]) option[value]:not([disabled])").mapNotNull {
        val id = it.attr("value").toIntOrNull() ?: return@mapNotNull null
        if (id > 0 && it.parent()?.hasAttr("disabled") != true) id to it.text() else null
    }.toMap()
    return AlbumPicker(tid, choices, hash)
}

internal fun DiscuzApi.addToAlbum(original: AlbumPicker, id: Int, reason: String) {
    val tid = original.tid
    check(id in original.choices && encoding.newEncoder().canEncode(reason) && original == picker(tid))
    page("forum.php?mod=collection&action=edit&op=addthread", mapOf("tids[]" to "$tid", "addthread" to "1",
        "formhash" to original.hash, "reason" to reason, "ctid" to "$id"))
    check(album(id).threads.any { it.tid == tid } || id !in picker(tid).choices)
}
