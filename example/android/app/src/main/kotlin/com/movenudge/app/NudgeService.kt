package com.movenudge.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import dev.airpulse.fitbit_air.FitbitAir
import dev.airpulse.fitbit_air.FitbitAirException
import dev.airpulse.fitbit_air.HapticIntensity
import dev.airpulse.fitbit_air_example.CalendarRelayService
import dev.airpulse.fitbit_air_example.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import movenudge.engine.Decision
import movenudge.engine.NudgeEngine
import movenudge.engine.Settings
import movenudge.engine.State
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import kotlin.time.Duration.Companion.minutes
import kotlin.time.toJavaDuration

/**
 * Foreground service: every [POLL_INTERVAL] it reads a Snapshot, runs [NudgeEngine.decide], persists
 * the engine State, posts nudges and keeps the ongoing notification showing the status line.
 * Polls are driven by exact idle-allowed alarms so they keep landing while the phone dozes on the desk.
 * Needs Android 14 for the special-use foreground service type.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class NudgeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pollLock = Mutex()
    @Volatile private var stopped = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopped = true
            alarmManager().cancel(pollIntent(this))
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        createChannels(this)
        alive = true
        startForeground(
            STATUS_NOTIFICATION_ID,
            statusNotification(lastStatus ?: "Starting…"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        poll()
        return START_STICKY
    }

    override fun onDestroy() {
        alive = false
        scope.cancel()
        super.onDestroy()
    }

    private fun poll() {
        val wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "movenudge:poll")
            .apply { acquire(2.minutes.inWholeMilliseconds) }
        scope.launch {
            try {
                pollLock.withLock { pollOnce() }
            } finally {
                if (!stopped) scheduleNextPoll()
                if (wakeLock.isHeld) wakeLock.release()
            }
        }.invokeOnCompletion { if (wakeLock.isHeld) wakeLock.release() }
    }

    private fun pollOnce() {
        val now = Instant.now()
        val status = try {
            val settings = Settings()
            // Long enough to see the reset walk that started the current sitting streak.
            val lookback = maxOf(MIN_LOOKBACK, settings.sittingThreshold * 2)
            val snapshot = GoogleHealth.snapshot(this, since = now.minus(lookback.toJavaDuration()))
            if (snapshot == null) {
                // Stopgap until the engine owns the login-lapsed status line (ticket 09).
                "Not connected — open Move Nudge to connect Google Health"
            } else {
                val outcome = NudgeEngine.decide(now, snapshot, settings, emptyList(), StateStore.load(this))
                // Post before saving: a crash in between re-posts the nudge rather than losing it.
                outcome.decisions.forEach(::post)
                StateStore.save(this, outcome.newState)
                Log.i(TAG, "poll: ${snapshot.steps.size} step minutes, newest ${snapshot.newestDataAt}, ${outcome.statusLine}, ${outcome.decisions}")
                outcome.statusLine
            }
        } catch (e: Exception) {
            Log.w(TAG, "poll failed", e)
            // Stopgap until the engine owns the stale-data status line (ticket 09).
            "${lastStatus ?: "Sitting ? min"} · last check failed"
        }
        lastStatus = status
        prefs(this).edit().putString(KEY_STATUS, status).apply()
        notificationManager().notify(STATUS_NOTIFICATION_ID, statusNotification(status))
    }

    private fun post(decision: Decision) {
        when (decision) {
            is Decision.PostSittingNudge -> postSittingNudge(this, decision.sittingFor.inWholeMinutes)
            else -> Log.i(TAG, "decision not handled yet: $decision")
        }
    }

    private fun scheduleNextPoll() {
        alarmManager().setExactAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + POLL_INTERVAL.inWholeMilliseconds,
            pollIntent(this),
        )
    }

    private fun statusNotification(text: String): Notification =
        Notification.Builder(this, STATUS_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_recent_history)
            .setContentTitle(text)
            .setContentIntent(openAppIntent(this))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    private fun alarmManager() = getSystemService(AlarmManager::class.java)
    private fun notificationManager() = getSystemService(NotificationManager::class.java)

    companion object {
        private const val TAG = "MoveNudge"
        private const val ACTION_POLL = "com.movenudge.app.POLL"
        private const val ACTION_STOP = "com.movenudge.app.STOP"
        private const val STATUS_CHANNEL = "status"
        private const val NUDGE_CHANNEL = "nudges"
        private const val STATUS_NOTIFICATION_ID = 1
        private val POLL_INTERVAL = 3.minutes
        private val MIN_LOOKBACK = 90.minutes

        private const val KEY_STATUS = "status"

        @Volatile private var lastStatus: String? = null
        private val main = Handler(Looper.getMainLooper())

        /** The latest status line, also shown while the service is stopped. */
        fun status(context: Context): String? = prefs(context).getString(KEY_STATUS, null)

        /** Whether the service is running in this process right now. */
        @Volatile var alive = false
            private set

        /** Move Nudge's own preferences (status line, connect outcome); the engine State lives apart. */
        internal fun prefs(context: Context) = context.getSharedPreferences("move_nudge", Context.MODE_PRIVATE)

        fun start(context: Context) {
            context.startForegroundService(Intent(context, NudgeService::class.java))
        }

        /**
         * Posts the sitting nudge notification and buzzes the band; also used by "Send test nudge".
         * Air Relay never relays this app's own notifications, so the band buzzes once.
         */
        fun postSittingNudge(context: Context, sittingMinutes: Long) {
            createChannels(context)
            val notifications = context.getSystemService(NotificationManager::class.java)
            // One nudge on screen at a time; Air Relay's own notifications share this app and stay.
            notifications.activeNotifications.filter { it.notification.channelId == NUDGE_CHANNEL }.forEach { notifications.cancel(it.id) }
            notifications.notify(
                (System.currentTimeMillis() / 1000).toInt(),
                Notification.Builder(context, NUDGE_CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_dialog_alert)
                    .setContentTitle("Time to move")
                    .setContentText("You've been sitting $sittingMinutes min. Get up and walk for a few minutes.")
                    .setContentIntent(openAppIntent(context))
                    .setAutoCancel(true)
                    .build(),
            )
            main.post { buzzBand(context.applicationContext) }
        }

        /** Best effort on the main thread: the notification is already shown if the band can't be reached. */
        private fun buzzBand(context: Context) {
            // The poll's wake lock ends before the Bluetooth ring does; keep the CPU up until it reports.
            val wakeLock = context.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "movenudge:buzz")
                .apply { acquire(BUZZ_WAKE_LOCK_MILLIS) }
            BandBuzz(
                relayRunning = { CalendarRelayService.active != null },
                viaRelay = { pulses, intensity, done ->
                    val relay = CalendarRelayService.active
                    if (relay == null) done(BandBuzz.BUSY)
                    else relay.nudgeRing(pulses, intensity) { done(if (it.stage == "verified") null else it.errorCode ?: it.stage) }
                },
                direct = { pulses, intensity, done ->
                    val band = FitbitAir(context)
                    try {
                        band.ring(HapticIntensity.fromWireValue(intensity), pulses = pulses) { result ->
                            band.close()
                            done(errorCode(result.exceptionOrNull()))
                        }
                    } catch (e: Exception) {
                        band.close()
                        done(errorCode(e))
                    }
                },
                later = { delay, task -> main.postDelayed(task, delay) },
            ).buzz { error ->
                if (wakeLock.isHeld) wakeLock.release()
                if (error != null) Log.w(TAG, "band buzz failed: $error") else Log.i(TAG, "band buzzed")
            }
        }

        private fun errorCode(error: Throwable?): String? = when (error) {
            null -> null
            is FitbitAirException -> error.code
            else -> error.javaClass.simpleName
        }

        /** Two tries of a ring plus the 5 s wait between them. */
        private const val BUZZ_WAKE_LOCK_MILLIS = 60_000L

        fun stop(context: Context) {
            context.startService(Intent(context, NudgeService::class.java).setAction(ACTION_STOP))
        }

        private fun pollIntent(context: Context): PendingIntent = PendingIntent.getForegroundService(
            context, 0,
            Intent(context, NudgeService::class.java).setAction(ACTION_POLL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        private fun openAppIntent(context: Context): PendingIntent = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )

        private fun createChannels(context: Context) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannels(
                listOf(
                    NotificationChannel(STATUS_CHANNEL, "Status", NotificationManager.IMPORTANCE_LOW),
                    NotificationChannel(NUDGE_CHANNEL, "Nudges", NotificationManager.IMPORTANCE_HIGH),
                ),
            )
        }
    }
}

/** Engine [State] persisted on-device so a killed or restarted service carries on the same sitting streak. */
private object StateStore {
    private const val PREFS = "engine"
    private const val KEY = "state"

    fun load(context: Context): State {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return State()
        // A corrupt saved state must not block every later poll: start a fresh streak instead.
        return runCatching { decode(JSONObject(raw)) }
            .onFailure { Log.w("MoveNudge", "discarding unreadable engine state", it) }
            .getOrDefault(State())
    }

    private fun decode(j: JSONObject): State {
        fun instant(key: String) = j.optString(key).takeIf { it.isNotEmpty() }?.let(Instant::parse)
        return State(
            sittingStreakStart = instant("sittingStreakStart"),
            nudgesInStreak = j.optInt("nudgesInStreak"),
            lastNudgeAt = instant("lastNudgeAt"),
            quietUntil = instant("quietUntil"),
            sunMinutesToday = j.optInt("sunMinutesToday"),
            sunDate = j.optString("sunDate").takeIf { it.isNotEmpty() }?.let(LocalDate::parse),
            sunNudgeSentToday = j.optBoolean("sunNudgeSentToday"),
            awakeSince = instant("awakeSince"),
            reconnectNudgeSent = j.optBoolean("reconnectNudgeSent"),
        )
    }

    fun save(context: Context, state: State) {
        val j = JSONObject()
            .put("sittingStreakStart", state.sittingStreakStart?.toString())
            .put("nudgesInStreak", state.nudgesInStreak)
            .put("lastNudgeAt", state.lastNudgeAt?.toString())
            .put("quietUntil", state.quietUntil?.toString())
            .put("sunMinutesToday", state.sunMinutesToday)
            .put("sunDate", state.sunDate?.toString())
            .put("sunNudgeSentToday", state.sunNudgeSentToday)
            .put("awakeSince", state.awakeSince?.toString())
            .put("reconnectNudgeSent", state.reconnectNudgeSent)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, j.toString()).commit()
    }
}
