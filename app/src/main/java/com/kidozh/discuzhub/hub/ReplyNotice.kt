package com.kidozh.discuzhub.hub

import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import java.io.IOException

/** Resolve the forum-issued recipient token in the same account, before a single reply POST. */
class ReplyNotice : Interceptor {
    data class Owner(val pid: Int)

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val form = request.body as? FormBody
        val url = request.url
        if (form == null || url.queryParameter("module") != "sendreply" ||
            !url.encodedPath.endsWith("/api/mobile/index.php")) return chain.proceed(request)
        fun field(name: String) = (0 until form.size).firstOrNull { form.name(it) == name }?.let(form::value)
        val quote = field("reppid")?.toIntOrNull()?.takeIf { it > 0 }
        val pid = quote ?: request.tag(Owner::class.java)?.pid ?: return chain.proceed(request)
        val selector = if (quote == null) "reppost" else "repquote"
        val token = field("formhash").orEmpty()
        val fid = url.queryParameter("fid")?.toIntOrNull() ?: throw IOException("Missing forum")
        val tid = url.queryParameter("tid")?.toIntOrNull() ?: throw IOException("Missing thread")
        if (token.isBlank() || tid <= 0 || fid <= 0) throw IOException("Missing reply context")
        val page = url.resolve("../../forum.php?mod=post&action=reply&fid=$fid&tid=$tid&$selector=$pid&infloat=yes&inajax=1")!!
        val copy = chain.proceed(Request.Builder().url(page).build()).use { response ->
            if (response.request.url != page) throw IOException("Reply form redirected")
            when (response.code) {
                404, 405, 501 -> null
                200 -> recipient(page, response.body!!.string(), token, pid)
                else -> if (quote == null) null else throw IOException("HTTP ${response.code}")
            }
        }
        val body = FormBody.Builder()
        for (i in 0 until form.size) body.addEncoded(form.encodedName(i), form.encodedValue(i))
        if (!copy.isNullOrBlank()) body.add("noticeauthor", copy)
        return chain.proceed(request.newBuilder().post(body.build())
            .url(if (quote == null) url else url.newBuilder().setQueryParameter("repquote", pid.toString()).build()).build())
    }

    companion object {
        fun recipient(page: HttpUrl, raw: String, hash: String, pid: Int): String? {
            val markup = raw.substringAfter("<![CDATA[").substringBefore("]]>")
            val doc = Jsoup.parse(markup, page.toString())
            val form = doc.selectFirst("form#postform")
            if (form == null) {
                if (page.queryParameter("repquote") != null && doc.selectFirst("#messagetext") != null)
                    throw IOException("Quote denied")
                return null
            }
            val action = form.absUrl("action").toHttpUrlOrNull()
            fun input(name: String) = form.selectFirst("input[name=$name]")?.attr("value")
            if (!form.attr("method").equals("post", true) || action == null ||
                action.querySize != action.queryParameterNames.size || action.scheme != page.scheme ||
                action.host != page.host || action.port != page.port ||
                action.encodedPath != page.encodedPath || action.queryParameter("replysubmit") != "yes" ||
                listOf("mod", "action", "fid", "tid").any { action.queryParameter(it) != page.queryParameter(it) } ||
                input("formhash") != hash || input("reppid") != pid.toString()) throw IOException("Reply form changed")
            return input("noticeauthor")
        }
    }
}
