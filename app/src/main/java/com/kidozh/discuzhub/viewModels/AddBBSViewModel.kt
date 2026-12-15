package com.kidozh.discuzhub.viewModels

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.kidozh.discuzhub.R
import com.kidozh.discuzhub.database.DiscuzDatabase
import com.kidozh.discuzhub.entities.Discuz
import com.kidozh.discuzhub.services.DiscuzApiService
import com.kidozh.discuzhub.utilities.ForumAddress
import com.kidozh.discuzhub.utilities.NetworkUtils
import kotlinx.coroutines.*
import retrofit2.awaitResponse

class AddBBSViewModel(private val app: Application) : AndroidViewModel(app) {
    val currentURLLiveData = MutableLiveData("")
    val errorTextLiveData = MutableLiveData<String>()
    val isLoadingLiveData = MutableLiveData(false)
    val verifiedBBS = MutableLiveData<Discuz>()
    private var pending: Job? = null

    fun updateInput(text: String) {
        if (text == currentURLLiveData.value) return
        pending?.cancel()
        isLoadingLiveData.value = false
        currentURLLiveData.value = text
    }

    fun verifyURL() {
        if (pending?.isActive == true) return
        val base = ForumAddress.base(currentURLLiveData.value.orEmpty())
        if (base == null) {
            errorTextLiveData.value = app.getString(R.string.bbs_base_url_invalid)
            return
        }
        pending = viewModelScope.launch {
            isLoadingLiveData.value = true
            try {
                val api = NetworkUtils.getRetrofitInstance(base, NetworkUtils.getPreferredClient(app))
                    .create(DiscuzApiService::class.java)
                val response = api.checkResult.awaitResponse()
                val result = response.body()
                if (result == null || result.siteName.isBlank()) {
                    errorTextLiveData.value = app.getString(R.string.check_result_incorrect_description)
                    return@launch
                }
                val site = result.toBBSInformation(base)
                withContext(Dispatchers.IO) {
                    val db = DiscuzDatabase.getInstance(app)
                    db.runInTransaction {
                        val dao = db.forumInformationDao
                        if (dao.getBBSInformationsByBaseURL(base).none { it.base_url.trimEnd('/') == base }) {
                            dao.insert(site)
                        }
                    }
                }
                verifiedBBS.value = site
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: com.fasterxml.jackson.core.JsonProcessingException) {
                errorTextLiveData.value = app.getString(R.string.check_result_incorrect_description)
            } catch (_: java.io.IOException) {
                errorTextLiveData.value = app.getString(R.string.discuz_network_failure_template)
            } catch (_: android.database.SQLException) {
                errorTextLiveData.value = app.getString(R.string.forum_save_failed)
            } finally {
                if (isActive) isLoadingLiveData.value = false
            }
        }
    }
}
