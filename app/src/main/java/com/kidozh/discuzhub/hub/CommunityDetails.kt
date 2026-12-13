package com.kidozh.discuzhub.hub

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

internal class PageActions(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
        private set
    var failure by mutableStateOf(false)
        private set
    var changed by mutableStateOf(false)
        private set

    fun <T> run(write: Boolean = false, work: () -> T, done: (T) -> Unit) {
        if (busy) return
        busy = true
        failure = false
        changed = false
        scope.launch {
            try {
                val result = runInterruptible(Dispatchers.IO) { work() }
                done(result)
                changed = write
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failure = true
            } finally { busy = false }
        }
    }
}

@Composable
internal fun rememberActions(): PageActions {
    val scope = rememberCoroutineScope()
    return remember(scope) { PageActions(scope) }
}

@Composable
internal fun PageStatus(actions: PageActions) {
    when {
        actions.busy -> LinearProgressIndicator(Modifier.fillMaxWidth())
        actions.failure -> Text(words("无法确认当前状态，请先到原站核对权限、验证要求和操作结果。", "Could not confirm the result. Check your permissions and the current state on the site."),
            Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
        actions.changed -> Text(words("已更新并核对", "Update verified"), Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun PageTop(session: Session, path: String, back: () -> Unit) {
    BackHandler(onBack = back)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(back) { Text(words("返回", "Back")) }
        TextButton({ session.web(path) }) { Text(words("访问原站", "Open site")) }
    }
}

@Composable
internal fun ConfirmChange(title: String, body: String, close: () -> Unit, submit: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = { Text(body) },
        confirmButton = { TextButton({ close(); submit() }) { Text(words("确认", "Confirm")) } },
        dismissButton = { TextButton(close) { Text(words("取消", "Cancel")) } })
}

@Composable
internal fun TaskDetails(session: Session, id: Int, back: () -> Unit) {
    val actions = rememberActions()
    var data by remember { mutableStateOf<ForumTask?>(null) }
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(session, id) { actions.run(work = { session.api.task(id) }) { data = it } }
    PageTop(session, taskPath(id), back)
    PageStatus(actions)
    val task = data ?: return
    val action = if (task.action == TaskAction.Apply) words("申请任务", "Apply for task") else words("领取奖励", "Claim reward")
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Text(task.title, style = MaterialTheme.typography.headlineSmall) }
        if (task.description.isNotEmpty()) item { Text(task.description) }
        items(task.rules) { Text(it) }
        if (task.status.isNotEmpty()) item { Text(task.status, color = MaterialTheme.colorScheme.primary) }
        task.progress?.let { progress ->
            item {
                Text("${progress.toInt()}%")
                LinearProgressIndicator(progress = { progress.toFloat() / 100f }, modifier = Modifier.fillMaxWidth())
            }
        }
        if (task.action != null && session.user != null) item {
            Button({ confirm = true }, enabled = !actions.busy && !actions.failure) { Text(action) }
        }
    }
    if (confirm) ConfirmChange(action, task.title, { confirm = false }) {
        actions.run(true, { session.api.changeTask(task) }) { data = it }
    }
}

@Composable
internal fun EditAlbum(original: AlbumEditor, actions: PageActions, close: () -> Unit, save: (String, String, String) -> Unit) {
    var title by rememberSaveable { mutableStateOf(original.title) }
    var desc by rememberSaveable { mutableStateOf(original.description) }
    var keywords by rememberSaveable { mutableStateOf(original.keywords) }
    AlertDialog(onDismissRequest = { if (!actions.busy) close() },
        title = { Text(if (original.id == null) words("新建淘帖专辑", "Create collection") else words("编辑专辑", "Edit collection")) },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { OutlinedTextField(title, { title = it }, singleLine = true, label = { Text(words("专辑名称", "Name")) }) }
                item { OutlinedTextField(desc, { desc = it }, maxLines = 4, label = { Text(words("简介", "Description")) }) }
                item { OutlinedTextField(keywords, { keywords = it }, singleLine = true, label = { Text(words("关键词", "Keywords")) }) }
                item { PageStatus(actions) }
            }
        },
        confirmButton = {
            TextButton({ save(title.trim(), desc, keywords) }, enabled = !actions.busy && !actions.failure &&
                title.isNotBlank() && listOf(title, desc, keywords).zip(original.limits).all { it.first.length <= it.second }) {
                Text(words("保存", "Save"))
            }
        },
        dismissButton = { TextButton(close, enabled = !actions.busy) { Text(words("取消", "Cancel")) } })
}

@Composable
internal fun AlbumDetails(session: Session, id: Int, back: () -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(1) }
    var data by remember { mutableStateOf<Album?>(null) }
    val actions = rememberActions()
    var editing by remember { mutableStateOf<AlbumEditor?>(null) }
    var removing by remember { mutableStateOf<Entry?>(null) }
    LaunchedEffect(session, page) {
        data = null
        actions.run(work = { session.api.album(id, page) }) { data = it }
    }
    PageTop(session, albumPath(id, page), back)
    PageStatus(actions)
    val album = data ?: return
    key(page) {
        LazyColumn(contentPadding = PaddingValues(16.dp)) {
            item {
                Text(album.title, style = MaterialTheme.typography.headlineSmall)
                if (session.user != null) Row {
                    if (album.editable) TextButton({
                        actions.run(work = { session.api.editor(id) }) { editing = it }
                    }, enabled = !actions.busy) { Text(words("编辑专辑", "Edit collection")) }
                    if (album.following != null) TextButton({
                        actions.run(true, { session.api.follow(album) }) { data = it }
                    }, enabled = !actions.busy) {
                        Text(if (album.following) words("取消订阅", "Unsubscribe") else words("订阅", "Subscribe"))
                    }
                }
                if (album.threads.isEmpty()) Text(words("专辑中暂无主题", "No threads yet"))
            }
            items(album.threads, key = Entry::tid) { row ->
                ListItem(headlineContent = { Text(row.title) }, modifier = Modifier.clickable { session.open(row) },
                    trailingContent = {
                        if (session.user != null && row.tid in album.removable) {
                            TextButton({ removing = row }, enabled = !actions.busy) { Text(words("移出", "Remove")) }
                        }
                    })
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton({ page-- }, enabled = !actions.busy && page > 1) { Text(words("上一页", "Previous")) }
                    TextButton({ page++ }, enabled = !actions.busy && album.hasNext) { Text(words("下一页", "Next")) }
                }
            }
        }
    }
    removing?.let { row ->
        ConfirmChange(words("从专辑中移出主题？", "Remove from collection?"), row.title, { removing = null }) {
            actions.run(true, { session.api.remove(album, row) }) { data = it }
        }
    }
    editing?.let { original ->
        EditAlbum(original, actions, { editing = null }) { title, desc, keywords ->
            actions.run(true, {
                session.api.save(original, title, desc, keywords)
                session.api.album(id, page)
            }) { data = it; editing = null }
        }
    }
}
