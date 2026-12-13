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
import kotlinx.coroutines.*

@Composable
fun DirectoryView(session: Session, current: Directory, select: (Directory?) -> Unit) {
    BackHandler { select(null) }
    val tabs = when (current) {
        Directory.Tasks, Directory.Doing, Directory.Done, Directory.Failed -> Directory.entries.take(4)
        Directory.Collections, Directory.MyCollections -> listOf(Directory.Collections, Directory.MyCollections)
        else -> listOf(Directory.Portal, Directory.Following, Directory.Activities)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton({ select(null) }) { Text(words("返回", "Back")) }
        TextButton({ session.web(current.path) }) { Text(words("在原站管理", "Manage on site")) }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        tabs.forEach { FilterChip(it == current, { select(it) }, { Text(words(it.zh, it.en)) }) }
    }
    key(current) {
        var page by rememberSaveable { mutableIntStateOf(1) }
        var rows by remember { mutableStateOf<List<Entry>?>(null) }
        var error by remember { mutableStateOf(false) }
        LaunchedEffect(session, page) {
            rows = null
            error = false
            try {
                rows = withContext(Dispatchers.IO) { session.api.directory(current, page) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = true
                rows = emptyList()
            }
        }
        if (rows == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else key(page) {
            LazyColumn {
                if (rows.isNullOrEmpty()) item {
                    Text(if (error) words("加载失败，请访问原站", "Could not load. Open the forum site.")
                        else words("未找到内容，可在原站查看", "No items found. Try the forum website."),
                        Modifier.padding(16.dp))
                }
                items(rows.orEmpty()) { entry ->
                    ListItem(headlineContent = { Text(entry.title) }, supportingContent = { Text(entry.subtitle) },
                        modifier = Modifier.clickable { session.open(entry) })
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton({ page-- }, enabled = page > 1) { Text(words("上一页", "Previous")) }
                        TextButton({ page++ }, enabled = !rows.isNullOrEmpty()) { Text(words("下一页", "Next")) }
                    }
                }
            }
        }
    }
}
