package com.ramesh.ondeviceai

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

/**
 * Debug builds: App Check debug provider. On first cloud call Logcat prints a debug token
 * ("DebugAppCheckProvider"); add it in the Firebase console under App Check > Manage debug tokens.
 */
object AppCheckSetup {
    fun install(context: Context) {
        if (FirebaseApp.getApps(context.applicationContext).isEmpty()) return
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
    }
}
