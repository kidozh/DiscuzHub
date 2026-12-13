package com.kidozh.discuzhub

import android.app.Application
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.kidozh.discuzhub.works.ForumMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DiscuzHubApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val owner = ProcessLifecycleOwner.get()
        owner.lifecycleScope.launch {
            owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    withContext(Dispatchers.IO) { ForumMonitor.foreground(this@DiscuzHubApplication) }
                    delay(60_000)
                }
            }
        }
    }
}
