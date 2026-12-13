package com.kidozh.discuzhub.hub

import android.Manifest
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.SystemClock
import android.view.View
import android.widget.Button
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.kidozh.discuzhub.R
import com.kidozh.discuzhub.entities.ThreadDraft
import com.kidozh.discuzhub.results.PostParameterResult.AllowPermission
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File

internal fun voiceCapacity(permission: AllowPermission?): Int {
    if (permission == null || permission.uploadHash.isBlank()) return 0
    val remaining = permission.remainedAttachment
    val count = remaining?.count ?: -1
    if (count == 0 || count < -1) return 0
    val limits = listOf(permission.uploadSize.m4a.toLong(), remaining?.size ?: -1L)
    if (limits.any { it == 0L || it < -1 }) return 0
    return minOf(300000L, limits.filter { it > 0 }.minOrNull() ?: Long.MAX_VALUE).toInt()
}

internal fun voiceSeconds(limit: Int) = ((limit - 4096) / 4000).coerceIn(0, 60)

/** Only the explicit Send action transfers a recording to the forum. */
class VoiceNote(
    private val activity: AppCompatActivity, private val button: Button,
    private val draft: ThreadDraft, private val changed: Runnable
) : DefaultLifecycleObserver {
    private var limit = 0
    private var recording: MediaRecorder? = null
    private var prompt: AlertDialog? = null
    private var player: MediaPlayer? = null
    private var temp: File? = null
    private var started = 0L
    private val end = Runnable { finishRecording() }
    private val permission = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it && voiceSeconds(limit) > 0) record() else unavailable()
    }

    init {
        activity.lifecycle.addObserver(this)
        button.setOnClickListener {
            if (draft.voiceClip == null) {
                MaterialAlertDialogBuilder(activity).setTitle(R.string.voice_action)
                    .setMessage(activity.getString(R.string.voice_record, voiceSeconds(limit)))
                    .setPositiveButton(android.R.string.ok) { _, _ -> permission.launch(Manifest.permission.RECORD_AUDIO) }
                    .setNegativeButton(android.R.string.cancel, null).show()
            } else preview()
        }
        refresh()
    }

    fun update(settings: AllowPermission?) {
        limit = voiceCapacity(settings)
        refresh()
    }

    private fun refresh() {
        button.visibility = if (draft.voiceClip != null || voiceSeconds(limit) > 0) View.VISIBLE else View.GONE
        button.setText(if (draft.voiceClip == null) R.string.voice_action else R.string.voice_play)
    }

    private fun unavailable() = Toast.makeText(activity, R.string.voice_unavailable, Toast.LENGTH_LONG).show()

    @Suppress("DEPRECATION")
    private fun record() {
        if (recording != null || draft.voiceClip != null) return
        try {
            val file = File.createTempFile("record-", ".m4a", activity.cacheDir)
            temp = file
            val recorder = if (android.os.Build.VERSION.SDK_INT >= 31) MediaRecorder(activity) else MediaRecorder()
            recording = recorder
            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioChannels(1)
                setAudioSamplingRate(16000)
                setAudioEncodingBitRate(32000)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            started = SystemClock.elapsedRealtime()
            button.postDelayed(end, voiceSeconds(limit) * 1000L)
            prompt = MaterialAlertDialogBuilder(activity)
                .setTitle(activity.getString(R.string.voice_record, voiceSeconds(limit)))
                .setPositiveButton(R.string.voice_stop) { _, _ -> finishRecording() }
                .setNegativeButton(android.R.string.cancel) { _, _ -> discard() }
                .setOnCancelListener { discard() }.show()
        } catch (_: Exception) { discard(); unavailable() }
    }

    private fun finishRecording() {
        val recorder = recording ?: return
        try {
            recorder.stop()
            val file = requireNotNull(temp)
            require(SystemClock.elapsedRealtime() - started >= 950 && file.length() in 1..limit.toLong())
            draft.voiceClip = file.readBytes()
            changed.run()
            refresh()
        } catch (_: Exception) { unavailable() }
        finally { discard() }
    }

    private fun preview() {
        val clip = draft.voiceClip ?: return
        prompt = MaterialAlertDialogBuilder(activity).setTitle(R.string.voice_message)
            .setPositiveButton(R.string.voice_play, null)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.voice_remove) { _, _ ->
                draft.voiceClip = null
                changed.run()
                refresh()
            }.setOnDismissListener { releaseAudio() }.show().also { dialog ->
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    releaseAudio()
                    try {
                        val file = File.createTempFile("preview-", ".m4a", activity.cacheDir)
                        temp = file
                        file.writeBytes(clip)
                        val audio = MediaPlayer()
                        player = audio
                        audio.setDataSource(file.absolutePath)
                        audio.setOnCompletionListener { releaseAudio() }
                        audio.prepare()
                        audio.start()
                    } catch (_: Exception) { releaseAudio(); unavailable() }
                }
            }
    }

    private fun releaseAudio() {
        button.removeCallbacks(end)
        recording?.release()
        recording = null
        player?.release()
        player = null
        temp?.delete()
        temp = null
    }

    private fun discard() {
        releaseAudio()
        prompt?.dismiss()
        prompt = null
    }

    override fun onStop(owner: LifecycleOwner) = discard()

    companion object {
        /** Executed on the publishing worker, after forum permission and security prompts. */
        @JvmStatic fun attach(request: Request, client: OkHttpClient, url: String, uid: Int,
                              settings: AllowPermission, clip: ByteArray): Request {
            require(clip.size in 1..voiceCapacity(settings))
            val aid = EditorUpload.upload(client, url, uid, settings.uploadHash,
                "discuzhub-voice-${System.currentTimeMillis()}.m4a", clip.toRequestBody("audio/mp4".toMediaType()))
            val prior = request.body as FormBody
            val form = FormBody.Builder()
            repeat(prior.size) {
                val tag = if (prior.name(it) == "message") "%0A%5Battach%5D$aid%5B%2Fattach%5D" else ""
                form.addEncoded(prior.encodedName(it), prior.encodedValue(it) + tag)
            }
            form.add("attachnew[$aid][description]", "")
            return request.newBuilder().post(form.build()).build()
        }
    }
}
