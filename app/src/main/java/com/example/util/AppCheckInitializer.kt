package com.example.util

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.AppCheckProviderFactory
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory

/**
 * Env-gated Firebase App Check bootstrapper.
 *
 * Keeps Monitor/Unenforced rollouts safe by only installing a provider when
 * `ENABLE_APP_CHECK=true` is configured via `.env` / Secrets panel.
 * Debug builds dynamically load `DebugAppCheckProviderFactory` (present only
 * in the `debugImplementation` classpath) so release builds stay clean.
 */
object AppCheckInitializer {
    private const val TAG = "AppCheckInitializer"

    fun installIfEnabled(context: Context) {
        val enabled = runCatching {
            BuildConfig.ENABLE_APP_CHECK.trim().equals("true", ignoreCase = true)
        }.getOrDefault(false)
        if (!enabled) {
            return
        }

        try {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(context)
            }
            val appCheck = FirebaseAppCheck.getInstance()
            val factory: AppCheckProviderFactory = if (BuildConfig.DEBUG) {
                loadDebugFactoryOrNull() ?: PlayIntegrityAppCheckProviderFactory.getInstance()
            } else {
                PlayIntegrityAppCheckProviderFactory.getInstance()
            }
            appCheck.installAppCheckProviderFactory(factory)
            Log.i(TAG, "Firebase App Check installed (debug=${BuildConfig.DEBUG})")
        } catch (e: Exception) {
            Log.w(TAG, "Skipping Firebase App Check initialization: ${e.message}")
        }
    }

    private fun loadDebugFactoryOrNull(): AppCheckProviderFactory? {
        return runCatching {
            val cls = Class.forName("com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory")
            val method = cls.getMethod("getInstance")
            method.invoke(null) as? AppCheckProviderFactory
        }.getOrNull()
    }
}
