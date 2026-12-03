package com.djransom.crewsync.util

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions

/**
 * Starts Firebase by hand (there's no google-services plugin, and the automatic start failed on
 * Samsung DeX - see MainActivity). Shared so code that runs with no screen open - the phone
 * calendar sync - can start it too. Safe to call any number of times.
 */
object FirebaseBoot {
    fun ensure(context: Context) {
        try {
            if (FirebaseApp.getApps(context).isEmpty()) {
                val options = FirebaseOptions.Builder()
                    .setApplicationId("1:516480819680:android:221b188f2a1a12a2b14b85")
                    .setApiKey("AIzaSyD7VnuipzkUGy3aQ6Pg0jhIfw24IjjsayI")
                    .setProjectId("gen-lang-client-0438127279")
                    .setStorageBucket("gen-lang-client-0438127279.firebasestorage.app")
                    .build()
                FirebaseApp.initializeApp(context.applicationContext, options)
            }
        } catch (e: Exception) {
            android.util.Log.e("Crewsync", "Manual Init Failed: ${e.message}")
        }
        if (ContextHolder.context == null) ContextHolder.context = context.applicationContext
    }
}
