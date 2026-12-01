package com.example.firebase

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

/**
 * Configures Firebase App Check before Compose UI, ViewModels, or Firebase operations.
 * Uses synchronous .commit() in debug builds so DebugAppCheckProviderFactory always reads the token.
 */
fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }

        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
            if (!debugToken.isNullOrEmpty()) {
                val persistenceKey = FirebaseApp.getInstance().persistenceKey
                val prefs = context.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                Log.d(TAG, "App Check debug secret configured successfully.")
            } else {
                // v3 fix #4: this is normal on first run — the debug provider
                // prints its token in Logcat when a token is first requested
                // (see below). That token must be registered once in the
                // Firebase console (App Check → Apps → Manage debug tokens) or
                // every AI call fails with "Firebase App Check token is invalid"
                // and only the on-device brain runs. The console step is Rio's.
                Log.w(TAG, "No debug token in Intent extra — requesting one so it prints in Logcat. Register it in Firebase console → App Check → debug tokens.")
            }

            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            Log.d(TAG, "DebugAppCheckProviderFactory installed.")
            // v3 fix #4: ask for a token NOW so the debug secret appears in
            // Logcat on first run (search 'DebugAppCheckProvider'), instead of
            // only when the first AI call fails. No token is stored in code.
            FirebaseAppCheck.getInstance().getAppCheckToken(false)
                .addOnSuccessListener { token ->
                    Log.i(TAG, "App Check: debug token received (expires ${token.expireTimeMillis}). If Gemini still says the token is invalid, register this debug token in the Firebase console → App Check → Apps → Manage debug tokens.")
                }
                .addOnFailureListener { e ->
                    Log.w(TAG, "App Check: could not get a debug token yet: ${e.message}. AI will fall back to the on-device brain until the debug token is registered in the Firebase console.")
                }
        } else {
            val resId = context.resources.getIdentifier(
                RECAPTCHA_SITE_KEY_RES,
                "string",
                context.packageName
            )
            if (resId != 0) {
                val siteKey = context.getString(resId)
                if (siteKey.isNotBlank()) {
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                    )
                    Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
                } else {
                    Log.e(TAG, "recaptcha_site_key resource string is blank.")
                }
            } else {
                Log.e(TAG, "recaptcha_site_key string resource not found in package.")
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}
