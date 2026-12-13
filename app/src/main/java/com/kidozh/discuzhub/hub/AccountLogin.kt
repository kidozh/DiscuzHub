package com.kidozh.discuzhub.hub

import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import android.widget.Toast
import com.franmontiel.persistentcookiejar.persistence.SharedPrefsCookiePersistor
import com.kidozh.discuzhub.R
import com.kidozh.discuzhub.database.DiscuzDatabase
import com.kidozh.discuzhub.database.UserDatabase
import com.kidozh.discuzhub.entities.Discuz
import com.kidozh.discuzhub.entities.User
import com.kidozh.discuzhub.utilities.NetworkUtils
import kotlinx.coroutines.*
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

fun FragmentActivity.finishLogin(site: Discuz?, base: String, user: User, client: OkHttpClient, url: HttpUrl) {
    lifecycleScope.launch {
        try {
            withContext(Dispatchers.IO) {
                require(user.uid > 0)
                val target = site ?: DiscuzDatabase.getInstance(applicationContext).forumInformationDao
                    .getBBSInformationsByBaseURL(base).single { it.base_url.trimEnd('/') == base.trimEnd('/') }
                val origin = (target.base_url.trimEnd('/') + "/").toHttpUrl()
                require(url.scheme == origin.scheme && url.host == origin.host && url.port == origin.port)
                val cookies = client.cookieJar.loadForRequest(url)
                require(cookies.isNotEmpty())
                val dao = UserDatabase.getInstance(applicationContext).getforumUserBriefInfoDao()
                val existing = dao.getFirstUserByDiscuzIdAndUid(target.id, user.uid)
                user.belongedBBSID = target.id
                user.id = existing?.id ?: 0
                user.position = existing?.position ?: 0
                user.id = dao.insert(user).toInt()
                NetworkUtils.clearUserCookieInfo(applicationContext, user)
                val storage = getSharedPreferences(NetworkUtils.getSharedPreferenceNameByUser(user), 0)
                SharedPrefsCookiePersistor(storage).saveAll(cookies)
                getSharedPreferences("hub", 0).edit().putInt("account.${target.id}", user.id)
                    .putInt("login.${target.id}", user.id).apply()
            }
            finishAfterTransition()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Toast.makeText(this@finishLogin, R.string.bbs_login_user_null, Toast.LENGTH_LONG).show()
        }
    }
}
