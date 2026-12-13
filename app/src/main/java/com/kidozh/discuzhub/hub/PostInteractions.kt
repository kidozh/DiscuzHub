package com.kidozh.discuzhub.hub

import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doOnTextChanged
import androidx.lifecycle.lifecycleScope
import com.kidozh.discuzhub.activities.BaseStatusActivity
import kotlinx.coroutines.*
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.IOException

internal fun DiscuzApi.requirePermission(field: String) {
    val info = try { request("forumindex") } catch (expired: ExpiredSession) {
        throw expired
    } catch (_: IOException) { return }
    val flag = info.optJSONObject("group")?.optString(field)
    if (flag == "0" || flag.equals("false", true)) throw IllegalAccessException(field)
}

internal fun offerMention(text: CharSequence, cursor: Int) = cursor in 1..text.length &&
    text[cursor - 1] == '@' && (cursor == 1 || text[cursor - 2] !in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_@.+-")

fun BaseStatusActivity.enableMentions(input: EditText) {
    val account = user ?: return
    val site = discuz ?: return
    val zh = resources.configuration.locales[0].language == "zh"
    var picking = false
    input.doOnTextChanged { text, start, before, count ->
        val cursor = start + 1
        if (picking || text == null || !input.hasFocus() || before != 0 || count != 1 || !offerMention(text, cursor))
            return@doOnTextChanged
        val original = text.toString()
        picking = true
        lifecycleScope.launch {
            try {
                val names = runInterruptible(Dispatchers.IO) {
                    val api = DiscuzApi(site, account.uid, client)
                    api.requirePermission("allowat")
                    api.friends().values.toTypedArray()
                }
                if (names.isEmpty() || input.text.toString() != original || !input.hasFocus()) return@launch
                AlertDialog.Builder(this@enableMentions).setTitle(if (zh) "提及好友" else "Mention a friend")
                    .setItems(names) { _, index ->
                        if (input.text.toString() == original && account == user && site == discuz) {
                            input.text.insert(cursor, names[index] + " ")
                            input.setSelection((cursor + names[index].length + 1).coerceAtMost(input.length()))
                        }
                    }.setNegativeButton(android.R.string.cancel, null).show()
            } catch (e: CancellationException) {
                throw e
            } catch (_: IllegalAccessException) {
                Toast.makeText(this@enableMentions, if (zh) "论坛未允许此账号提及好友" else "Mentions are disabled for this account", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(this@enableMentions, if (zh) "无法加载好友列表" else "Could not load friends", Toast.LENGTH_SHORT).show()
            } finally { picking = false }
        }
    }
}

internal fun DiscuzApi.report(tid: Int, pid: Int, fid: Int, reason: String) {
    require(uid != null && tid > 0 && pid > 0 && reason.isNotBlank() && encoding.newEncoder().canEncode(reason))
    val scope = request("viewthread", mapOf("tid" to "$tid", "viewpid" to "$pid"), 5)
    val thread = scope.getJSONObject("thread")
    val board = scope.optInt("fid", thread.optInt("fid"))
    val hash = scope.text("formhash")
    check(hash.isNotBlank() && thread.optInt("tid") == tid && board > 0 && (fid <= 0 || board == fid) &&
        scope.rows("postlist").any { it.optInt("tid") == tid && it.optInt("pid") == pid })
    val body = FormBody.Builder(encoding).add("formhash", hash).add("rtype", "post").add("rid", "$pid")
        .add("tid", "$tid").add("fid", "$board").add("message", reason.trim()).build()
    val query = "inajax=1&handlekey=miscreport120&reportsubmit=true"
    fun send(route: String): String {
        val post = Request.Builder().url(base.resolve(route)!!).post(body).build()
        return http.newCall(post).execute().use {
            check(it.isSuccessful)
            val response = checkNotNull(it.body)
            response.byteStream().bufferedReader(response.contentType()?.charset() ?: encoding).readText()
                .substringAfter("<![CDATA[").substringBefore("]]>").trim().trimStart('\uFEFF')
        }
    }
    fun code(data: String) = JSONObject(data).getJSONObject("Message").getString("messageval").substringBefore("//")
    when (code(send("api/mobile/index.php?version=5&module=report&$query"))) {
        "report_succeed" -> return
        "module_not_exists" -> Unit
        else -> throw IOException("Report rejected")
    }
    val receipt = send("misc.php?mod=report&$query")
    if (receipt.startsWith("{")) {
        check(code(receipt) == "report_succeed")
        return
    }
    val doc = Jsoup.parse(receipt)
    doc.checkChallenge()
    val success = Regex("""hideWindow\(['"]miscreport120['"]\);\s*showDialog\('(?:\\.|[^'\\])*',\s*'right',""")
    check(doc.selectFirst(".alert_error,#messagelogin") == null &&
        (doc.selectFirst("#messagetext.alert_right,.altw .alert_right") != null ||
            doc.select("script").any { success.containsMatchIn(it.data()) }))
}
