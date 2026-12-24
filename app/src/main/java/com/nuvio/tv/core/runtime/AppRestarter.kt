package com.nuvio.tv.core.runtime

import android.content.Context
import android.content.Intent
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AppRestarter @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    /**
     * Starts the app again in a new process. The new task is asked for while the app is still on screen:
     * Android 14 refuses to open an activity from an alarm once the app is gone.
     */
    fun restart(): Boolean {
        val component = context.packageManager.getLaunchIntentForPackage(context.packageName)?.component
            ?: return false
        context.startActivity(Intent.makeRestartActivityTask(component).setPackage(context.packageName))
        Runtime.getRuntime().exit(0)
        return true
    }
}
