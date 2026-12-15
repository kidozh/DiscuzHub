package com.kidozh.discuzhub.hub

import com.fasterxml.jackson.core.JsonProcessingException
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.kidozh.discuzhub.results.LoginResult
import com.kidozh.discuzhub.results.MessageResult
import com.kidozh.discuzhub.services.DiscuzApiService
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

private val loginMapper by lazy { jacksonObjectMapper() }

private fun Response.loginBody(): LoginResult? {
    val json = body?.string()?.trim()?.removePrefix("\uFEFF") ?: return null
    if (!json.startsWith('{')) return null
    return try {
        loginMapper.readValue(json, LoginResult::class.java)
    } catch (_: JsonProcessingException) {
        null
    }
}

/** A blank login response isn't proof of success. Check the same site's session
 * with a read-only request, without redirecting or resubmitting credentials. */
internal fun forumLogin(base: String, source: OkHttpClient, fields: Map<String, String>): LoginResult? {
    val client = source.newBuilder().followRedirects(false).retryOnConnectionFailure(false).build()
    val root = (base.trimEnd('/') + "/").toHttpUrl()
    val api = root.resolve(DiscuzApiService.DISCUZ_API_PATH) ?: return null
    val data = FormBody.Builder().apply { fields.forEach { (key, value) -> add(key, value) } }.build()
    val request = Request.Builder().url("$api?version=4&module=login").post(data).build()
    val login = client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) return null
        val result = response.loginBody()
        val key = result?.message?.key?.substringBefore("//").orEmpty()
        if (key.isNotBlank() && key != "login_succeed") return result
        if (!result?.error.isNullOrBlank() || client.cookieJar.loadForRequest(root).isEmpty()) return null
        if (key == "login_succeed" && result != null && result.variables.member_uid > 0) {
            result.message?.key = key
            return result
        }
        if (response.headers("Set-Cookie").isEmpty()) return null
        result
    }
    val check = Request.Builder().url("$api?version=4&module=forumindex").build()
    return client.newCall(check).execute().use { response ->
        if (!response.isSuccessful || client.cookieJar.loadForRequest(root).isEmpty()) return null
        val result = response.loginBody() ?: return null
        val identity = result.variables
        if (result.message != null || result.error.isNotBlank() || identity.member_uid <= 0 ||
            identity.member_username.isBlank() || !identity.member_username.equals(fields["username"]?.trim(), true) ||
            (login != null && login.variables.member_uid > 0 && login.variables.member_uid != identity.member_uid)
        ) return null
        result.message = MessageResult().apply { key = "login_succeed" }
        result
    }
}
