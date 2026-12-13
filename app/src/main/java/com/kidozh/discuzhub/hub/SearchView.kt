package com.kidozh.discuzhub.hub

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kidozh.discuzhub.activities.SearchPostsActivity
import org.json.JSONArray

@Composable
private fun <T> SearchChoice(title: String, value: T, labels: Map<T, String>, select: (T) -> Unit) {
    if (labels.size < 2) return
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ expanded = true }) { Text("${labels[value] ?: title} ▾") }
        DropdownMenu(expanded, { expanded = false }) {
            labels.forEach { (key, name) ->
                DropdownMenuItem(text = { Text(name) }, onClick = { expanded = false; select(key) })
            }
        }
    }
}

@Composable
internal fun SearchView(session: Session, close: () -> Unit) {
    val storage = remember { session.activity.getSharedPreferences("search.${session.site.id}.${session.user?.id ?: 0}", 0) }
    fun stored(key: String): List<SearchOptions> = runCatching {
        val list = JSONArray(storage.getString(key, "[]"))
        List(list.length()) { SearchOptions.decode(list.getJSONObject(it)) }
    }.getOrDefault(emptyList())
    var saved by remember { mutableStateOf(stored("saved")) }
    var recent by remember { mutableStateOf(stored("recent")) }
    fun store(key: String, values: List<SearchOptions>) {
        val entries = values.distinct().take(20)
        storage.edit().putString(key, JSONArray(entries.map { it.encode() }).toString()).apply()
        if (key == "saved") saved = entries else recent = entries
    }
    var form by remember { mutableStateOf<SearchForm?>(null) }
    var options by rememberSaveable { mutableStateOf(SearchOptions()) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var results by remember { mutableStateOf<SearchPage?>(null) }
    var confirm by remember { mutableIntStateOf(0) }
    val actions = rememberActions()
    val state = rememberLazyListState()
    LaunchedEffect(Unit) { actions.run(work = { session.api.searchForm() }) { form = it } }
    fun back() { if (results != null) results = null else close() }
    BackHandler { back() }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton({ back() }) { Text(words("返回", "Back")) }
        TextButton({
            if (options.keyword.isEmpty()) session.start(SearchPostsActivity::class.java)
            else {
                val url = session.api.base.resolve("search.php?mod=forum&adv=1&mobile=no")!!.newBuilder()
                options.fields.forEach { (name, value) -> url.addQueryParameter(name, value) }
                if (options.board > 0) url.addQueryParameter("srchfid", options.board.toString())
                session.web(url.build().toString())
            }
        }) { Text(words("原站高级搜索", "Search on site")) }
    }
    PageStatus(actions)
    val limits = form
    val result = results
    if (confirm > 0 && limits != null) {
        val page = confirm
        val query = result?.options ?: options
        ConfirmChange(words("使用论坛接口搜索", "Search using forum API"),
            listOf(limits.notice, words("每页都可能消耗论坛积分。继续搜索第 $page 页？", "Each page may cost forum credits. Search page $page?"))
                .filter(String::isNotBlank).joinToString("\n"), { confirm = 0 }) {
            actions.run(work = { session.api.search(limits, query, page) }) {
                store("recent", listOf(query) + recent)
                results = it
                state.requestScrollToItem(0)
            }
        }
    }
    if (result != null) {
        LazyColumn(state = state, contentPadding = PaddingValues(16.dp)) {
            item { Text(result.options.keyword, style = MaterialTheme.typography.titleLarge) }
            if (result.hits.isEmpty()) item { Text(words("暂无结果", "No results")) }
            items(result.hits, key = Entry::tid) { row ->
                ListItem(headlineContent = { Text(row.title) }, supportingContent = { Text(row.subtitle, maxLines = 3) },
                    modifier = Modifier.clickable { session.open(row) })
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton({ confirm = result.number - 1 }, enabled = !actions.busy && result.number > 1) { Text(words("上一页", "Previous")) }
                    TextButton({ confirm = result.number + 1 }, enabled = !actions.busy && result.hasMore) { Text(words("下一页", "Next")) }
                }
            }
        }
        return
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            OutlinedTextField(options.keyword, { options = options.copy(keyword = it) }, Modifier.fillMaxWidth(),
                singleLine = true, label = { Text(words("搜索主题", "Search threads")) })
            Row {
                TextButton({ advanced = !advanced }) { Text(words("高级筛选", "Filters")) }
                TextButton({ store("saved", listOf(options) + saved) }, enabled = options.keyword.isNotBlank()) {
                    Text(words("保存预设", "Save preset"))
                }
            }
        }
        if (advanced && limits != null) item {
            OutlinedTextField(options.author, { options = options.copy(author = it) }, Modifier.fillMaxWidth(),
                singleLine = true, label = { Text(words("作者", "Author")) })
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SearchChoice(words("版块", "Forum"), options.board, mapOf(0 to words("全部版块", "All forums")) + limits.boards) { options = options.copy(board = it) }
                SearchChoice(words("时间", "Time"), options.since, mapOf("0" to words("不限时间", "Any time")) + limits.times) { options = options.copy(since = it) }
                SearchChoice(words("排序", "Sort"), options.order, mapOf("lastpost" to words("最后回复", "Last reply")) + limits.orders) { options = options.copy(order = it) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (limits.fullText) FilterChip(options.fullText, { options = options.copy(fullText = !options.fullText) }, { Text(words("全文", "Full text")) })
                FilterChip(options.ascending, { options = options.copy(ascending = !options.ascending) }, { Text(words("升序", "Ascending")) })
                if (options.since != "0") FilterChip(options.older, { options = options.copy(older = !options.older) }, { Text(words("更早", "Older")) })
            }
        }
        item {
            if (options.board == 0) Button({ confirm = 1 }, enabled = !actions.busy && limits != null && options.keyword.isNotBlank()) {
                Text(words("使用论坛接口搜索", "Search using forum API"))
            } else Text(words("限定版块时请使用上方原站高级搜索。", "Use the site search above for a specific forum."))
        }
        for ((key, list) in listOf("saved" to saved, "recent" to recent)) {
            if (list.isEmpty()) continue
            item { Text(if (key == "saved") words("预设", "Presets") else words("历史", "History"), color = MaterialTheme.colorScheme.primary) }
            items(list) { value ->
                ListItem(headlineContent = { Text(value.keyword) }, supportingContent = {
                    Text(listOfNotNull(value.author.takeIf(String::isNotBlank), limits?.boards?.get(value.board),
                        limits?.times?.get(value.since), limits?.orders?.get(value.order)).joinToString(" · "))
                }, trailingContent = { TextButton({ store(key, list - value) }) { Text(words("移除", "Remove")) } },
                    modifier = Modifier.clickable { options = value; advanced = true })
            }
        }
    }
}
