package com.kidozh.discuzhub.hub

import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.kidozh.discuzhub.entities.ThreadDraft
import com.kidozh.discuzhub.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

class PollEditor(private val activity: AppCompatActivity, private val button: Button,
                 private val api: DiscuzApi, private val fid: Int, draft: ThreadDraft,
                 private val changed: Runnable) {
    private val zh = activity.resources.configuration.locales[0].language == "zh"
    private fun label(cn: String, en: String) = if (zh) cn else en
    private var choiceImage: ((Uri) -> Unit)? = null
    private val picker = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val callback = choiceImage
        choiceImage = null
        if (uri?.scheme != "content" || callback == null) return@registerForActivityResult
        try {
            activity.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            callback(uri)
        } catch (_: SecurityException) { errorMessage() }
    }
    private var poll = draft.editorData?.let { JSONObject(it).optString("poll") }
        ?.takeIf { it.isNotBlank() }?.let(PollPost::decode)

    init {
        button.visibility = View.VISIBLE
        refresh()
        button.setOnClickListener {
            button.isEnabled = false
            activity.lifecycleScope.launch {
                val rules = withContext(Dispatchers.IO) { runCatching { api.pollRules(fid).first }.getOrNull() }
                button.isEnabled = true
                if (activity.isFinishing) return@launch
                if (rules == null && poll == null) errorMessage()
                else dialog(rules)
            }
        }
    }

    private fun errorMessage() = Toast.makeText(activity, R.string.poll_unavailable, Toast.LENGTH_LONG).show()
    private fun refresh() {
        button.text = poll?.let { label("投票 · ", "Poll · ") + it.choices.size } ?: label("投票", "Poll")
    }

    fun hasPoll() = poll != null

    fun store(data: String): String {
        val saved = poll ?: return data
        return JSONObject(data).put("poll", saved.encode()).toString()
    }

    fun attach(request: Request) = poll?.let { api.applyPoll(activity.contentResolver, request, fid, it) } ?: request

    private fun dialog(rules: PollRules?) {
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (20 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding / 2, padding, 0)
        }
        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val rows = mutableListOf<() -> PollChoice>()
        val add = Button(activity).apply { text = label("添加选项", "Add option") }
        val max = rules?.max ?: 0
        fun row(old: PollChoice) {
            var image = old.image
            val line = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            val name = EditText(activity).apply {
                hint = label("选项", "Option")
                setSingleLine()
                setText(old.label)
            }
            val preview = ImageButton(activity).apply {
                contentDescription = label("选项图片", "Option image")
                setImageResource(R.drawable.ic_image_outlined_24px)
                visibility = if (rules?.key != null || image.isNotEmpty()) View.VISIBLE else View.GONE
            }
            fun updateImage() {
                if (image.isEmpty()) {
                    Glide.with(activity).clear(preview)
                    preview.setImageResource(R.drawable.ic_image_outlined_24px)
                } else Glide.with(activity).load(Uri.parse(image)).centerCrop().error(R.drawable.ic_post_status_warned_24px).into(preview)
            }
            updateImage()
            preview.setOnClickListener {
                if (image.isNotEmpty()) {
                    MaterialAlertDialogBuilder(activity).setMessage(label("移除选项图片？", "Remove image?"))
                        .setPositiveButton(android.R.string.ok) { _, _ -> image = ""; updateImage() }
                        .setNegativeButton(android.R.string.cancel, null).show()
                } else if (rules?.key != null) {
                    choiceImage = { image = it.toString(); updateImage() }
                    picker.launch(arrayOf("image/jpeg", "image/png", "image/gif", "image/webp"))
                }
            }
            val read = { PollChoice(name.text.toString().trim(), image) }
            rows.add(read)
            val remove = ImageButton(activity).apply {
                contentDescription = label("删除选项", "Remove option")
                setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
                setOnClickListener {
                    rows.remove(read)
                    list.removeView(line)
                    add.isEnabled = rows.size < max
                }
            }
            val side = (48 * activity.resources.displayMetrics.density).toInt()
            line.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
            line.addView(preview, side, side)
            line.addView(remove, side, side)
            list.addView(line)
            add.isEnabled = rows.size < max
        }
        content.addView(TextView(activity).apply {
            text = if (rules == null) activity.getString(R.string.poll_unavailable)
            else label("最多 $max 项，每项 1–80 字，选项不可重复。", "Up to $max distinct options, 1–80 characters each.")
        })
        content.addView(list)
        (poll?.choices ?: List(2) { PollChoice("") }).forEach { row(it) }
        add.setOnClickListener { if (rows.size < max) row(PollChoice("")) }
        content.addView(add)
        fun number(caption: String, initial: Int) = EditText(activity).also {
            content.addView(TextView(activity).apply { text = caption })
            it.inputType = InputType.TYPE_CLASS_NUMBER
            it.setText(initial.toString())
            content.addView(it)
        }
        val votes = number(label("每人最多可选", "Choices per voter"), poll?.votes ?: 1)
        val days = number(label("有效天数，0 为不限", "Days open, 0 for no limit"), poll?.days ?: 0)
        val hidden = CheckBox(activity).apply {
            text = label("投票后才显示结果", "Show results only after voting")
            isChecked = poll?.hidden == true
        }
        val names = CheckBox(activity).apply {
            text = label("公开投票人", "Show voter names")
            isChecked = poll?.publicNames == true
        }
        content.addView(hidden)
        content.addView(names)
        val dialog = MaterialAlertDialogBuilder(activity).setTitle(label("投票设置", "Poll settings"))
            .setView(ScrollView(activity).apply { addView(content) })
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null)
        if (poll != null) dialog.setNeutralButton(label("移除投票", "Remove poll")) { _, _ ->
            poll = null
            refresh()
            changed.run()
        }
        val view = dialog.show()
        view.getButton(AlertDialog.BUTTON_POSITIVE).apply {
            isEnabled = rules != null
            setOnClickListener {
                val result = PollPost(rows.map { it() }, votes.text.toString().toIntOrNull() ?: 0,
                    days.text.toString().toIntOrNull() ?: -1, hidden.isChecked, names.isChecked)
                if (rules == null || !result.valid(rules)) {
                    Toast.makeText(activity, label("请检查选项、可选数量和有效天数（0–3650）",
                        "Check options, choices per voter and duration (0–3650 days)"), Toast.LENGTH_LONG).show()
                } else {
                    poll = result
                    refresh()
                    changed.run()
                    view.dismiss()
                }
            }
        }
    }
}
