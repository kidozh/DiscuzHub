package com.kidozh.discuzhub.hub

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.fasterxml.jackson.databind.ObjectMapper
import com.kidozh.discuzhub.R
import com.kidozh.discuzhub.activities.PublishActivity
import com.kidozh.discuzhub.database.ThreadDraftDatabase
import com.kidozh.discuzhub.entities.*
import com.kidozh.discuzhub.utilities.ConstUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date
import java.util.concurrent.Executors

/** Only the fields needed to reconstruct the form, never session cookies or upload credentials. */
object EditorDrafts {
    private val json = ObjectMapper()
    private val writer = Executors.newSingleThreadExecutor()

    @JvmStatic fun encode(post: Post?, files: List<UploadAttachment>, typeId: String?): String {
        val root = json.createObjectNode()
        if (post != null && post.pid > 0) root.putObject("quote")
            .put("pid", post.pid).put("author", post.author).put("time", post.publishAt.time)
            .put("text", post.message.take(300))
        if (!typeId.isNullOrBlank()) root.put("type", typeId)
        val list = root.putArray("files")
        files.distinctBy { it.aid }.filter { it.aid > 0 }.forEach {
            list.addObject().put("aid", it.aid).put("name", it.fileName).put("description", it.description)
        }
        return root.toString()
    }

    private fun data(draft: ThreadDraft) = json.readTree(draft.editorData ?: "{}")

    @JvmStatic fun files(draft: ThreadDraft) = data(draft).path("files").mapTo(arrayListOf()) {
        UploadAttachment(it.path("aid").asInt(), it.path("name").asText(), it.path("description").asText())
    }.apply { removeAll { it.aid <= 0 } }

    @JvmStatic fun category(draft: ThreadDraft): String? = data(draft).path("type").asText(null)

    fun quote(draft: ThreadDraft): Post? {
        val target = draft.replyTid ?: return null
        val item = data(draft).get("quote") ?: return null
        return Post().apply {
            tid = target
            pid = item.path("pid").asInt()
            require(pid > 0)
            author = item.path("author").asText()
            message = item.path("text").asText()
            publishAt = Date(item.path("time").asLong())
        }
    }

    @JvmStatic fun open(activity: AppCompatActivity, site: Discuz, user: User?, id: Int) {
        activity.lifecycleScope.launch {
            val draft = withContext(Dispatchers.IO) {
                ThreadDraftDatabase.getInstance(activity.applicationContext).getbbsThreadDraftDao()
                    .find(site.id, user?.uid ?: 0, id)
            }
            val intent = runCatching {
                requireNotNull(draft)
                files(draft)
                Intent(activity, PublishActivity::class.java).apply {
                    putExtra(ConstUtils.PASS_BBS_ENTITY_KEY, site)
                    putExtra(ConstUtils.PASS_BBS_USER_KEY, user)
                    putExtra(ConstUtils.PASS_THREAD_DRAFT_KEY, draft)
                    putExtra("fid", draft.fid)
                    putExtra("fid_name", draft.forumName)
                    val target = draft.replyTid
                    if (target == null) putExtra(ConstUtils.PASS_POST_TYPE, ConstUtils.TYPE_POST_DRAFT)
                    else {
                        require(target > 0)
                        putExtra(ConstUtils.PASS_POST_TYPE, ConstUtils.TYPE_POST_REPLY)
                        putExtra("tid", target)
                        putExtra(ConstUtils.PASS_REPLY_POST, quote(draft))
                    }
                }
            }.getOrNull()
            if (intent != null) activity.startActivity(intent)
            else Toast.makeText(activity, R.string.draft_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    // A single writer owns ID assignment. Rapid edits to a new draft must not create duplicate rows.
    @JvmStatic fun save(activity: AppCompatActivity, draft: ThreadDraft, callback: java.util.function.Consumer<Boolean>) {
        val context = activity.applicationContext
        val snapshot = ThreadDraft(draft.subject, draft.content, draft.lastUpdateAt, draft.belongBBSId,
            draft.fid, draft.forumName, draft.typeid, draft.typeName, draft.apiString).apply {
            ownerUid = draft.ownerUid
            replyTid = draft.replyTid
            editorData = draft.editorData
            voiceClip = draft.voiceClip
            password = draft.password
            freeMessage = draft.freeMessage
        }
        writer.execute {
            val ok = runCatching {
                snapshot.id = draft.id
                draft.id = ThreadDraftDatabase.getInstance(context).getbbsThreadDraftDao().insert(snapshot).toInt()
                draft.id > 0
            }.getOrDefault(false)
            Handler(Looper.getMainLooper()).post {
                if (!activity.isDestroyed && !activity.isFinishing) callback.accept(ok)
            }
        }
    }

    @JvmStatic fun remove(activity: AppCompatActivity, draft: ThreadDraft) {
        val context = activity.applicationContext
        writer.execute {
            if (draft.id > 0) ThreadDraftDatabase.getInstance(context).getbbsThreadDraftDao().delete(draft)
        }
    }
}
