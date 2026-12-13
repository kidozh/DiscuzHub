package com.kidozh.discuzhub.works

import android.app.*
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.work.*
import com.kidozh.discuzhub.R
import com.kidozh.discuzhub.activities.ForumAlertActivity
import com.kidozh.discuzhub.database.DiscuzDatabase
import com.kidozh.discuzhub.database.UserDatabase
import com.kidozh.discuzhub.hub.*
import com.kidozh.discuzhub.utilities.NetworkUtils
import com.kidozh.discuzhub.utilities.UserPreferenceUtils
import org.json.JSONObject
import java.util.Calendar
import java.util.concurrent.TimeUnit
import java.util.concurrent.ConcurrentHashMap

data class Snapshot(val unread: Int, val counts: Map<Int, Int>) {
    fun changes(previous: Snapshot, replies: Boolean): List<Int> = counts.keys.filter { tid ->
        if (replies) counts.getValue(tid) > (previous.counts[tid] ?: Int.MAX_VALUE)
        else tid > (previous.counts.keys.maxOrNull() ?: 0)
    }
    fun encode(): String = JSONObject().put("unread", unread)
        .put("counts", JSONObject(counts.mapKeys { it.key.toString() })).toString()

    companion object {
        fun decode(value: String): Snapshot {
            val root = JSONObject(value)
            val map = root.getJSONObject("counts")
            return Snapshot(root.getInt("unread"), map.keys().asSequence().associate { it.toInt() to map.getInt(it) })
        }
    }
}

class ForumMonitor(context: Context, params: WorkerParameters) : Worker(context, params) {
    companion object {
        private const val CHANNEL = "forum_updates"
        private val running = ConcurrentHashMap.newKeySet<String>()

        fun foreground(context: Context) {
            // A private or local forum can be reachable without Android's internet validation.
            if (context.getSystemService(android.net.ConnectivityManager::class.java).activeNetwork == null) return
            val accounts = context.getSharedPreferences(CHANNEL, 0).all
            for ((key, value) in accounts) {
                if (value != true || !key.startsWith("monitor.")) continue
                val parts = key.split('.')
                if (parts.size != 3) continue
                val site = parts[1].toIntOrNull() ?: continue
                val user = parts[2].toIntOrNull() ?: continue
                val check = OneTimeWorkRequestBuilder<ForumMonitor>()
                    .setInputData(workDataOf("site" to site, "user" to user, "foreground" to true))
                    .build()
                WorkManager.getInstance(context).enqueueUniqueWork("$key.active", ExistingWorkPolicy.KEEP, check)
            }
        }
        private fun name(site: Int, user: Int) = "monitor.$site.$user"
        fun enabled(context: Context, site: Int, user: Int) =
            context.getSharedPreferences(CHANNEL, 0).getBoolean(name(site, user), false)

        fun configure(context: Context, site: Int, user: Int, enabled: Boolean) {
            val key = name(site, user)
            context.getSharedPreferences(CHANNEL, 0).edit().putBoolean(key, enabled).remove("$key.snapshot").apply()
            val wm = WorkManager.getInstance(context)
            if (!enabled) {
                wm.cancelUniqueWork(key)
                wm.cancelUniqueWork("$key.active")
                context.getSystemService(NotificationManager::class.java).cancel(key, 1)
                return
            }
            val request = PeriodicWorkRequestBuilder<ForumMonitor>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInputData(workDataOf("site" to site, "user" to user)).build()
            wm.enqueueUniquePeriodicWork(key, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, request)
        }
    }

    override fun doWork(): Result {
        val siteId = inputData.getInt("site", 0)
        val userId = inputData.getInt("user", 0)
        val key = name(siteId, userId)
        if (!running.add(key)) return Result.success()
        return try { checkAccount(siteId, userId, key) }
        finally { running.remove(key) }
    }

    private fun checkAccount(siteId: Int, userId: Int, key: String): Result {
        val context = applicationContext
        if (!enabled(context, siteId, userId)) return Result.success()
        if (UserPreferenceUtils.dontDisturbAtNight(context) && Calendar.getInstance().get(Calendar.HOUR_OF_DAY) !in 8..22)
            return Result.success()
        val site = DiscuzDatabase.getInstance(context).forumInformationDao.findSite(siteId)
        val user = if (userId == 0) null else UserDatabase.getInstance(context).getforumUserBriefInfoDao().getUserById(userId)
        if (site == null || (userId != 0 && user?.belongedBBSID != siteId)) {
            configure(context, siteId, userId, false)
            return Result.success()
        }
        val api = DiscuzApi(site, user?.uid, NetworkUtils.getPreferredClientWithCookieJarByUser(context, user))
        val prefs = context.getSharedPreferences(CHANNEL, 0)
        try {
            val current = if (user == null) {
                Snapshot(0, api.feed(Section.New, 1).associate { it.tid to 0 })
            } else {
                val vars = api.request("mythread", mapOf("page" to "1", "type" to "thread"))
                val notice = vars.optJSONObject("notice") ?: api.request("profile").optJSONObject("notice")
                Snapshot(notice?.optInt("newmypost") ?: 0, entries(Section.Mine, vars).associate { it.tid to it.replyCount })
            }
            if (isStopped || !enabled(context, siteId, userId)) return Result.success()
            val last = prefs.getString("$key.snapshot", null)?.let { runCatching { Snapshot.decode(it) }.getOrNull() }
            prefs.edit().putString("$key.snapshot", current.encode()).apply()
            if (last == null || !NotificationManagerCompat.from(context).areNotificationsEnabled()) return Result.success()
            val changed = current.changes(last, user != null)
            if (changed.isEmpty() && current.unread <= last.unread) return Result.success()
            val manager = context.getSystemService(NotificationManager::class.java)
            val zh = context.resources.configuration.locales[0].language == "zh"
            val label = if (zh) "论坛动态" else "Forum activity"
            manager.createNotificationChannel(NotificationChannel(CHANNEL, label, NotificationManager.IMPORTANCE_DEFAULT))
            val intent = Intent(context, ForumAlertActivity::class.java).apply {
                data = android.net.Uri.parse("discuzhub-alert://account/$siteId/$userId")
                putExtra("monitorSite", siteId)
                putExtra("monitorUser", userId)
                putExtra("monitorThread", changed.singleOrNull() ?: 0)
            }
            val open = PendingIntent.getActivity(context, key.hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val content = if (user == null) (if (zh) "有新主题" else "New threads")
                else (if (zh) "收到新的回复或互动" else "New replies or mentions")
            manager.notify(key, 1, Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification_task_24px).setContentTitle(site.site_name)
                .setContentText(content).setContentIntent(open).setAutoCancel(true).build())
        } catch (_: ExpiredSession) {
            return Result.success()
        } catch (_: Exception) {
            return if (!inputData.getBoolean("foreground", false) && runAttemptCount < 2) Result.retry() else Result.success()
        }
        return Result.success()
    }
}
