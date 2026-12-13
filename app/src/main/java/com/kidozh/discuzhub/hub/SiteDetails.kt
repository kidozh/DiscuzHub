package com.kidozh.discuzhub.hub

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kidozh.discuzhub.database.DiscuzDatabase
import okhttp3.Request
import org.json.JSONObject
import java.security.SecureRandom

/** Allow-list public fields, since some check responses contain session data. */
internal data class ForumInfo(val name: String, val software: String, val api: Int?, val plugin: String,
    val charset: String, val posts: Long?, val topics: Long?, val boards: Long?, val members: Long?)

internal fun DiscuzApi.forumInfo(): ForumInfo {
    val data = try {
        request("check", version = 5)
    } catch (_: MissingModule) { request("check") }
    fun count(key: String) = data.text(key).toLongOrNull()?.takeIf { it >= 0 }
    val version = data.text("version").toIntOrNull()?.takeIf { it > 0 }
    val name = data.text("sitename")
    val software = data.text("truediscuzversion").ifBlank { data.text("discuzversion") }
    check(version != null || name.isNotBlank() || software.isNotBlank())
    return ForumInfo(name, software, version, data.text("pluginversion"), data.text("charset"),
        count("totalposts"), count("totalthreads"), count("totalforums"), count("totalmembers"))
}

internal fun DiscuzApi.testCookie(): Boolean {
    val id = SecureRandom().nextInt(Int.MAX_VALUE).toString()
    val url = base.resolve("api/mobile/index.php?version=4&module=checkcookie&siteid=$id")!!
    http.newCall(Request.Builder().url(url).build()).execute().use {
        check(it.isSuccessful)
        val raw = checkNotNull(it.body).string().trim().trimStart('\uFEFF')
        if (raw != "[]") check(JSONObject(raw).optJSONObject("Message")?.text("messageval").isNullOrBlank())
    }
    return request("check").text("testcookie") == id
}

@Composable
internal fun SiteDetails(session: Session, back: () -> Unit) {
    val actions = rememberActions()
    val site = session.site
    var info by remember { mutableStateOf<ForumInfo?>(null) }
    var cookie by remember { mutableStateOf<Boolean?>(null) }
    fun refresh() = actions.run(work = {
        val current = session.api.forumInfo()
        current.api?.let { version ->
            DiscuzDatabase.getInstance(session.activity).forumInformationDao
                .updateApiVersion(site.id, site.base_url, version)
        }
        current
    }) { info = it }
    LaunchedEffect(site.id) { refresh() }
    Column {
        PageTop(session, "forum.php", back)
        PageStatus(actions)
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(info?.name?.ifBlank { site.site_name } ?: site.site_name, style = MaterialTheme.typography.titleLarge)
                Text(site.base_url, style = MaterialTheme.typography.bodySmall)
            }
            item {
                info?.let { data ->
                    val rows = listOf(
                        "Discuz!" to data.software, "API" to data.api,
                        words("移动插件", "Mobile plugin") to data.plugin, words("字符集", "Charset") to data.charset,
                        words("版块", "Forums") to data.boards, words("主题", "Threads") to data.topics,
                        words("帖子", "Posts") to data.posts, words("会员", "Members") to data.members
                    )
                    rows.forEach { (name, value) ->
                        if (value != null && value.toString().isNotBlank()) {
                            ListItem(headlineContent = { Text(name) }, trailingContent = { Text(value.toString()) })
                        }
                    }
                }
                OutlinedButton({ refresh() }, enabled = !actions.busy) { Text(words("刷新站点信息", "Refresh site info")) }
            }
            item {
                HorizontalDivider()
                Text(words("检查会让论坛写入临时测试 Cookie，再核对是否能正确读取。", "This asks the forum to set a temporary test cookie and checks whether it can be read back."),
                    Modifier.padding(vertical = 12.dp))
                OutlinedButton({
                    cookie = null
                    actions.run(work = session.api::testCookie) { cookie = it }
                }, enabled = !actions.busy) { Text(words("检查 Cookie", "Check cookies")) }
                cookie?.let {
                    Text(if (it) words("验证通过", "Cookie verified") else words("未读到匹配的测试 Cookie", "Test cookie did not match"))
                }
            }
        }
    }
}
