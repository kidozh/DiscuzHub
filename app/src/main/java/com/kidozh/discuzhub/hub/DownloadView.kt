package com.kidozh.discuzhub.hub

import android.content.Intent
import android.text.format.Formatter
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.work.WorkManager
import java.io.File

private fun Session.openAttachment(file: File, failure: String) {
    runCatching {
        check(file.isFile)
        val uri = FileProvider.getUriForFile(activity, activity.packageName + ".attachments", file)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"
        activity.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }.onFailure { Toast.makeText(activity, failure, Toast.LENGTH_SHORT).show() }
}

@Composable
internal fun Downloads(session: Session, back: () -> Unit) {
    BackHandler(onBack = back)
    val context = session.activity
    val store = remember(session) { DownloadStore(context, session.site, session.user) }
    val wm = remember { WorkManager.getInstance(context) }
    val jobs by remember(store) { wm.getWorkInfosByTagLiveData(store.tag) }.observeAsState()
    var revision by remember { mutableIntStateOf(0) }
    val refs = remember(store, revision) {
        store.history.all.filterKeys { !it.startsWith("time.") }.values.mapNotNull {
            runCatching { DownloadRef.decode(it as String) }.getOrNull()
        }.sortedByDescending { store.history.getLong("time.${it.id}", 0L) }
    }
    var removing by remember { mutableStateOf<DownloadRef?>(null) }
    val error = words("找不到文件或没有可打开它的应用", "The file is missing or no viewer is installed")
    Column {
        TextButton(back) { Text(words("返回", "Back")) }
        Text(words("附件下载", "Downloads"), Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
        if (refs.isEmpty()) Text(words("当前账号暂无下载记录", "No downloads for this account"), Modifier.padding(16.dp))
        if (jobs == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn {
            items(refs, key = { it.id }) { ref ->
                val job = jobs?.firstOrNull { !it.state.isFinished && "${store.tag}:${ref.id}" in it.tags }
                val file = store.target(ref)
                val size = job?.progress?.getLong("total", -1) ?: -1
                val bytes = job?.progress?.getLong("bytes", 0) ?: 0
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(ref.name, style = MaterialTheme.typography.titleMedium)
                    when {
                        job != null -> {
                            if (size > 0) LinearProgressIndicator({ (bytes.toFloat() / size).coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
                            else LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text(if (bytes > 0) Formatter.formatFileSize(context, bytes) else words("等待下载", "Waiting for download"))
                        }
                        file.isFile -> Text(Formatter.formatFileSize(context, file.length()))
                        jobs != null -> Text(words("下载未完成或文件已移除", "Download incomplete or file missing"))
                    }
                    Row {
                        if (jobs != null) {
                            when {
                                job != null -> TextButton({ wm.cancelWorkById(job.id) }) { Text(words("取消", "Cancel")) }
                                file.isFile -> TextButton({ session.openAttachment(file, error) }) { Text(words("打开", "Open")) }
                                else -> TextButton({ store.enqueue(ref); revision++ }) { Text(words("重试", "Retry")) }
                            }
                        }
                        TextButton({ session.open(Entry("", "", tid = ref.tid, pid = ref.pid)) }) {
                            Text(words("原楼层", "View post"))
                        }
                        if (jobs != null && job == null) TextButton({ removing = ref }) { Text(words("删除", "Delete")) }
                    }
                }
                HorizontalDivider()
            }
        }
    }
    removing?.let { ref ->
        ConfirmChange(words("删除记录和本机文件？", "Delete local file and history entry?"), ref.name, { removing = null }) {
            store.remove(ref)
            revision++
        }
    }
}
