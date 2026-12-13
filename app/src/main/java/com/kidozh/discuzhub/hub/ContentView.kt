package com.kidozh.discuzhub.hub

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun GroupView(session: Session, fid: Int, back: () -> Unit) {
    val actions = rememberActions()
    var data by remember { mutableStateOf<GroupInfo?>(null) }
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(session, fid) { actions.run(work = { session.api.group(fid) }) { data = it } }
    PageTop(session, groupPath(fid), back)
    PageStatus(actions)
    val group = data ?: return
    val operation = if (group.membership == true) words("退出群组", "Leave group") else words("加入群组", "Join group")
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(group.title, style = MaterialTheme.typography.headlineMedium) }
        if (group.description.isNotBlank()) item { Text(group.description) }
        if (group.status.isNotBlank()) item { Text(group.status) }
        item {
            val join = when (group.join) {
                -1 -> words("暂停加入", "Closed")
                0 -> words("自由加入", "Open membership")
                1 -> words("仅限邀请", "By invitation")
                2 -> words("需要审核", "Approval required")
                else -> ""
            }
            val view = when (group.visible) {
                true -> words("公开浏览", "Public")
                false -> words("成员可见", "Members only")
                else -> ""
            }
            Text(listOf(join, view).filter(String::isNotBlank).joinToString(" · "), color = MaterialTheme.colorScheme.primary)
        }
        if (group.categories.isNotEmpty()) item { Text(group.categories.joinToString(" · ")) }
        if (group.canRead) item {
            Button({ session.open(Entry(group.title, "", fid = fid)) }) { Text(words("浏览群组主题", "Group threads")) }
        }
        if (session.user != null && group.membership != null) item {
            OutlinedButton({ confirm = true }, enabled = !actions.busy && !actions.failure) { Text(operation) }
        }
        item { TextButton({ session.web(groupPath(fid) + "&action=memberlist") }) { Text(words("群组成员", "Members")) } }
        if (group.manage) item { TextButton({ session.web(groupPath(fid) + "&action=manage") }) { Text(words("管理群组", "Manage group")) } }
    }
    if (confirm) ConfirmChange(operation, group.title, { confirm = false }) {
        actions.run(true, { session.api.membership(group) }) { data = it }
    }
}

@Composable
internal fun ArticleView(session: Session, initial: Int, back: () -> Unit) {
    var stack by rememberSaveable { mutableStateOf(intArrayOf(initial)) }
    val id = stack.last()
    key(id) {
        var page by rememberSaveable { mutableIntStateOf(0) }
        var article by remember { mutableStateOf<Article?>(null) }
        var comments by remember { mutableStateOf<List<Entry>>(emptyList()) }
        val actions = rememberActions()
        LaunchedEffect(page) {
            if (page == 0) actions.run(work = { session.api.article(id) }) { article = it }
            else {
                comments = emptyList()
                actions.run(work = { session.api.comments(id, page) }) { comments = it }
            }
        }
        PageTop(session, if (page > 0) commentsPath(id) else articlePath(id)) {
            if (page > 0) page = 0 else if (stack.size > 1) stack = stack.dropLast(1).toIntArray() else back()
        }
        PageStatus(actions)
        key(page) {
            LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (page == 0) {
                    val data = article ?: return@LazyColumn
                    item {
                        Text(data.title, style = MaterialTheme.typography.headlineSmall)
                        Text(data.subtitle, style = MaterialTheme.typography.bodySmall)
                    }
                    items(data.paragraphs) { SelectionContainer { Text(it, style = MaterialTheme.typography.bodyLarge) } }
                    data.related.forEach { (aid, name) ->
                        item { TextButton({ stack += aid }) { Text(name) } }
                    }
                    item { Button({ page = 1 }) { Text(words("全部评论", "All comments")) } }
                }
                val list = if (page > 0) comments else article?.comments.orEmpty()
                items(list) { row ->
                    ListItem(headlineContent = { Text(row.subtitle) }, overlineContent = { Text(row.title) })
                }
                if (page > 0 && !actions.busy) item {
                    if (list.isEmpty() && !actions.failure) Text(words("暂无评论", "No comments"))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton({ page-- }, enabled = page > 1) { Text(words("上一页", "Previous")) }
                        TextButton({ page++ }, enabled = list.isNotEmpty()) { Text(words("下一页", "Next")) }
                    }
                }
            }
        }
    }
}
