package com.kidozh.discuzhub.hub

import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import java.nio.charset.Charset

internal fun DiscuzApi.accountHash(tid: Int? = null): String {
    val account = uid?.takeIf { it > 0 } ?: throw ExpiredSession()
    val data = if (tid == null) request("profile", mapOf("uid" to "$account"))
        else request("viewthread", mapOf("tid" to "$tid"), 5).also {
            check(it.getJSONObject("thread").getInt("tid") == tid)
        }
    return data.text("formhash").takeIf(String::isNotBlank) ?: throw ExpiredSession()
}

internal fun Element.input(key: String): String? =
    select("input[name=\"$key\"]:not([disabled])").singleOrNull()?.attr("value")

internal fun Element.checkChallenge() {
    if (selectFirst("input[name=seccodeverify],input[name=secanswer],input[name=seccodehash],input[name=secqaahash],iframe[src*=captcha]") != null)
        throw IOException("Confirmation required on website")
}

/** Validate the origin, installation directory and unique query keys, including links resolved via <base>. */
internal fun Element.route(base: HttpUrl, file: String, vararg required: Pair<String, String>): HttpUrl? {
    val url = absUrl(if (tagName() == "form") "action" else "href").toHttpUrlOrNull() ?: return null
    if (url.newBuilder().query(null).fragment(null).build() != base.resolve(file) ||
        url.querySize != url.queryParameterNames.size ||
        required.any { url.queryParameter(it.first) != it.second }) return null
    return url
}

internal fun Element.requireForm(base: HttpUrl, hash: String, vararg fields: Pair<String, String>): HttpUrl {
    checkChallenge()
    check(attr("method").equals("post", true) && input("formhash") == hash && hash.isNotBlank())
    return checkNotNull(route(base, "forum.php", *fields))
}

internal val DiscuzApi.encoding: Charset
    get() = runCatching { Charset.forName(site.charset) }.getOrDefault(Charsets.UTF_8)

internal fun DiscuzApi.page(path: String, body: Map<String, String>? = null, mutation: Boolean = false): Document {
    val address = base.resolve(path) ?: throw IOException("Unknown route")
    val file = address.pathSegments.last()
    require(file in setOf("forum.php", "home.php", "search.php", "portal.php", "group.php") &&
        address.newBuilder().query(null).fragment(null).build() == base.resolve(file))
    val url = address.newBuilder().setQueryParameter("mobile", "no").build()
    val builder = Request.Builder().url(url)
    if (body != null) {
        val form = FormBody.Builder(encoding)
        for ((key, value) in body) form.add(key, value)
        builder.post(form.build())
    }
    return http.newCall(builder.build()).execute().use { response ->
        // Never forward credentials or replay a change after a redirect. Re-read a known page for confirmation.
        if ((mutation || body != null) && response.code in listOf(301, 302, 303))
            return@use Document(url.toString())
        if (!response.isSuccessful || response.request.url != url) throw IOException("HTTP ${response.code}")
        val data = response.body ?: throw IOException("Empty response")
        val charset = data.contentType()?.charset() ?: encoding
        Jsoup.parse(data.byteStream(), charset.name(), url.toString())
    }
}
