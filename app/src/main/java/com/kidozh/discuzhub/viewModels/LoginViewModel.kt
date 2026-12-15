package com.kidozh.discuzhub.viewModels

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import com.kidozh.discuzhub.R
import com.kidozh.discuzhub.entities.Discuz
import com.kidozh.discuzhub.entities.ErrorMessage
import com.kidozh.discuzhub.results.LoginResult
import com.kidozh.discuzhub.results.SecureInfoResult
import com.kidozh.discuzhub.services.DiscuzApiService
import com.kidozh.discuzhub.utilities.NetworkUtils
import okhttp3.OkHttpClient
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import androidx.lifecycle.viewModelScope
import com.kidozh.discuzhub.hub.forumLogin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

class LoginViewModel(application: Application) : AndroidViewModel(application) {
    val secureInfoResultMutableLiveData = MutableLiveData<SecureInfoResult?>()
    val loginResultMutableLiveData = MutableLiveData<LoginResult?>()
    val errorMessage = MutableLiveData<ErrorMessage?>()
    val pending = MutableLiveData(false)
    private lateinit var site: Discuz
    private lateinit var client: OkHttpClient
    private lateinit var service: DiscuzApiService

    fun configure(bbs: Discuz): OkHttpClient {
        if (!::client.isInitialized) {
            site = bbs
            client = NetworkUtils.getPreferredClientWithCookieJar(getApplication())
            service = NetworkUtils.getRetrofitInstance(site.base_url, client).create(DiscuzApiService::class.java)
            loadSecureInfo()
        }
        return client
    }

    private fun invalidResponse() {
        val app = getApplication<Application>()
        errorMessage.value = ErrorMessage(app.getString(R.string.bbs_login), app.getString(R.string.login_unknown_response))
    }

    fun loadSecureInfo(){
        val call = service.secureResult("login")
        call.enqueue(object : Callback<SecureInfoResult> {
            override fun onResponse(call: Call<SecureInfoResult>, response: Response<SecureInfoResult>) {
                if (response.isSuccessful) {
                    val result = response.body()
                    if (result == null) invalidResponse() else secureInfoResultMutableLiveData.value = result
                } else {
                    errorMessage.postValue(ErrorMessage(response.code().toString(),
                            getApplication<Application>().getString(R.string.discuz_network_unsuccessful, response.message())))
                }
            }

            override fun onFailure(call: Call<SecureInfoResult>, t: Throwable) {
                if (!call.isCanceled) invalidResponse()
            }
        })
    }

    fun login(account:String, password:String,
              securityQuestionId: Int, securityAnswer: String,
              securityHash:String?, captcha:String, challenge: com.kidozh.discuzhub.hub.SecurityAnswer? = null) {
        if (pending.value == true) return
        pending.value = true
        val options:HashMap<String,String> = hashMapOf(
                "loginfield" to "username",
                "username" to account,
                "password" to password,
                "loginsubmit" to "yes",
                "cookietime" to "2592000"

        )
        if(securityQuestionId !=0){
            options["questionid"] = securityQuestionId.toString()
            options["answer"] = securityAnswer
        }

        if (challenge != null) {
            options["secqaahash"] = challenge.hash
            options["secanswer"] = challenge.answer
        }
        if(!securityHash.isNullOrBlank()){
            options["seccodehash"] = securityHash
            options["seccodemodid"] = "member::logging"
            options["seccodeverify"] = captcha
        }

        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { forumLogin(site.base_url, client, options) }
                if (result == null) invalidResponse() else loginResultMutableLiveData.value = result
            } catch (_: IOException) {
                val app = getApplication<Application>()
                errorMessage.value = ErrorMessage(app.getString(R.string.bbs_login),
                    app.getString(R.string.discuz_network_failure_template))
            } finally {
                pending.value = false
            }
        }
    }
}
