package com.kidozh.discuzhub.hub

import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.kidozh.discuzhub.entities.Discuz
import com.kidozh.discuzhub.entities.User
import com.kidozh.discuzhub.utilities.NetworkUtils
import kotlinx.coroutines.*
import java.util.Locale

internal fun FragmentActivity.chooseAlbum(site: Discuz, user: User, tid: Int) {
    val zh = Locale.getDefault().language == "zh"
    val api = DiscuzApi(site, user.uid, NetworkUtils.getPreferredClientWithCookieJarByUser(this, user))
    fun notify(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    fun error() = notify(if (zh) "请在论坛原站核对专辑权限和操作结果" else "Check the collection and your permissions on the forum site")
    lifecycleScope.launch {
        try {
            val picker = runInterruptible(Dispatchers.IO) { api.picker(tid) }
            val options = picker.choices.entries.toList()
            if (options.isEmpty()) {
                notify(if (zh) "暂无可加入的专辑" else "No available collections")
                return@launch
            }
            AlertDialog.Builder(this@chooseAlbum)
                .setTitle(if (zh) "加入淘帖专辑" else "Add to collection")
                .setItems(options.map { it.value }.toTypedArray()) { _, index ->
                    val target = options[index]
                    val input = EditText(this@chooseAlbum).apply { hint = if (zh) "推荐理由" else "Reason" }
                    AlertDialog.Builder(this@chooseAlbum).setTitle(target.value).setView(input)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            val reason = input.text.toString().trim()
                            lifecycleScope.launch {
                                try {
                                    runInterruptible(Dispatchers.IO) { api.addToAlbum(picker, target.key, reason) }
                                    notify(if (zh) "已加入专辑" else "Added to collection")
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) { error() }
                            }
                        }.show()
                }.show()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) { error() }
    }
}
