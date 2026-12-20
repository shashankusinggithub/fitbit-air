package com.movenudge.app

import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import movenudge.engine.Snapshot
import movenudge.health.GoogleHealthApi
import movenudge.health.HealthSource
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.time.Instant

/**
 * Google sign-in (Play services authorization, no app-held tokens) and the HTTP transport for
 * [GoogleHealthApi]. The Android OAuth client is matched by package name + signing SHA-1.
 */
object GoogleHealth {
    private const val BASE = "https://health.googleapis.com/v4/users/me/"
    private val scopes = listOf(
        Scope("https://www.googleapis.com/auth/googlehealth.activity_and_fitness.readonly"),
        Scope("https://www.googleapis.com/auth/googlehealth.sleep.readonly"),
    )

    /** Starts authorization; the result may carry a consent screen to show ([AuthorizationResult.hasResolution]). */
    fun authorize(context: Context) =
        Identity.getAuthorizationClient(context)
            .authorize(AuthorizationRequest.builder().setRequestedScopes(scopes).build())

    /**
     * A [Snapshot] since [since], or null when the user must (re)connect. A token the API rejects is
     * cleared from Play services' cache and the read retried once with a fresh one. Blocks: call off the main thread.
     */
    fun snapshot(context: Context, since: Instant): Snapshot? {
        val token = silentAccessToken(context) ?: return null
        return try {
            source(token).snapshot(since)
        } catch (e: TokenRejected) {
            Tasks.await(
                Identity.getAuthorizationClient(context).clearToken(ClearTokenRequest.builder().setToken(token).build()),
            )
            silentAccessToken(context)?.let { source(it).snapshot(since) }
        }
    }

    private fun silentAccessToken(context: Context): String? {
        val result = Tasks.await(authorize(context))
        return if (result.hasResolution()) null else result.accessToken
    }

    private class TokenRejected(message: String) : IOException(message)

    private fun source(accessToken: String): HealthSource = GoogleHealthApi { path, query ->
        val queryString = query.entries.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, Charsets.UTF_8)}" }
        val connection = URI("$BASE$path?$queryString").toURL().openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 30_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("Authorization", "Bearer $accessToken")
            connection.setRequestProperty("Accept", "application/json")
            val code = connection.responseCode
            if (code >= 400) {
                val error = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val message = "GET $path -> $code: ${error.take(300)}"
                throw if (code == 401) TokenRejected(message) else IOException(message)
            }
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
