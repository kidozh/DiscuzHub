package com.kidozh.discuzhub.hub

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Element

internal enum class Shelf(val zh: String, val en: String, val section: String, val options: String, val selector: String) {
    Drafts("网页草稿", "Forum drafts", "thread", "type=thread&filter=save", ".tl tr th > a[href]"),
    Threads("发起的主题", "Threads", "thread", "type=thread&from=space", ".tl tr th > a[href]"),
    Replies("回复", "Replies", "thread", "type=reply&from=space", ".tl tr th > a[href], .tl tr td[colspan] > a[href]"),
    Hosted("发起的活动", "Hosted", "activity", "type=orig", "table.acl tr h4 a[href]"),
    Joined("报名的活动", "Joined", "activity", "type=apply", "table.acl tr h4 a[href]"),
    Polls("发起的投票", "My polls", "poll", "filter=publish", ".el.pll h4 > a[href]"),
    Votes("参与的投票", "Voted", "poll", "filter=join", Polls.selector),
    Debates("发起的辩论", "My debates", "debate", "type=orig", ".ds > h3 > a[href], .tl tr th > a[href]"),
    Arguments("参与的辩论", "Participated", "debate", "type=reply", Debates.selector),
    Rewards("全部悬赏", "Rewards", "reward", "flag=0", ".rwdl h4 > a[href]"),
    Open("未解决", "Open", "reward", "flag=1", Rewards.selector),
    Resolved("已解决", "Resolved", "reward", "flag=-1", Rewards.selector),
    Sold("卖出的商品", "Sold", "trade", "type=sell", "#list_trade_selles a[href*=orderid]"),
    Bought("买入的商品", "Bought", "trade", "type=buy", Sold.selector);

    fun path(uid: Int, page: Int): String {
        val view = if (section == "trade") "tradelog" else "me"
        return "home.php?mod=space&do=$section&uid=$uid&view=$view&$options&page=$page"
    }
}

internal fun Element.threadTarget(base: HttpUrl): Pair<Int, Int>? {
    val link = absUrl("href").toHttpUrlOrNull() ?: return null
    if (link.querySize != link.queryParameterNames.size) return null
    val file = link.pathSegments.last()
    if (link.newBuilder().query(null).fragment(null).build() != base.resolve(file)) return null
    val tid = when {
        file == "forum.php" && link.queryParameter("mod") == "viewthread" -> link.queryParameter("tid")
        file == "forum.php" && link.queryParameter("mod") == "redirect" && link.queryParameter("goto") == "findpost" ->
            link.queryParameter("ptid") ?: link.queryParameter("tid")
        else -> Regex("""thread-(\d+)-\d+-\d+\.html""").matchEntire(file)?.groupValues?.get(1)
    }?.toIntOrNull()?.takeIf { it > 0 } ?: return null
    val pid = (link.queryParameter("pid") ?: link.fragment?.removePrefix("pid"))?.toIntOrNull()?.takeIf { it > 0 } ?: 0
    return tid to pid
}

internal data class SpacePage(val items: List<Entry>, val more: Boolean)

internal fun DiscuzApi.shelf(kind: Shelf, member: Int, number: Int): SpacePage {
    require(number > 0 && member > 0)
    if (kind != Shelf.Threads && kind != Shelf.Replies) {
        require(uid == member)
        accountHash()
    }
    val doc = page(kind.path(member, number))
    doc.checkChallenge()
    val content = checkNotNull(doc.selectFirst("#ct .mn"))
    val headings = mutableMapOf<Int, String>()
    val items = content.select(kind.selector).mapNotNull { anchor ->
        val title = anchor.text().trim().ifBlank { return@mapNotNull null }
        val row = anchor.closest("tr")
        if (kind.section == "trade") {
            val order = anchor.route(base, "forum.php", "mod" to "trade")?.queryParameter("orderid")
                ?.takeIf { it.matches(Regex("[a-zA-Z0-9_-]+")) } ?: return@mapNotNull null
            return@mapNotNull Entry(title, row?.children()?.drop(2)?.take(3)?.joinToString(" · ") { it.text() }.orEmpty(),
                link = "forum.php?mod=trade&orderid=$order")
        }
        val (tid, pid) = anchor.threadTarget(base) ?: return@mapNotNull null
        val board = row?.selectFirst("a[href*=forumdisplay]")
        val fid = board?.route(base, "forum.php", "mod" to "forumdisplay")?.queryParameter("fid")?.toIntOrNull() ?: 0
        if (kind == Shelf.Drafts && fid <= 0) return@mapNotNull null
        if (kind == Shelf.Replies && pid == 0) headings[tid] = title
        val detail = when (kind.section) {
            "activity" -> listOfNotNull(anchor.closest("table")?.selectFirst("caption h3")?.ownText(),
                row?.selectFirst(".addr")?.text()).joinToString(" · ")
            "reward" -> anchor.closest(".rwdl")?.selectFirst(".uslvd")?.text()
            "poll" -> anchor.parent()?.parent()?.parent()?.selectFirst(".joins")?.text()
            "debate" -> anchor.closest(".ds")?.select(".si_1 strong,.si_2 strong")?.joinToString(" / ") { it.text() }
            else -> board?.text()
        }
        Entry(title, detail.orEmpty(), tid = tid, fid = fid, pid = pid)
    }.distinctBy { it.link ?: "${it.tid}:${it.pid}" }
    val replies = items.filter { it.pid > 0 }.mapTo(mutableSetOf()) { it.tid }
    val rows = if (kind != Shelf.Replies) items else items.mapNotNull {
        when {
            it.pid > 0 && it.tid in headings -> it.copy(title = headings.getValue(it.tid), subtitle = it.title)
            it.pid == 0 && it.tid in replies -> null
            else -> it
        }
    }
    return SpacePage(rows, rows.isNotEmpty() && doc.selectFirst(".pg .nxt") != null)
}
