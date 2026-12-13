package com.kidozh.discuzhub.hub

import android.content.Context
import android.widget.Toast
import androidx.work.*
import com.kidozh.discuzhub.R
import com.kidozh.discuzhub.activities.BaseStatusActivity
import com.kidozh.discuzhub.database.DiscuzDatabase
import com.kidozh.discuzhub.database.UserDatabase
import com.kidozh.discuzhub.entities.Discuz
import com.kidozh.discuzhub.entities.Post
import com.kidozh.discuzhub.entities.User
import com.kidozh.discuzhub.utilities.NetworkUtils
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

internal fun safeFilename(name: String): String {
    val clean = name.substringAfterLast('/').substringAfterLast('\\')
        .filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }
        .trim(' ', '.').takeLast(72)
    return clean.ifBlank { "attachment" }
}

internal fun attachmentUrl(base: HttpUrl, token: String?, prefix: String?, file: String?): HttpUrl? {
    if (!token.isNullOrBlank()) return base.resolve("forum.php")!!.newBuilder()
        .addQueryParameter("mod", "attachment").addQueryParameter("aid", token).build()
    if (file.isNullOrBlank()) return null
    return base.resolve(prefix.orEmpty() + file)?.takeIf { it.username.isEmpty() && it.password.isEmpty() }
}

fun previewUrl(site: Discuz, item: Post.Attachment): String? =
    attachmentUrl((site.base_url.trimEnd('/') + "/").toHttpUrl(), item.aidEncode, item.url, item.attachment)?.toString()

internal data class DownloadRef(val tid: Int, val pid: Int, val aid: Int, val name: String) {
    init { require(tid > 0 && pid > 0 && aid > 0 && safeFilename(name) == name) }
    val id get() = "$tid-$pid-$aid"
    fun encode(): String = JSONObject().put("tid", tid).put("pid", pid).put("aid", aid).put("name", name).toString()
    companion object {
        fun decode(raw: String) = JSONObject(raw).let {
            DownloadRef(it.getInt("tid"), it.getInt("pid"), it.getInt("aid"), it.getString("name"))
        }
    }
}

// Refresh temporary credentials from the original floor. Signed URLs never enter the history or WorkManager.
internal fun DiscuzApi.reloadFile(ref: DownloadRef): HttpUrl {
    val result = request("viewthread", mapOf("tid" to "${ref.tid}", "viewpid" to "${ref.pid}"), 5)
    check(result.optInt("member_uid", -1) == (uid ?: 0) && result.getJSONObject("thread").getInt("tid") == ref.tid)
    val post = result.rows("postlist").single { it.getInt("pid") == ref.pid && it.getInt("tid") == ref.tid }
    val file = post.rows("attachments").single { it.optInt("aid") == ref.aid }
    check(file.optInt("pid", ref.pid) == ref.pid && file.optInt("tid", ref.tid) == ref.tid)
    check(file.optInt("price") <= 0 || file.optString("payed") in setOf("true", "1"))
    check(safeFilename(file.text("filename")) == ref.name)
    return checkNotNull(attachmentUrl(base, file.optString("aidencode", ""), file.optString("url", ""), file.optString("attachment", "")))
}

internal class DownloadStore(private val context: Context, private val site: Discuz, private val user: User?) {
    val tag = "files-${site.id}-${user?.id ?: 0}-${user?.uid ?: 0}-" +
        UUID.nameUUIDFromBytes(site.base_url.toByteArray())
    val history = context.getSharedPreferences(tag, Context.MODE_PRIVATE)
    fun target(ref: DownloadRef) = File(context.filesDir, "attachments/$tag/${ref.id}/${ref.name}")
    fun enqueue(ref: DownloadRef) {
        val job = OneTimeWorkRequestBuilder<AttachmentTransfer>().addTag(tag).addTag("${tag}:${ref.id}")
            .setInputData(workDataOf("site" to site.id, "account" to (user?.id ?: 0),
                "scope" to tag, "ref" to ref.encode())).build()
        history.edit().putString(ref.id, ref.encode()).putLong("time.${ref.id}", System.currentTimeMillis()).apply()
        WorkManager.getInstance(context).enqueueUniqueWork("$tag:${ref.id}", ExistingWorkPolicy.KEEP, job)
    }
    fun remove(ref: DownloadRef) {
        target(ref).delete()
        history.edit().remove(ref.id).remove("time.${ref.id}").apply()
    }
}

fun queueAttachment(activity: BaseStatusActivity, item: Post.Attachment) {
    val site = activity.discuz ?: return
    val ok = runCatching {
        check(item.price <= 0 || item.payed)
        DownloadStore(activity, site, activity.user).enqueue(DownloadRef(item.tid, item.pid, item.aid,
            safeFilename(item.filename.orEmpty().plain())))
    }.isSuccess
    Toast.makeText(activity, if (ok) R.string.bbs_downloading_attachment else R.string.bbs_downloading_attachment_failed,
        Toast.LENGTH_LONG).show()
}

class AttachmentTransfer(context: Context, params: WorkerParameters) : Worker(context, params) {
    @Volatile private var active: Call? = null
    override fun onStopped() { active?.cancel() }

    override fun doWork(): Result = try {
        val context = applicationContext
        val siteId = inputData.getInt("site", 0)
        val account = inputData.getInt("account", 0)
        val site = checkNotNull(DiscuzDatabase.getInstance(context).forumInformationDao.findSite(siteId))
        val user = if (account == 0) null else checkNotNull(UserDatabase.getInstance(context)
            .getforumUserBriefInfoDao().getUserById(account)).also { check(it.belongedBBSID == siteId) }
        val store = DownloadStore(context, site, user)
        check(store.tag == inputData.getString("scope"))
        val ref = DownloadRef.decode(checkNotNull(inputData.getString("ref")))
        check(store.history.getString(ref.id, null)?.let(DownloadRef::decode) == ref)
        val api = DiscuzApi(site, user?.uid, NetworkUtils.getPreferredClientWithCookieJarByUser(context, user))
        val url = api.reloadFile(ref)
        val destination = store.target(ref)
        destination.parentFile!!.mkdirs()
        val temp = File(destination.parentFile, ".$id.part")
        try {
            transfer(api, url, temp)
            check(!isStopped && temp.renameTo(destination))
        } finally { temp.delete() }
        Result.success()
    } catch (_: Exception) { Result.failure() }

    private fun transfer(api: DiscuzApi, initial: HttpUrl, temp: File) {
        var url = initial
        val external = OkHttpClient.Builder().followRedirects(false).retryOnConnectionFailure(false).build()
        repeat(5) {
            check(!isStopped && url.username.isEmpty() && url.password.isEmpty())
            val local = url.host == api.base.host && url.scheme == api.base.scheme && url.port == api.base.port
            check(local || url.isHttps)
            val client = if (local) api.http else external
            val call = client.newCall(Request.Builder().url(url).build())
            active = call
            call.execute().use { response ->
                if (response.isRedirect) {
                    url = checkNotNull(url.resolve(checkNotNull(response.header("Location"))))
                    return@repeat
                }
                check(response.code == 200)
                val body = checkNotNull(response.body)
                val type = body.contentType()?.subtype
                check(type !in setOf("html", "xhtml+xml", "json", "xml"))
                val expected = body.contentLength()
                var received = 0L
                var last = 0L
                body.byteStream().use { stream ->
                    temp.outputStream().buffered().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            check(!isStopped)
                            val amount = stream.read(buffer)
                            if (amount < 0) break
                            out.write(buffer, 0, amount)
                            received += amount
                            val now = android.os.SystemClock.elapsedRealtime()
                            if (now - last > 500) {
                                setProgressAsync(workDataOf("bytes" to received, "total" to expected))
                                last = now
                            }
                        }
                    }
                }
                check(received > 0 && (expected < 0 || received == expected))
                return
            }
        }
        throw IOException("Too many redirects")
    }
}
