package com.kidozh.discuzhub.hub

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun ColumnScope.GroupChatView(session: Session, id: Int, name: String, back: () -> Unit) {
    var members by rememberSaveable { mutableStateOf(false) }
    val actions = rememberActions()
    var conversation by remember { mutableStateOf<Conversation?>(null) }
    var draft by rememberSaveable { mutableStateOf("") }
    var partial by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }
    val state = rememberLazyListState()
    fun latest() {
        actions.run(work = { session.api.chat(id) }) {
            conversation = it
            state.requestScrollToItem(0)
        }
    }
    LaunchedEffect(session, sent) { latest() }
    if (members) {
        GroupMembers(session, id) { members = false }
        return
    }
    PageTop(session, chatPath(id), back)
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.titleLarge)
        TextButton({ latest() }, enabled = !actions.busy) { Text(words("刷新", "Refresh")) }
        TextButton({ members = true }, enabled = !actions.busy) { Text(words("成员", "Members")) }
    }
    PageStatus(actions)
    if (partial) Text(words("部分成员可能未收到，请核对群聊记录。", "Some recipients may not have received this message."))
    val current = conversation ?: return
    LazyColumn(state = state, modifier = Modifier.weight(1f), reverseLayout = true,
        contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(current.messages.asReversed()) { message ->
            val me = message.authorId == session.user?.uid
            Column(Modifier.fillMaxWidth(), horizontalAlignment = if (me) Alignment.End else Alignment.Start) {
                Text("${message.author} · ${message.date}", style = MaterialTheme.typography.labelSmall)
                Surface(shape = MaterialTheme.shapes.medium, color = if (me) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Text(message.text, Modifier.widthIn(max = 310.dp).padding(12.dp))
                }
            }
        }
        if (current.previous > 0) item {
            TextButton({
                actions.run(work = { session.api.chat(id, current.previous) }) {
                    check(it.previous < current.previous)
                    conversation = current.copy(messages = (it.messages + current.messages).distinct().sortedBy { row -> row.id }, previous = it.previous)
                }
            }, enabled = !actions.busy) { Text(words("较早消息", "Earlier messages")) }
        }
    }
    Row(Modifier.imePadding().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(draft, { draft = it }, maxLines = 4, modifier = Modifier.weight(1f),
            enabled = !actions.busy, placeholder = { Text(words("群聊消息", "Message")) })
        TextButton({
            val message = draft.trim()
            actions.run(work = { session.api.sendGroup(message, current) }) {
                draft = ""
                partial = !it
                sent = !sent
            }
        }, enabled = !actions.busy && !actions.failure && draft.isNotBlank() && current.hash.isNotBlank() &&
            current.messages.any { it.id > 0 }) { Text(words("发送", "Send")) }
    }
}

@Composable
private fun GroupMembers(session: Session, id: Int, back: () -> Unit) {
    val actions = rememberActions()
    var data by remember { mutableStateOf<Roster?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var remove by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(session) { actions.run(work = { session.api.roster(id) }) { data = it } }
    PageTop(session, chatPath(id) + "&chatpmmember=1", back)
    PageStatus(actions)
    val roster = data ?: return
    LazyColumn(Modifier.imePadding(), contentPadding = PaddingValues(16.dp)) {
        if (roster.canAdd) item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(name, { name = it }, label = { Text(words("用户名", "Username")) },
                    enabled = !actions.busy, singleLine = true, modifier = Modifier.weight(1f))
                TextButton({
                    val username = name.trim()
                    actions.run(true, { session.api.updateMembers(roster, add = username) }) { data = it; name = "" }
                }, enabled = !actions.busy && name.isNotBlank() && ',' !in name) { Text(words("添加", "Add")) }
            }
        }
        items(roster.members.keys.toList()) { uid ->
            ListItem(headlineContent = { Text(roster.members.getValue(uid)) }, trailingContent = {
                if (uid in roster.removable) TextButton({ remove = uid }, enabled = !actions.busy) { Text(words("移出", "Remove")) }
            })
        }
    }
    remove?.let { member ->
        ConfirmChange(words("移出群聊？", "Remove from chat?"), roster.members.getValue(member), { remove = null }) {
            actions.run(true, { session.api.updateMembers(roster, remove = member) }) { data = it }
        }
    }
}

@Composable
internal fun NewChatView(session: Session, back: () -> Unit) {
    val actions = rememberActions()
    var friends by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var subject by rememberSaveable { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    var partial by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { actions.run(work = { session.api.friends() }) { friends = it } }
    PageTop(session, "home.php?mod=space&do=pm", back)
    PageStatus(actions)
    if (partial) {
        Text(words("部分好友可能未收到消息，请返回私信列表核对。", "Partial delivery. Check your inbox before sending again."), Modifier.padding(16.dp))
        return
    }
    LazyColumn(Modifier.imePadding(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { OutlinedTextField(subject, { subject = it }, Modifier.fillMaxWidth(), enabled = !actions.busy,
            label = { Text(words("群聊主题", "Subject")) }, singleLine = true) }
        item { OutlinedTextField(message, { message = it }, Modifier.fillMaxWidth(), enabled = !actions.busy,
            label = { Text(words("消息", "Message")) }, maxLines = 5) }
        item { Button({ confirm = true }, enabled = !actions.busy && !actions.failure && selected.size >= 2 &&
            subject.isNotBlank() && message.isNotBlank()) { Text(words("发起群聊", "Start group chat")) } }
        item { OutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth(), label = {
            Text(words("至少选择两位好友 · 已选 ${selected.size}", "Choose at least two friends · ${selected.size} selected"))
        }, singleLine = true) }
        items(friends.values.filter { it.contains(filter, true) }) { name ->
            ListItem(headlineContent = { Text(name) }, leadingContent = { Checkbox(name in selected, null) },
                modifier = Modifier.clickable(enabled = !actions.busy) {
                    selected = if (name in selected) selected - name else selected + name
                })
        }
    }
    if (confirm) ConfirmChange(subject, selected.joinToString() + "\n" + message, { confirm = false }) {
        val copy = message.trim()
        val recipients = selected
        val title = subject.trim()
        actions.run(work = { session.api.sendGroup(copy, title = title, recipients = recipients) }) {
            if (it) back() else partial = true
        }
    }
}
