package com.kidozh.discuzhub.hub

import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import com.kidozh.discuzhub.R
import com.kidozh.discuzhub.results.SecureInfoResult
import okhttp3.FormBody
import java.nio.charset.Charset

/** The forum's per-request challenge is separate from a member's account recovery question. */
data class SecurityAnswer(val hash: String, val answer: String) {
    fun addTo(form: FormBody.Builder, charset: String) {
        val encoded = FormBody.Builder(runCatching { Charset.forName(charset) }.getOrDefault(Charsets.UTF_8))
            .add("secanswer", answer).build()
        form.add("secqaahash", hash).addEncoded("secanswer", encoded.encodedValue(0))
    }

    companion object {
        @JvmStatic
        fun prompt(activity: FragmentActivity, result: SecureInfoResult?, proceed: java.util.function.Consumer<SecurityAnswer?>) {
            val challenge = result?.secureVariables
            val question = challenge?.question.orEmpty().plain()
            if (challenge == null || question.isBlank()) {
                proceed.accept(null)
                return
            }
            val zh = activity.resources.configuration.locales[0].language == "zh"
            val input = EditText(activity).apply {
                hint = if (zh) "输入答案" else "Enter answer"
                isSingleLine = true
            }
            val dialog = AlertDialog.Builder(activity).setTitle(if (zh) "论坛安全问答" else "Forum verification")
                .setMessage(question).setView(input)
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok, null).show()
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val answer = input.text.toString().trim()
                if (answer.isEmpty()) input.error = activity.getString(R.string.field_required)
                else if (challenge.secHash.isBlank()) input.error = if (zh) "请刷新验证" else "Refresh verification"
                else {
                    dialog.dismiss()
                    proceed.accept(SecurityAnswer(challenge.secHash, answer))
                }
            }
        }
    }
}
