package com.kidozh.discuzhub.hub

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kidozh.discuzhub.activities.*
import com.kidozh.discuzhub.works.ForumMonitor

@Composable
private fun Tool(title: String, action: () -> Unit) {
    ListItem(headlineContent = { Text(title) }, trailingContent = { Text("›") }, modifier = Modifier.clickable(onClick = action))
}

@Composable
private fun Heading(title: String) {
    Text(title, Modifier.padding(16.dp, 12.dp), color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleSmall)
}

@Composable
fun Tools(session: Session) {
    val site = session.site
    val user = session.user
    var downloads by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (downloads) {
        Downloads(session) { downloads = false }
        return
    }
    var details by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (details) {
        SiteDetails(session) { details = false }
        return
    }
    var directory by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Directory?>(null) }
    directory?.let {
        DirectoryView(session, it) { item -> directory = item }
        return
    }
    val filters = ReadingFilters(session.activity, site.id, user?.id ?: 0)
    LazyColumn {
        item {
            Heading(words("账号与阅读", "Account and reading"))
            if (user == null) Tool(words("登录", "Sign in")) { session.start(LoginActivity::class.java) }
            else {
                Tool(user.username) { session.start(UserProfileActivity::class.java) { putExtra("UID", user.uid) } }
                Tool(words("积分记录", "Credits")) { session.web("home.php?mod=spacecp&ac=credit") }
                Tool(words("我的回复", "My replies")) { session.openShelf(Shelf.Replies) }
                Tool(words("关注动态", "Following")) { directory = Directory.Following }
                Tool(words("我的参与", "Activities, polls and trades")) { session.openShelf(Shelf.Hosted) }
                Tool(words("网页草稿", "Forum drafts")) { session.openShelf(Shelf.Drafts) }
                Tool(words("我的群组", "My groups")) { session.web("group.php?mod=my&view=join") }
                Tool(words("好友与关注", "Friends and follows")) { session.web("home.php?mod=space&do=friend") }
            }
            Tool(words("浏览历史", "History")) { session.start(ViewHistoryActivity::class.java) }
            Tool(words("附件下载", "Downloads")) { downloads = true }
            Tool(words("本机草稿", "Local drafts")) { session.start(ThreadDraftActivity::class.java) }
            Tool(words("全站屏蔽词", "Filter thread titles")) { filters.edit(session.activity, 0) {} }
            Tool(words("恢复静音主题", "Unmute threads")) { filters.resetMuted(session.activity) }
            HorizontalDivider()
            Heading(words("社区", "Community"))
            Tool(words("门户文章", "Portal")) { directory = Directory.Portal }
            Tool(words("群组", "Groups")) { session.web("group.php") }
            Tool(words("任务与奖励", "Tasks and rewards")) { directory = Directory.Tasks }
            Tool(words("淘帖专辑", "Collections")) { directory = Directory.Collections }
            Tool(words("排行榜", "Rankings")) { session.web("misc.php?mod=ranklist") }
            Tool(words("站点信息与 Cookie 检查", "Site info and cookie check")) { details = true }
            Tool(words("站点原页", "Website")) { session.web("forum.php") }
            HorizontalDivider()
            Heading(words("本机提醒", "Local notifications"))
            MonitorSetting(session, false)
            if (user != null) {
                MonitorSetting(session, true)
                pushRegistration?.let { screen ->
                    Tool(words("注册论坛实时推送", "Register forum push")) { session.start(screen) }
                }
            }
            HorizontalDivider()
            Heading(words("管理", "Manage"))
            Tool(words("管理账号", "Accounts")) { session.start(ManageUserActivity::class.java) }
            Tool(words("管理论坛", "Forums")) { session.start(ManageBBSActivity::class.java) }
            ListItem(headlineContent = { Text(site.site_name) }, supportingContent = {
                Text("${site.base_url}\nDiscuz! ${site.discuz_version} · API ${site.version} · ${site.charset}")
            })
            Tool(words("设置", "Settings")) { session.start(SettingsActivity::class.java) }
            Tool(words("经典侧栏", "Classic navigation")) { session.start(DrawerActivity::class.java) }
            Tool(words("关于 Discuz Hub", "About Discuz Hub")) { session.start(AboutAppActivity::class.java) }
        }
    }
}

@Composable
private fun MonitorSetting(session: Session, replies: Boolean) {
    val context = session.activity
    val site = session.site.id
    val user = if (replies) session.user!!.id else 0
    var enabled by remember { mutableStateOf(ForumMonitor.enabled(context, site, user)) }
    fun change(value: Boolean) {
        ForumMonitor.configure(context, site, user, value)
        enabled = value
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { change(it) }
    ListItem(headlineContent = { Text(if (replies) words("回复与互动", "Replies and mentions") else words("论坛新主题", "New threads")) },
        supportingContent = { Text(words("首次检查不提醒。前台每分钟检查，后台约每 15 分钟检查，可能延迟。", "Silent first check, then every minute while open. Background checks run about every 15 minutes and may be delayed.")) },
        trailingContent = {
            Switch(enabled, {
                if (it && Build.VERSION.SDK_INT >= 33) request.launch(Manifest.permission.POST_NOTIFICATIONS)
                else change(it)
            })
        })
}
