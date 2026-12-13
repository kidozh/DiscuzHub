package com.kidozh.discuzhub.hub

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import com.kidozh.discuzhub.activities.ThreadDraftActivity
import com.kidozh.discuzhub.entities.Discuz
import com.kidozh.discuzhub.entities.User
import com.kidozh.discuzhub.utilities.ConstUtils

internal fun Session.openShelf(kind: Shelf, member: Int = user?.uid ?: 0) {
    if (member <= 0) return
    start(PersonalSpaceActivity::class.java) {
        putExtra("shelf", kind.name)
        putExtra("member", member)
    }
}

class PersonalSpaceActivity : ComponentActivity() {
    private val edit by viewModels<DraftBuffer>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val site = intent.getSerializableExtra(ConstUtils.PASS_BBS_ENTITY_KEY) as? Discuz ?: return finish()
        val user = intent.getSerializableExtra(ConstUtils.PASS_BBS_USER_KEY) as? User
        val member = intent.getIntExtra("member", 0)
        val initial = Shelf.entries.find { it.name == intent.getStringExtra("shelf") } ?: return finish()
        if (member <= 0 || (member != user?.uid && initial.section != "thread")) return finish()
        val session = Session(this, site, user)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().imePadding()) {
                        val form = edit.original
                        if (form == null) SpaceList(session, member, initial, edit)
                        else DraftEditor(session, edit, form)
                    }
                }
            }
        }
    }
}

internal class DraftBuffer : ViewModel() {
    var original by mutableStateOf<DraftForm?>(null)
    var title by mutableStateOf("")
    var message by mutableStateOf("")
    fun load(form: DraftForm) {
        title = form.subject
        message = form.message
        original = form
    }
    fun clear() {
        original = null
        title = ""
        message = ""
    }
}

@Composable
private fun SpaceList(session: Session, member: Int, initial: Shelf, edit: DraftBuffer) {
    val tabs = when (initial) {
        Shelf.Drafts -> listOf(Shelf.Drafts)
        Shelf.Threads, Shelf.Replies -> listOf(Shelf.Threads, Shelf.Replies)
        else -> Shelf.entries.dropWhile { it != Shelf.Hosted }
    }
    var active by rememberSaveable { mutableStateOf(initial) }
    val state = rememberActions()
    var page by rememberSaveable { mutableIntStateOf(1) }
    var revision by remember { mutableIntStateOf(0) }
    var content by remember { mutableStateOf<SpacePage?>(null) }
    LaunchedEffect(active, page, revision) {
        content = null
        state.run(work = { session.api.shelf(active, member, page) }) { content = it }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton({ session.activity.finish() }) { Text(words("返回", "Back")) }
        TextButton({ revision++ }, enabled = !state.busy) { Text(words("刷新", "Refresh")) }
        TextButton({ session.web(active.path(member, page)) }) { Text(words("访问原站", "Open site")) }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        tabs.forEach { tab ->
            FilterChip(tab == active, { page = 1; active = tab }, { Text(words(tab.zh, tab.en)) }, enabled = !state.busy)
        }
        if (initial == Shelf.Drafts) {
            TextButton({ session.start(ThreadDraftActivity::class.java) }) { Text(words("本机草稿", "Local drafts")) }
        }
    }
    PageStatus(state)
    content?.let { result ->
        key(active, page) {
            LazyColumn {
                if (result.items.isEmpty()) item { Text(words("暂无记录", "No entries"), Modifier.padding(16.dp)) }
                items(result.items) { entry ->
                    ListItem(headlineContent = { Text(entry.title) }, supportingContent = { Text(entry.subtitle) },
                        modifier = Modifier.clickable(enabled = !state.busy) {
                            if (active == Shelf.Drafts) state.run(work = { session.api.draft(entry.tid, entry.fid) }, done = edit::load)
                            else session.open(entry)
                        })
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton({ page-- }, enabled = !state.busy && page > 1) { Text(words("上一页", "Previous")) }
                        TextButton({ page++ }, enabled = !state.busy && result.more) { Text(words("下一页", "Next")) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DraftEditor(session: Session, edit: DraftBuffer, form: DraftForm) {
    val state = rememberActions()
    var discard by remember { mutableStateOf(false) }
    var confirmation by remember { mutableStateOf<Boolean?>(null) }
    val changed = form.message != edit.message || form.subject != edit.title
    val enabled = !state.busy && edit.title.isNotBlank() && edit.message.isNotBlank()
    fun leave() { if (!state.busy) { if (changed) discard = true else edit.clear() } }
    BackHandler { leave() }
    val saved = words("网页草稿已保存", "Forum draft saved")
    val published = words("已核对主题发布状态", "Publication verified")
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ leave() }, enabled = !state.busy) { Text(words("返回", "Back")) }
            TextButton({ session.web("forum.php?mod=post&action=edit&fid=${form.fid}&tid=${form.tid}&pid=${form.pid}") }) {
                Text(words("访问原站", "Open site"))
            }
        }
        OutlinedTextField(edit.title, { edit.title = it }, Modifier.fillMaxWidth(), enabled = !state.busy,
            label = { Text(words("标题", "Title")) }, singleLine = true)
        OutlinedTextField(edit.message, { edit.message = it }, Modifier.fillMaxWidth(), enabled = !state.busy,
            label = { Text(words("正文", "Body")) }, minLines = 6)
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.failure) Text(words("无法核对结果，原文可能已变化或正在审核。请先查看原站，避免重复发布。",
            "Could not verify the result. The original may have changed or be under review. Check the forum before retrying."),
            color = MaterialTheme.colorScheme.error)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton({ confirmation = false }, enabled = enabled && changed) { Text(words("保存草稿", "Save draft")) }
            Button({ confirmation = true }, enabled = enabled) { Text(words("发布主题", "Publish")) }
        }
    }
    if (discard) ConfirmChange(words("放弃未保存的修改？", "Discard changes?"), edit.title, { discard = false }, edit::clear)
    confirmation?.let { publish ->
        ConfirmChange(if (publish) words("发布到论坛？", "Publish to forum?") else words("更新网页草稿？", "Update draft?"),
            edit.title, { confirmation = null }) {
            val text = edit.message
            val subject = edit.title
            state.run(work = { session.api.updateDraft(form, subject, text, publish) }) {
                Toast.makeText(session.activity, if (publish) published else saved, Toast.LENGTH_LONG).show()
                edit.clear()
            }
        }
    }
}
