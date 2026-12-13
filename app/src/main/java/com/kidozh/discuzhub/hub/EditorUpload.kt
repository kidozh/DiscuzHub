package com.kidozh.discuzhub.hub

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.viewModelScope
import com.kidozh.discuzhub.R
import com.kidozh.discuzhub.entities.UploadAttachment
import com.kidozh.discuzhub.viewModels.PostThreadViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okio.BufferedSink
import okio.source

object EditorUpload {
    private val image = Regex("""\[attachimg]([1-9][0-9]{0,9})\[/attachimg]""", RegexOption.IGNORE_CASE)
    @JvmStatic fun imageIds(text: String) = image.findAll(text).map { it.groupValues[1] }.distinct().toList()

    fun upload(client: OkHttpClient, url: String, uid: Int, hash: String, name: String, body: RequestBody): Int {
        require(uid > 0 && hash.isNotBlank())
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("Filedata", safeFilename(name), body)
            .addFormDataPart("uid", uid.toString()).addFormDataPart("hash", hash).build()
        val request = Request.Builder().url(url).post(form).build()
        return client.newCall(request).execute().use { response ->
            check(response.isSuccessful)
            val aid = response.body?.string()?.trim()?.toIntOrNull()
            require(aid != null && aid > 0)
            aid
        }
    }

    @JvmStatic fun attach(model: PostThreadViewModel, client: OkHttpClient, url: String, uid: Int, hash: String, uri: Uri) {
        if (model.isUploadingAttachmentLiveData.value == true || uri.scheme != "content") return
        model.isUploadingAttachmentLiveData.value = true
        model.viewModelScope.launch {
            val app = model.getApplication<Application>()
            try {
                val attachment = withContext(Dispatchers.IO) {
                    val resolver = app.contentResolver
                    val name = safeFilename(resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "attachment")
                    val type = resolver.getType(uri)?.toMediaTypeOrNull()
                    val size = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                    val body = object : RequestBody() {
                        override fun contentType() = type
                        override fun contentLength() = size
                        override fun isOneShot() = true
                        override fun writeTo(sink: BufferedSink) {
                            requireNotNull(resolver.openInputStream(uri)).source().use { sink.writeAll(it) }
                        }
                    }
                    UploadAttachment(upload(client, url, uid, hash, name, body), name)
                }
                model.uploadAttachmentListLiveData.value = model.uploadAttachmentListLiveData.value.orEmpty() + attachment
            } catch (e: Exception) {
                model.uploadAttachmentErrorStringLiveData.value = app.getString(R.string.bbs_thread_upload_files_failed)
            } finally {
                model.isUploadingAttachmentLiveData.value = false
            }
        }
    }
}
