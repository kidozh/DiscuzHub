package com.kidozh.discuzhub.hub

import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.kidozh.discuzhub.entities.Discuz
import com.kidozh.discuzhub.entities.User
import com.kidozh.discuzhub.utilities.NetworkUtils
import kotlinx.coroutines.*
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale

data class NoticeState(val enabled: Boolean, val hash: String) {
    companion object {
        fun read(data: JSONObject, tid: Int, uid: Int): NoticeState {
            val thread = data.getJSONObject("thread")
            val hash = data.optString("formhash")
            require(uid > 0 && tid > 0 && data.optInt("member_uid") == uid &&
                thread.optInt("tid") == tid && thread.optInt("authorid") == uid &&
                thread.getInt("displayorder") >= 0 && hash.isNotBlank() && !data.isNull("formhash"))
            return NoticeState(thread.getInt("status") and 32 != 0, hash)
        }
    }
}

internal class ThreadNotices(private val account: User, site: Discuz, private val tid: Int, client: OkHttpClient) {
    private val http = client.newBuilder().followRedirects(false).retryOnConnectionFailure(false).build()
    private val api = DiscuzApi(site, account.uid, http)

    fun read() = NoticeState.read(api.request("viewthread", mapOf("tid" to "$tid", "ppp" to "1"), 5), tid, account.uid)

    fun set(enable: Boolean) {
        val before = read()
        if (before.enabled == enable) return
        val url = api.base.newBuilder().addPathSegments("api/mobile/index.php")
            .addQueryParameter("module", "forummisc").addQueryParameter("version", "4")
            .addQueryParameter("tid", "$tid").addQueryParameter("action", "replynotice")
            .addQueryParameter("op", if (enable) "receive" else "ignore")
            .addQueryParameter("t", "output").build()
        val body = FormBody.Builder().add("formhash", before.hash).build()
        http.newCall(Request.Builder().url(url).post(body).build()).execute().use {
            check(it.isSuccessful)
            val message = JSONObject(it.body!!.string()).getJSONObject("Message").getString("messageval")
            check(message.substringBefore("//") == "replynotice_success_" + if (enable) "1" else "0")
        }
        check(read().enabled == enable)
    }
}

internal fun FragmentActivity.changeNotices(site: Discuz, account: User, tid: Int) {
    val zh = Locale.getDefault().language == "zh"
    val notices = ThreadNotices(account, site, tid, NetworkUtils.getPreferredClientWithCookieJarByUser(this, account))
    fun operation(change: Boolean? = null): Job = lifecycleScope.launch {
        try {
            if (change == null) {
                val active = withContext(Dispatchers.IO) { notices.read().enabled }
                val prompt = if (active) (if (zh) "关闭本主题的回帖提醒？" else "Turn off reply alerts?")
                    else (if (zh) "开启本主题的回帖提醒？" else "Turn on reply alerts?")
                AlertDialog.Builder(this@changeNotices).setTitle(prompt)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok) { _, _ -> operation(!active) }.show()
            } else {
                withContext(Dispatchers.IO) { notices.set(change) }
                Toast.makeText(this@changeNotices, if (zh) "回帖提醒已更新" else "Reply alerts updated", Toast.LENGTH_SHORT).show()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Toast.makeText(this@changeNotices, if (zh) "无法确认提醒状态，请在原站核对" else "Check the alert setting on the forum website", Toast.LENGTH_LONG).show()
        }
    }
    operation()
}
