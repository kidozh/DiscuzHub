package com.kidozh.discuzhub.hub

import android.app.Activity
import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kidozh.discuzhub.R
import com.kidozh.discuzhub.activities.*
import com.kidozh.discuzhub.database.DiscuzDatabase
import com.kidozh.discuzhub.database.UserDatabase
import com.kidozh.discuzhub.entities.Discuz
import com.kidozh.discuzhub.entities.Forum
import com.kidozh.discuzhub.entities.Thread
import com.kidozh.discuzhub.entities.User
import com.kidozh.discuzhub.utilities.ConstUtils.*
import com.kidozh.discuzhub.utilities.NetworkUtils
import com.kidozh.discuzhub.utilities.UserPreferenceUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun words(zh: String, en: String) = if (LocalConfiguration.current.locales[0].language == "zh") zh else en

class Session(val activity: Activity, val site: Discuz, val user: User?) {
    val api = DiscuzApi(site, user?.uid, NetworkUtils.getPreferredClientWithCookieJarByUser(activity, user))
    fun start(screen: Class<*>, configure: Intent.() -> Unit = {}) {
        activity.startActivity(Intent(activity, screen)
            .putExtra(PASS_BBS_ENTITY_KEY, site).putExtra(PASS_BBS_USER_KEY, user).apply(configure))
    }
    fun web(path: String) {
        val url = api.base.resolve(path) ?: return
        if (url.host != api.base.host || url.scheme != api.base.scheme || url.port != api.base.port) return
        start(InternalWebViewActivity::class.java) { putExtra(PASS_URL_KEY, url.toString()) }
    }
    fun open(row: Entry) {
        when {
            row.chat != null && row.chat.toUid > 0 -> start(PrivateMessageActivity::class.java) {
                putExtra(PASS_PRIVATE_MESSAGE_KEY, row.chat)
            }
            row.tid > 0 -> start(ThreadActivity::class.java) {
                putExtra(PASS_THREAD_KEY, Thread().apply { tid = row.tid; fid = row.fid; subject = row.title })
                putExtra("TID", row.tid)
                putExtra("FID", row.fid)
                putExtra("SUBJECT", row.title)
                putExtra("TARGET_PID", row.pid)
            }
            row.fid > 0 -> start(ForumActivity::class.java) {
                putExtra(PASS_FORUM_THREAD_KEY, Forum().apply { fid = row.fid; name = row.title })
            }
            row.link != null -> web(row.link)
            row.chat != null -> web("home.php?mod=space&do=pm")
        }
    }
}

@Composable
fun Hub(activity: PortalActivity) {
    val dao = remember { DiscuzDatabase.getInstance(activity).forumInformationDao }
    val sites by dao.allForumInformations.observeAsState()
    val prefs = remember { activity.getSharedPreferences("hub", 0) }
    var selected by rememberSaveable { mutableIntStateOf(activity.intent.getIntExtra("monitorSite", UserPreferenceUtils.getLastSelectedDrawerItemIdentifier(activity))) }
    val site = sites?.firstOrNull { it.id == selected } ?: sites?.firstOrNull()
    val dark = isSystemInDarkTheme()
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(activity) else dynamicLightColorScheme(activity)
        dark -> darkColorScheme(primary = Color(0xFF80D9CD))
        else -> lightColorScheme(primary = Color(0xFF00695C))
    }
    MaterialTheme(colorScheme = scheme) {
        Surface(Modifier.fillMaxSize()) {
            when {
                sites == null -> Loading()
                site == null -> Welcome(activity)
                else -> key(site.id) {
                    val source = remember { UserDatabase.getInstance(activity).getforumUserBriefInfoDao().getAllUserByBBSID(site.id) }
                    val accounts by source.observeAsState()
                    val users = accounts
                    val accountKey = "account.${site.id}"
                    var generation by remember { mutableIntStateOf(0) }
                    var chosen by rememberSaveable { mutableIntStateOf(if (site.id == activity.intent.getIntExtra("monitorSite", -1)) activity.intent.getIntExtra("monitorUser", 0) else prefs.getInt(accountKey, -1)) }
                    LifecycleResumeEffect(Unit) {
                        if (prefs.contains("login.${site.id}")) {
                            chosen = prefs.getInt("login.${site.id}", chosen)
                            prefs.edit().remove("login.${site.id}").apply()
                        }
                        generation++
                        onPauseOrDispose {}
                    }
                    if (users == null) Loading() else {
                        val current = if (chosen == -1) users.firstOrNull() else users.find { it.id == chosen }
                        val session = remember(site, current, generation) { Session(activity, site, current) }
                        key(current?.id) {
                            Dashboard(session, sites.orEmpty(), users, {
                                selected = it.id
                                UserPreferenceUtils.saveLastSelectedDrawerItemIdentifier(activity, selected)
                            }, {
                                chosen = it?.id ?: 0
                                prefs.edit().putInt(accountKey, chosen).apply()
                            })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
private fun Welcome(activity: Activity) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Image(painterResource(R.mipmap.logo), null, Modifier.size(96.dp))
        Spacer(Modifier.height(24.dp))
        Text("Discuz Hub", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Text(words("添加常逛的论坛，继续你关心的讨论。", "Bring your favorite Discuz forums together."),
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(32.dp))
        Button({ activity.startActivity(Intent(activity, AddIntroActivity::class.java)) }, Modifier.fillMaxWidth().height(52.dp)) {
            Icon(Icons.Default.Add, null)
            Text(words("添加论坛", "Add forum"))
        }
        TextButton({ activity.startActivity(Intent(activity, SettingsActivity::class.java)) }) {
            Text(words("设置", "Settings"))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Dashboard(session: Session, sites: List<Discuz>, users: List<User>,
                      select: (Discuz) -> Unit, switch: (User?) -> Unit) {
    val labels = listOf(words("论坛", "Forums"), words("消息", "Inbox"), words("收藏", "Library"), words("我的", "Me"))
    val icons = listOf(Icons.Default.Home, Icons.Default.Email, Icons.Default.Star, Icons.Default.Person)
    val launch = session.activity.intent
    val fromAlert = launch.getIntExtra("monitorSite", -1) == session.site.id &&
        launch.getIntExtra("monitorUser", -1) == (session.user?.id ?: 0)
    var tab by rememberSaveable { mutableIntStateOf(if (fromAlert && session.user != null && launch.getIntExtra("monitorThread", 0) == 0) 1 else 0) }
    val openLatest = rememberSaveable { fromAlert && session.user == null }
    LaunchedEffect(Unit) {
        if (fromAlert) {
            val tid = launch.getIntExtra("monitorThread", 0)
            launch.removeExtra("monitorSite")
            if (tid > 0) session.open(Entry(session.site.site_name, "", tid = tid))
        }
    }
    var menu by remember { mutableIntStateOf(0) }
    var revision by remember { mutableIntStateOf(0) }
    var searching by rememberSaveable { mutableStateOf(false) }
    BackHandler(tab != 0) { tab = 0 }
    Scaffold(topBar = {
        TopAppBar(title = {
            Column(Modifier.clickable { menu = 1 }) {
                Text(session.site.site_name + " ▾", maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(session.user?.username ?: words("游客", "Guest"), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary)
            }
            DropdownMenu(menu == 1, { menu = 0 }) {
                sites.forEach { DropdownMenuItem({ Text(it.site_name) }, { menu = 0; select(it) }) }
                HorizontalDivider()
                DropdownMenuItem({ Text(words("添加论坛", "Add forum")) }, { menu = 0; session.start(AddIntroActivity::class.java) })
                DropdownMenuItem({ Text(words("管理论坛", "Manage forums")) }, { menu = 0; session.start(ManageBBSActivity::class.java) })
            }
        }, actions = {
            IconButton({ searching = !searching }) {
                Icon(Icons.Default.Search, words("搜索", "Search"))
            }
            if (!searching) IconButton({ revision++ }) { Icon(Icons.Default.Refresh, words("刷新", "Refresh")) }
            IconButton({ menu = 2 }) { Icon(Icons.Default.AccountCircle, words("切换账号", "Accounts")) }
            DropdownMenu(menu == 2, { menu = 0 }) {
                users.forEach { DropdownMenuItem({ Text(it.username) }, { menu = 0; switch(it) }) }
                DropdownMenuItem({ Text(words("游客", "Guest")) }, { menu = 0; switch(null) })
                DropdownMenuItem({ Text(words("登录", "Sign in")) }, { menu = 0; Session(session.activity, session.site, null).start(LoginActivity::class.java) })
                DropdownMenuItem({ Text(words("管理账号", "Manage accounts")) }, { menu = 0; session.start(ManageUserActivity::class.java) })
            }
        })
    }, bottomBar = {
        NavigationBar {
            labels.forEachIndexed { index, title ->
                NavigationBarItem(!searching && tab == index, { searching = false; tab = index }, { Icon(icons[index], null) }, label = { Text(title) })
            }
        }
    }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().widthIn(max = 900.dp)) {
            when {
                searching -> SearchView(session) { searching = false }
                tab == 3 -> Tools(session)
                tab > 0 && session.user == null -> {
                    if (tab == 2) LocalLibrary(session)
                    Button({ session.start(LoginActivity::class.java) }, Modifier.padding(20.dp)) {
                        Text(words("登录以查看${labels[tab]}", "Sign in for ${labels[tab]}"))
                    }
                }
                else -> key(tab) {
                    val sections = when (tab) {
                        0 -> Section.entries.takeWhile { it != Section.Alerts }
                        1 -> Section.entries.subList(Section.Alerts.ordinal, Section.Mine.ordinal)
                        else -> listOf(Section.Stars, Section.StarBoards, Section.Mine, Section.MyReplies, Section.MyComments)
                    }
                    if (tab == 2) LocalLibrary(session)
                    var section by rememberSaveable { mutableStateOf(if (tab == 0 && openLatest) Section.New else sections.first()) }
                    var group by rememberSaveable { mutableIntStateOf(0) }
                    var chat by rememberSaveable { mutableIntStateOf(0) }
                    var title by rememberSaveable { mutableStateOf("") }
                    when {
                        group > 0 -> GroupView(session, group) { group = 0 }
                        chat > 0 -> GroupChatView(session, chat, title) { chat = 0 }
                        chat == -1 -> NewChatView(session) { chat = 0 }
                        else -> {
                            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                sections.forEach {
                                    FilterChip(section == it, { section = it }, { Text(words(it.zh, it.en)) })
                                }
                            }
                            if (section == Section.Private) {
                                TextButton({ chat = -1 }, Modifier.padding(horizontal = 10.dp)) {
                                    Text(words("发起群聊", "New group chat"))
                                }
                            }
                            key(section) {
                                Feed(session, section, revision) { row ->
                                    when {
                                        section == Section.Groups -> group = row.link?.let(session.api.base::resolve)
                                            ?.queryParameter("fid")?.toIntOrNull() ?: 0
                                        row.chat != null && row.chat.toUid == 0 && row.chat.plid > 0 -> {
                                            title = row.title
                                            chat = row.chat.plid
                                        }
                                        else -> session.open(row)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalLibrary(session: Session) {
    Row(Modifier.padding(horizontal = 12.dp)) {
        TextButton({ session.start(ViewHistoryActivity::class.java) }) { Text(words("浏览历史", "History")) }
        TextButton({ session.start(ThreadDraftActivity::class.java) }) { Text(words("草稿箱", "Drafts")) }
    }
}

@Composable
private fun Feed(session: Session, section: Section, revision: Int, open: (Entry) -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(1) }
    var retry by remember { mutableIntStateOf(0) }
    var entries by remember { mutableStateOf(emptyList<Entry>()) }
    var loading by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf<Exception?>(null) }
    val state = rememberLazyListState()
    var keyword by rememberSaveable { mutableStateOf("") }
    if (section == Section.Groups) {
        var query by rememberSaveable { mutableStateOf(keyword) }
        OutlinedTextField(query, { query = it }, singleLine = true,
            label = { Text(words("搜索群组", "Search groups")) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            trailingIcon = {
                IconButton({
                    page = 1
                    state.requestScrollToItem(0)
                    keyword = query.trim()
                    retry++
                }) { Icon(Icons.Default.Search, words("搜索", "Search")) }
            })
    }
    LaunchedEffect(page, revision, retry, session, keyword) {
        failure = null
        loading = true
        try {
            entries = withContext(Dispatchers.IO) {
                val filters = ReadingFilters(session.activity, session.site.id, session.user?.id ?: 0)
                session.api.feed(section, page, keyword).filterNot {
                    section.ordinal < Section.Alerts.ordinal && filters.hidden(it.tid, it.fid, it.title)
                }
            }

        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e
        } finally { loading = false }
    }
    if (loading) return Loading()
    LazyColumn(state = state, contentPadding = PaddingValues(16.dp, 10.dp, 16.dp, 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (failure != null || entries.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(when (failure) {
                    is ExpiredSession -> words("登录已失效，请重新登录", "Please sign in again")
                    null -> words("暂无内容", "Nothing here yet")
                    else -> words("加载失败，论坛可能未开放此功能", "Unable to load this section")
                })
                if (failure != null) Row {
                    TextButton({ retry++ }) { Text(words("重试", "Retry")) }
                    if (session.user != null) TextButton({ session.start(LoginActivity::class.java) }) { Text(words("重新登录", "Sign in")) }
                    TextButton({ session.web(if (section == Section.Groups) "search.php?mod=group" else "forum.php") }) { Text(words("访问原站", "Open site")) }
                }
            }
        } else items(entries) { row ->
            Surface(onClick = { open(row) }, shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(row.title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium,
                            color = if (row.unread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        if (row.subtitle.isNotEmpty()) Text(row.subtitle, maxLines = 3, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    if (row.replyCount > 0) Text(
                        if (row.tid > 0) words("${row.replyCount} 回复", "${row.replyCount} replies")
                        else words("今日 ${row.replyCount}", "${row.replyCount} today"),
                        Modifier.padding(start = 12.dp), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        if (section.paged) item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton({ page--; state.requestScrollToItem(0) }, enabled = page > 1) { Text(words("上一页", "Previous")) }
                Text("$page")
                TextButton({ page++; state.requestScrollToItem(0) }, enabled = entries.isNotEmpty() && failure == null) { Text(words("下一页", "Next")) }
            }
        }
    }
}
