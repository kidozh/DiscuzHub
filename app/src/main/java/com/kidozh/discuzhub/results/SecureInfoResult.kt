package com.kidozh.discuzhub.results

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@JsonIgnoreProperties(ignoreUnknown = true)
class SecureInfoResult : BaseResult() {
    @JvmField
    @JsonProperty("Variables")
    var secureVariables: SecureVariables? = null

    class SecureVariables : VariableResults() {
        @JvmField
        @JsonProperty("sechash")
        var secHash: String = ""

        @JsonProperty("secqaa")
        var question: String? = null

        @JvmField
        @JsonProperty("seccode")
        var secCodeURL: String = ""
    }

    fun captchaUrl(baseUrl: String): String? {
        val data = secureVariables ?: return null
        if (data.secHash.isBlank() || data.secCodeURL.isBlank()) return null
        val base = (baseUrl.trimEnd('/') + "/").toHttpUrlOrNull() ?: return null
        val captcha = base.resolve(data.secCodeURL) ?: return null
        if (captcha.host != base.host || captcha.port != base.port || captcha.scheme != base.scheme) return null
        return captcha.toString()
    }
}