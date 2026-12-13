package com.kidozh.discuzhub.hub

import okhttp3.HttpUrl
import org.jsoup.nodes.Document

internal enum class TaskAction(val parameter: String) { Apply("apply"), Claim("draw") }

internal data class ForumTask(
    val id: Int, val title: String, val description: String, val progress: Double?,
    val rules: List<String>, val status: String, val action: TaskAction?
)

internal fun taskPath(id: Int) = "home.php?mod=task&do=view&id=$id"

internal fun parseTask(base: HttpUrl, doc: Document, id: Int): ForumTask {
    require(id > 0 && doc.selectFirst("#messagetext") == null)
    val header = checkNotNull(doc.selectFirst("#ct .mn h1.xs2"))
    val table = checkNotNull(header.closest("table"))
    table.checkChallenge()
    val progress = table.selectFirst("#csc_$id")?.text()?.trim()?.removeSuffix("%")
        ?.toDoubleOrNull()?.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0)
    val links = table.select("a.taskbtn[href]:not(.taskda)").mapNotNull { link ->
        link.route(base, "home.php", "mod" to "task", "id" to "$id")?.queryParameter("do")
    }
    val action = when {
        "draw" in links && progress != null && progress >= 100 -> TaskAction.Claim
        "apply" in links -> TaskAction.Apply
        else -> null
    }
    return ForumTask(id, header.text(), header.parent()?.children()?.filter { it.tagName() == "div" }
        ?.joinToString("\n") { it.text() }.orEmpty(), progress,
        table.select("th.bbda").mapNotNull { th -> th.nextElementSibling()?.let { th.text() + "  " + it.text() } },
        doc.select("#ct .mn > .bm > p.xg2, p.xg2.mbn").joinToString("\n") { it.text() }, action)
}

internal fun DiscuzApi.task(id: Int) = parseTask(base, page(taskPath(id)), id)

internal fun DiscuzApi.changeTask(original: ForumTask): ForumTask {
    val hash = accountHash()
    val id = original.id
    val operation = checkNotNull(original.action)
    val source = page(taskPath(id))
    val current = parseTask(base, source, id)
    check(current.action == operation && current.title == original.title && current.rules == original.rules)
    val button = source.select("#ct .mn table a.taskbtn[href]:not(.taskda)").mapNotNull {
        it.route(base, "home.php", "mod" to "task", "do" to operation.parameter, "id" to "$id")
    }.single()
    check(button.queryParameter("formhash")?.let { it == hash } != false)
    val target = base.resolve("home.php")!!.newBuilder().addQueryParameter("mod", "task")
        .addQueryParameter("do", operation.parameter).addQueryParameter("id", "$id")
        .addQueryParameter("formhash", hash).build()
    page(target.toString(), mutation = true)
    val after = task(id)
    if (operation == TaskAction.Apply && after.action != TaskAction.Apply && after.progress != null) return after
    check(after.action == null && page(Directory.Done.path).select("#ct h3 a[href]").any {
        it.route(base, "home.php", "mod" to "task", "do" to "view", "id" to "$id") != null
    })
    return after
}
