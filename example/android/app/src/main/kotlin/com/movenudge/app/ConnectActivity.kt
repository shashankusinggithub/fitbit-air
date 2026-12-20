package com.movenudge.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import com.google.android.gms.auth.api.identity.Identity

/**
 * Connects Google Health: asks Play services for the scopes and shows Google's consent screen
 * when needed, then closes. No UI of its own; the Move Nudge page reads the outcome from [status].
 */
class ConnectActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        GoogleHealth.authorize(this)
            .addOnSuccessListener { result ->
                val pending = result.pendingIntent
                if (result.hasResolution() && pending != null) {
                    @Suppress("DEPRECATION")
                    startIntentSenderForResult(pending.intentSender, REQUEST_CONSENT, null, 0, 0, 0)
                } else finishWith("Connected to Google Health")
            }
            .addOnFailureListener { finishWith("Couldn't connect: ${it.message}", it) }
    }

    @Deprecated("Platform Activity result API; no AndroidX in this app module.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CONSENT) return
        runCatching { Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data) }
            .onSuccess { finishWith(if (it.accessToken != null) "Connected to Google Health" else "Not connected") }
            .onFailure { finishWith("Not connected: ${it.message}", it) }
    }

    private fun finishWith(message: String, error: Throwable? = null) {
        if (error != null) Log.w("MoveNudge", "connect failed", error)
        prefs(this).edit().putString(KEY, message).apply()
        finish()
    }

    companion object {
        private const val REQUEST_CONSENT = 1
        private const val KEY = "connect_result"

        fun start(context: Context) =
            context.startActivity(Intent(context, ConnectActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

        /** The last connect outcome, for the Move Nudge page. */
        fun status(context: Context): String? = prefs(context).getString(KEY, null)

        private fun prefs(context: Context) = context.getSharedPreferences("move_nudge", Context.MODE_PRIVATE)
    }
}
