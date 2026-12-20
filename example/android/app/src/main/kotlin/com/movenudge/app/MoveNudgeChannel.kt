package com.movenudge.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

/**
 * The `move_nudge` channel behind the Flutter Move Nudge page:
 * `status`, `settings`, `saveSettings`, `connect`, `start`, `stop`, `testNudge`, `allowBackground`.
 */
object MoveNudgeChannel {
    const val NAME = "move_nudge"

    fun register(context: Context, engine: FlutterEngine) {
        val app = context.applicationContext
        MethodChannel(engine.dartExecutor.binaryMessenger, NAME).setMethodCallHandler { call, result ->
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                result.error("UNSUPPORTED", "Move Nudge needs Android 14 or newer.", null)
                return@setMethodCallHandler
            }
            when (call.method) {
                "status" -> result.success(mapOf(
                    "running" to NudgeService.alive,
                    "status" to NudgeService.status(app),
                    "connection" to ConnectActivity.status(app),
                    "backgroundAllowed" to backgroundAllowed(app),
                ))
                "settings" -> result.success(SedentarySettings.values(SedentarySettings.load(app)))
                "saveSettings" -> try {
                    val values = (call.arguments as Map<*, *>).entries.associate { (k, v) -> k as String to (v as Number).toInt() }
                    SedentarySettings.save(app, values)
                    result.success(null)
                } catch (e: IllegalArgumentException) {
                    result.error("INVALID_SETTING", e.message, null)
                }
                "connect" -> { ConnectActivity.start(context); result.success(null) }
                "start" -> {
                    // Without it the status line and nudges are silently hidden on a fresh install.
                    askForNotifications(context)
                    NudgeService.start(app)
                    result.success(null)
                }
                "stop" -> { NudgeService.stop(app); result.success(null) }
                "testNudge" -> { NudgeService.postSittingNudge(app, TEST_SITTING_MINUTES); result.success(null) }
                "allowBackground" -> { askToAllowBackground(context); result.success(null) }
                else -> result.notImplemented()
            }
        }
    }

    private const val TEST_SITTING_MINUTES = 45L
    private const val REQUEST_NOTIFICATIONS = 0x4d4e // "MN": not one of Air Relay's request codes

    private fun askForNotifications(context: Context) {
        if (context is Activity &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) context.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
    }

    private fun backgroundAllowed(context: Context) =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    @SuppressLint("BatteryLife") // Polls must keep landing while the phone dozes on the desk.
    private fun askToAllowBackground(context: Context) = context.startActivity(
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}
