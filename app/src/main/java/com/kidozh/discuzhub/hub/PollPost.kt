package com.kidozh.discuzhub.hub

import android.content.ContentResolver
import android.net.Uri
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okio.BufferedSink
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.nodes.Element

internal data class PollRules(val max: Int, val key: String? = null, val bytes: Long? = null,
                              val extensions: Set<String> = emptySet()) {
    fun imageAllowed(ext: String, length: Long) = key != null && length > 0 &&
        (bytes == null || length <= bytes) && (extensions.isEmpty() || ext in extensions)
}

internal data class PollChoice(val label: String, val image: String = "")
internal data class PollPost(val choices: List<PollChoice>, val votes: Int, val days: Int,
                             val hidden: Boolean, val publicNames: Boolean) {
    fun valid(rules: PollRules) = choices.size in 2..rules.max &&
        choices.all { it.label.isNotBlank() && it.label.length <= 80 && '\n' !in it.label && '\r' !in it.label &&
            (it.image.isEmpty() || (rules.key != null && it.image.startsWith("content://"))) } &&
        choices.map { it.label.trim() }.distinct().size == choices.size &&
        votes in 1..choices.size && days in 0..3650

    fun fields() = buildMap {
        put("special", "1")
        put("tpolloption", "2")
        put("polloptions", choices.joinToString("\n") { it.label.trim() })
        put("maxchoices", votes.toString())
        put("expiration", days.toString())
        put("overt", if (publicNames) "1" else "0")
        if (hidden) put("visibilitypoll", "1")
    }

    fun encode() = JSONObject().put("choices", JSONArray().apply {
        choices.forEach { put(JSONObject().put("text", it.label).put("image", it.image)) }
    }).put("votes", votes).put("days", days).put("hidden", hidden).put("public", publicNames).toString()

    companion object {
        fun decode(text: String): PollPost {
            val data = JSONObject(text)
            return PollPost(data.rows("choices").map { PollChoice(it.getString("text"), it.optString("image")) },
                data.getInt("votes"), data.getInt("days"), data.getBoolean("hidden"), data.getBoolean("public"))
        }
    }
}

internal fun parsePollRules(form: Element, fid: Int, uid: Int): PollRules {
    val script = form.select("script").joinToString("\n") { it.data() }
    val max = Regex("""\bvar\s+maxoptions\s*=\s*parseInt\(\s*['"]?(\d+)['"]?\s*\)""")
        .find(script)?.groupValues?.get(1)?.toIntOrNull() ?: error("No poll settings")
    require(max >= 2)
    val path = Regex.escape("misc.php?mod=swfupload&action=swfupload&operation=poll&fid=$fid")
    val match = Regex("""upload_url\s*:\s*SITEURL\s*\+\s*['"]$path['"]\s*,\s*post_params\s*:\s*\{\s*['"]uid['"]\s*:\s*['"]$uid['"]\s*,\s*['"]hash['"]\s*:\s*['"]([a-fA-F0-9]{32})['"]\s*\}([^}]+)""")
        .find(script)?.groupValues ?: return PollRules(max)
    val size = Regex("""file_size_limit\s*:\s*['"](\d+)['"]""").find(match[2])?.groupValues?.get(1)
        ?.toLongOrNull()?.takeIf { it > 0 }?.times(1024L)
    val types = Regex("""file_types\s*:\s*['"]([^'"]+)['"]""").find(match[2])?.groupValues?.get(1).orEmpty()
    return PollRules(max, match[1], size, Regex("""\*\.(\w+)""").findAll(types).map { it.groupValues[1].lowercase() }.toSet())
}

internal fun DiscuzApi.pollRules(fid: Int): Pair<PollRules, String> {
    require(fid > 0 && uid != null && uid > 0)
    val hash = request("newthread", mapOf("fid" to "$fid", "special" to "1")).getString("formhash")
    val form = checkNotNull(page("forum.php?mod=post&action=newthread&fid=$fid&special=1").selectFirst("form#postform"))
    check(hash.isNotBlank() && form.input("formhash") == hash)
    return parsePollRules(form, fid, uid) to hash
}

internal fun DiscuzApi.applyPoll(resolver: ContentResolver, request: Request, fid: Int, post: PollPost): Request {
    val (rules, hash) = pollRules(fid)
    require(post.valid(rules))
    val prior = request.body as FormBody
    val form = FormBody.Builder(encoding)
    repeat(prior.size) { form.addEncoded(prior.encodedName(it), prior.encodedValue(it)) }
    check((0 until prior.size).single { prior.name(it) == "formhash" }.let { prior.value(it) } == hash)
    post.fields().forEach { (name, value) ->
        require(encoding.newEncoder().canEncode(value))
        form.add(name, value)
    }
    val images = post.choices.mapIndexedNotNull { index, option ->
        if (option.image.isEmpty()) return@mapIndexedNotNull null
        val uri = Uri.parse(option.image)
        val mime = requireNotNull(resolver.getType(uri))
        val ext = when (mime) {
            "image/jpeg" -> if ("jpeg" in rules.extensions && "jpg" !in rules.extensions) "jpeg" else "jpg"
            "image/png" -> "png"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            else -> error("Unsupported image")
        }
        val length = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1
        check(rules.imageAllowed(ext, length))
        val file = object : RequestBody() {
            override fun contentLength() = length
            override fun contentType() = mime.toMediaType()
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) {
                requireNotNull(resolver.openInputStream(uri)).source().use { sink.writeAll(it) }
            }
        }
        val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("uid", uid.toString()).addFormDataPart("hash", requireNotNull(rules.key))
            .addFormDataPart("Filedata", "option-$index.$ext", file).build()
        index to multipart
    }
    val url = requireNotNull(base.resolve("misc.php?mod=swfupload&action=swfupload&operation=poll&fid=$fid"))
    for ((index, body) in images) {
        http.newCall(Request.Builder().url(url).post(body).build()).execute().use {
            check(it.isSuccessful)
            val result = JSONObject(requireNotNull(it.body).string())
            val aid = result.getInt("aid")
            check(result.getInt("errorcode") == 0 && aid > 0)
            form.add("pollimage[$index]", aid.toString())
        }
    }
    return request.newBuilder().post(form.build()).build()
}
