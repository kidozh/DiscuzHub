package com.kidozh.discuzhub.dialogs

import android.app.DatePickerDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.core.os.bundleOf
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.kidozh.discuzhub.activities.BaseStatusActivity
import com.kidozh.discuzhub.activities.OnThreadAdmined
import com.kidozh.discuzhub.hub.*
import java.time.LocalDate

class AdminThreadDialogFragment : BottomSheetDialogFragment() {
    companion object {
        fun create(fid: Int, tid: Int, title: String) = AdminThreadDialogFragment().apply {
            arguments = bundleOf("fid" to fid, "tid" to tid, "title" to title)
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) =
        ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            val host = requireActivity() as BaseStatusActivity
            val account = host.user ?: return@apply
            val site = host.discuz ?: return@apply
            val session = Session(host, site, account)
            val fid = requireArguments().getInt("fid")
            val tid = requireArguments().getInt("tid")
            val subject = requireArguments().getString("title").orEmpty()
            setContent {
                MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                    Surface {
                        ModerateSheet(session, subject, fid, tid) {
                            (host as? OnThreadAdmined)?.onThreadSuccessfullyAdmined()
                            dismissAllowingStateLoss()
                        }
                    }
                }
            }
        }
}

@Composable
private fun ModerateSheet(session: Session, subject: String, fid: Int, tid: Int, done: () -> Unit) {
    val state = rememberActions()
    var selected by rememberSaveable { mutableStateOf(ModAction.Pin) }
    var level by rememberSaveable { mutableIntStateOf(1) }
    var color by rememberSaveable { mutableIntStateOf(1) }
    var date by rememberSaveable { mutableStateOf<String?>(null) }
    var reason by rememberSaveable { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    val title = words(selected.zh, selected.en)
    val success = words("论坛已确认操作成功", "The forum confirmed this action")
    val activity = session.activity
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(subject, style = MaterialTheme.typography.titleLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModAction.entries.forEach { action ->
                FilterChip(action == selected, { selected = action; date = null },
                    { Text(words(action.zh, action.en)) }, enabled = !state.busy)
            }
        }
        if (selected == ModAction.Pin || selected == ModAction.Digest) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (n in 1..3) FilterChip(level == n, { level = n }, { Text(words("${n} 级", "Level $n")) }, enabled = !state.busy)
            }
        }
        if (selected == ModAction.Highlight) {
            val colors = listOf(0xffee1b2e, 0xffee5023, 0xff996600, 0xff3c9d40, 0xff2897c5, 0xff2b65b7, 0xff8f2a90, 0xffec1282)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                colors.forEachIndexed { index, value ->
                    FilterChip(color == index + 1, { color = index + 1 }, {
                        Text("${index + 1}  ")
                        Box(Modifier.size(18.dp).background(Color(value), shape = androidx.compose.foundation.shape.CircleShape))
                    }, enabled = !state.busy)
                }
            }
        }
        if (selected.timed) {
            Row {
                TextButton({
                    val tomorrow = LocalDate.now().plusDays(1)
                    val initial = date?.let(LocalDate::parse) ?: tomorrow
                    DatePickerDialog(activity, { _, year, month, day ->
                        date = LocalDate.of(year, month + 1, day).toString()
                    }, initial.year, initial.monthValue - 1, initial.dayOfMonth).apply {
                        datePicker.minDate = tomorrow.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                    }.show()
                }, enabled = !state.busy) { Text(date ?: words("设置有效期", "Set expiration")) }
                if (date != null) TextButton({ date = null }, enabled = !state.busy) { Text(words("不限期", "No expiry")) }
            }
        }
        OutlinedTextField(reason, { reason = it }, Modifier.fillMaxWidth(), enabled = !state.busy,
            label = { Text(words("管理原因", "Reason")) })
        PageStatus(state)
        Button({ confirm = true }, enabled = !state.busy && reason.isNotBlank()) { Text(title) }
    }
    if (confirm) {
        val summary = listOfNotNull(subject,
            if (selected == ModAction.Delete) words("论坛可能永久删除该主题及所有回复。", "The forum may permanently delete the thread and all replies.") else null,
            if (selected == ModAction.Highlight) words("颜色 $color", "Color $color") else null,
            if (selected == ModAction.Pin || selected == ModAction.Digest) words("${level} 级", "Level $level") else null,
            date, reason.trim()).joinToString("\n")
        ConfirmChange(title, summary, { confirm = false }) {
            val change = Moderation(selected, reason, level, color, date?.let(LocalDate::parse))
            state.run(work = { session.api.moderate(fid, tid, change) }) {
                Toast.makeText(activity, success, Toast.LENGTH_LONG).show()
                done()
            }
        }
    }
}
