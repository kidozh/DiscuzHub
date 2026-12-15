package com.kidozh.discuzhub.hub

import android.view.Menu
import androidx.fragment.app.FragmentActivity
import com.kidozh.discuzhub.activities.BaseStatusActivity

// Local notifications are shared. F-Droid has no FCM registration screen or ML Kit menu.
internal val pushRegistration: Class<out BaseStatusActivity>? = null

object ReadingAssistant {
    @Suppress("UNUSED_PARAMETER")
    fun addActions(menu: Menu, activity: FragmentActivity, content: () -> String) = Unit
}
