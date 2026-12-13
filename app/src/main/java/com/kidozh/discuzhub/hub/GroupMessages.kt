package com.kidozh.discuzhub.hub

import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException

internal data class GroupMessage(val id: Int, val authorId: Int, val author: String, val text: String, val date: String)
internal data class Conversation(val id: Int, val messages: List<GroupMessage>, val previous: Int, val hash: String)
internal data class Roster(val id: Int, val members: Map<Int, String>, val removable: Set<Int>, val canAdd: Boolean)

internal fun DiscuzApi.friends(): Map<Int, String> {
    require(uid != null)
    val names = linkedMapOf<Int, String>()
    for (number in 1..10) {
        val data = request("friend", mapOf("page" to "$number"))
        check(data.has("list"))
        val count = names.size
        for (row in data.rows("list")) {
            val id = row.optInt("uid")
            val name = row.text("username")
            if (id > 0 && id != uid && name.isNotBlank()) names[id] = name
        }
        if (names.size == count || names.size >= data.optInt("count", 100)) break
    }
    return names
}

internal fun chatPath(id: Int) = "home.php?mod=space&do=pm&subop=view&plid=$id&type=1"

internal fun DiscuzApi.chat(id: Int, page: Int = 0): Conversation {
    require(id > 0 && uid != null && page >= 0)
    val result = request("mypm", mapOf("subop" to "view", "plid" to "$id", "type" to "1", "page" to "$page"))
    check(result.has("list"))
    val messages = result.rows("list").map {
        check(it.getInt("plid") == id)
        GroupMessage(it.optInt("pmid"), it.optInt("msgfromid"), it.text("msgfrom"),
            it.text("message"), it.text("vdateline"))
    }.sortedBy { it.id }
    val previous = if (messages.isEmpty()) 0 else (result.optInt("page", 1) - 1).coerceAtLeast(0)
    return Conversation(id, messages, previous, result.text("formhash"))
}

internal fun DiscuzApi.roster(id: Int): Roster {
    require(id > 0 && uid != null)
    val doc = page(chatPath(id) + "&chatpmmember=1")
    val members = linkedMapOf<Int, String>()
    val removable = mutableSetOf<Int>()
    val founders = mutableSetOf<Int>()
    for (row in doc.select("ul.buddy.cl > li")) {
        val link = row.selectFirst("h4 a[href]") ?: continue
        val member = link.route(base, "home.php", "mod" to "space")?.queryParameter("uid")?.toIntOrNull() ?: continue
        if (member <= 0 || link.text().isBlank()) continue
        members[member] = link.text()
        if (row.selectFirst("em.gm") != null) founders.add(member)
        if (member != uid && row.select("a[href]").any {
            it.route(base, "home.php", "mod" to "spacecp", "ac" to "pm", "op" to "kickmember",
                "plid" to "$id", "memberuid" to "$member") != null
        }) removable.add(member)
    }
    check(uid in members)
    val owns = founders.singleOrNull() == uid
    val canAdd = owns && doc.select("a#a_appendmember").any {
        it.route(base, "home.php", "mod" to "spacecp", "ac" to "pm", "op" to "appendmember", "plid" to "$id") != null
    }
    return Roster(id, members, if (owns) removable else emptySet(), canAdd)
}

internal fun DiscuzApi.updateMembers(original: Roster, add: String? = null, remove: Int? = null): Roster {
    require((add == null) != (remove == null))
    val id = original.id
    val hash = accountHash()
    val current = roster(id)
    val route = "home.php?mod=spacecp&ac=pm&plid=$id"
    fun Roster.contains(name: String) = members.values.any { it.equals(name, ignoreCase = true) }
    if (remove != null) {
        check(remove in original.removable && remove in current.removable && current.members[remove] == original.members[remove])
        page("$route&op=kickmember&memberuid=$remove", mapOf("formhash" to hash, "pmkickmembersubmit" to "yes"))
        return roster(id).also { check(remove !in it.members) }
    }
    val name = checkNotNull(add).trim()
    check(current.canAdd && original.canAdd && name.isNotEmpty() && ',' !in name && encoding.newEncoder().canEncode(name))
    if (current.contains(name)) return current
    page("$route&op=appendmember", mapOf("formhash" to hash, "pmappendmembersubmit" to "yes", "memberusername" to name))
    return roster(id).also { check(it.contains(name)) }
}

/** A partial delivery may still create a conversation. Never repeat a send automatically. */
internal fun DiscuzApi.sendGroup(message: String, chat: Conversation? = null,
    title: String = "", recipients: Set<String> = emptySet()): Boolean {
    require(message.isNotBlank() && message == message.trim() && uid != null)
    val names = recipients.map { it.trim() }.distinctBy(String::lowercase)
    require((names + listOf(title, message)).all { encoding.newEncoder().canEncode(it) })
    requirePermission("allowsendpm")
    val hash = accountHash()
    val form = FormBody.Builder(encoding).add("formhash", hash).add("message", message)
    val url = base.resolve("api/mobile/index.php?version=4&module=sendpm&pmsubmit=yes&daterange=0")!!.newBuilder()
    if (chat != null) {
        check(chat.hash == hash && chat.id > 0)
        val target = chat.messages.last { it.id > 0 }.id
        form.add("plid", "${chat.id}").add("pmid", "$target")
        url.addQueryParameter("ac", "pm").addQueryParameter("op", "send")
    } else {
        require(names.size >= 2 && names.none { it.isBlank() || ',' in it } && title.isNotBlank())
        val known = friends().values.toSet()
        check(known.containsAll(names))
        form.add("subject", title.trim()).add("type", "1")
        names.forEach { form.add("users[]", it) }
    }
    val request = Request.Builder().url(url.build()).post(form.build()).build()
    return http.newCall(request).execute().use {
        if (!it.isSuccessful) throw IOException("Send failed")
        when (JSONObject(it.body!!.string()).getJSONObject("Message").getString("messageval").substringBefore("//")) {
            "do_success" -> true
            "message_send_result" -> false
            else -> throw IOException("Send not confirmed")
        }
    }
}
