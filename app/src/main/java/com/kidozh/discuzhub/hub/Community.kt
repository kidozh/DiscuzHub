package com.kidozh.discuzhub.hub

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.jsoup.Jsoup
import java.nio.charset.Charset

enum class Directory(val zh: String, val en: String, val path: String) {
    Tasks("可申请", "Available", "home.php?mod=task&item=new"),
    Doing("进行中", "Active", "home.php?mod=task&item=doing"),
    Done("已完成", "Completed", "home.php?mod=task&item=done"),
    Failed("失败", "Failed", "home.php?mod=task&item=failed"),
    Collections("全部专辑", "All collections", "forum.php?mod=collection&op=all"),
    MyCollections("我的专辑", "My collections", "forum.php?mod=collection&op=my"),
    Portal("门户", "Portal", "portal.php?mod=index"),
    Following("关注动态", "Following", "home.php?mod=follow&do=feed"),
    Activities("我的活动", "My activities", "home.php?mod=space&do=activity&view=me");
}

fun DiscuzApi.directory(section: Directory, page: Int): List<Entry> {
    val url = base.resolve(section.path)!!.newBuilder().addQueryParameter("page", "$page")
        .addQueryParameter("mobile", "no").build()
    return http.newCall(Request.Builder().url(url).build()).execute().use {
        check(it.isSuccessful)
        val encoding = it.body!!.contentType()?.charset() ?: runCatching { Charset.forName(site.charset) }.getOrDefault(Charsets.UTF_8)
        val html = it.body!!.byteStream().bufferedReader(encoding).readText()
        parseDirectory(url, html, section)
    }
}

fun parseDirectory(url: HttpUrl, html: String, section: Directory): List<Entry> {
    val doc = Jsoup.parse(html, url.toString())
    val query = when (section) {
        Directory.Collections, Directory.MyCollections -> ".clct_list dt a[href]"
        Directory.Following -> "#followlist a[href]"
        Directory.Activities -> ".mn table.acl tr h4 a[href]"
        Directory.Portal -> "a[href]"
        else -> "h3 a[href]"
    }
    val results = linkedMapOf<String, Entry>()
    for (anchor in doc.select(query)) {
        val link = anchor.absUrl("href").toHttpUrlOrNull() ?: continue
        val title = anchor.text().trim().ifBlank { anchor.attr("title").trim() }
        if (title.isEmpty()) continue
        fun id(key: String) = link.queryParameter(key)?.toIntOrNull()?.takeIf { it > 0 }
        fun matches(file: String, module: String) = link.newBuilder().query(null).fragment(null).build() ==
            url.resolve(file) && link.queryParameter("mod") == module
        val entry = when (section) {
            Directory.Collections, Directory.MyCollections -> {
                val cid = id("ctid") ?: continue
                if (!matches("forum.php", "collection") || link.queryParameter("action") != "view") continue
                Entry(title, anchor.closest("dl")?.selectFirst("dd p")?.text().orEmpty(),
                    link = "forum.php?mod=collection&action=view&ctid=$cid")
            }
            Directory.Following, Directory.Activities -> {
                if (!matches("forum.php", "viewthread")) continue
                Entry(title, "", tid = id("tid") ?: continue)
            }
            Directory.Portal -> {
                val aid = id("aid") ?: continue
                if (!matches("portal.php", "view")) continue
                Entry(title, "", link = "portal.php?mod=view&aid=$aid")
            }
            else -> {
                val task = id("id") ?: continue
                if (!matches("home.php", "task") || link.queryParameter("do") != "view") continue
                val info = anchor.closest("tr")?.select(".pbg, td.xi1, .xg1")?.text().orEmpty()
                Entry(title, info, link = "home.php?mod=task&do=view&id=$task")
            }
        }
        results[entry.link ?: entry.tid.toString()] = entry
    }
    return results.values.toList()
}
