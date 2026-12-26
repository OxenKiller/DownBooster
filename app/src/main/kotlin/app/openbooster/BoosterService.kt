// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.RemoteViews
import android.widget.Toast

/** Keeps the process, and so the audio effects, alive while boosting. */
class BoosterService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val refreshLater = Runnable { refresh() }
    private val floating by lazy { FloatingButton(this) }
    private var lastStartId = 0
    private var stopping = false
    /** Whether the booster was on before the system restarted this, and not only waiting for a rule. */
    private var again = true
    /** Has the texts in the language that is chosen now, which can change while this runs. */
    private val words get() = Language.wrap(this)
    /** What the notification, widget and tile show now. */
    private var shown: List<Any?>? = null

    // Dragging a slider causes bursts of changes, and Android drops rapid notification updates.
    private val listener: () -> Unit = {
        handler.removeCallbacks(refreshLater)
        // Off waits less, but long enough that switching back and forth doesn't restart the service each time.
        handler.postDelayed(refreshLater, if (Booster.on) 200 else 150)
    }

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        Booster.init(this)
        nameChannel()
        Manner.start(this)
        again = !Rules.waits || (KeptAlive.wasOn && !Rules.startedByRule)
        Rules.start(this)
    }

    private fun nameChannel() = getSystemService(NotificationManager::class.java).createNotificationChannel(
        NotificationChannel(CHANNEL, words.say(R.string.channel), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) }
    )

    /** The phone was turned, or its language or colors changed. */
    override fun onConfigurationChanged(new: Configuration) {
        super.onConfigurationChanged(new)
        nameChannel()
        floating.turned()
        shown = null
        listener()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        stopping = false
        Booster.listeners -= listener // Refreshed once below instead.
        when (intent?.action) {
            UP -> step(+Options.stepDb)
            DOWN -> if (Booster.on) step(-Options.stepDb)
            OFF -> Booster.turnOff()
            TOGGLE -> if (Booster.on) Booster.turnOff() else Booster.turnOn()
            KEEP_ALIVE -> Unit
            PAUSE -> Booster.compare(true)
            PRESET -> QuickPresets.step(this)
            TIMER -> Booster.setTimer(Booster.timerMinutes.let { if (it == 0) TIMER_MINUTES else it + MORE_MINUTES })
            TOO_LOUD -> QuickAction.tooLoud(this)
            CANT_HEAR -> QuickAction.cantHear(this)
            SOFTER -> RuleHabits.softer()
            RESUME -> if (Booster.on) Booster.compare(false) else Booster.turnOn()
            else -> if (again) Booster.turnOn() // Restarted by the system.
        }
        Booster.listeners += listener
        // Must always follow startForegroundService(), even when about to stop.
        val n = notification()
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(ID, n)
        } catch (e: IllegalStateException) { // Android 12 and newer can refuse it after closing and restarting us in the background.
            Log.w("OpenBooster", "Not allowed in the background", e)
            Booster.turnOff(atOnce = true)
            stopSelf()
            return START_NOT_STICKY
        }
        alive = true
        if (Booster.on) refresh() else {
            // Already off again. Stops a little later, because someone may still be switching back and forth.
            listener()
            BoosterWidget.refresh(this)
            LiveTile.refresh(this)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        alive = false
        handler.removeCallbacks(refreshLater)
        Booster.listeners -= listener
        floating.remove()
        Motion.stop(this)
        Manner.stop()
        Rules.stop()
        if (!stopping) Booster.turnOff(atOnce = true) // Stopped from outside: never leave effects behind.
        KeptAlive.running(this, false)
        super.onDestroy()
    }

    /** Stepping up from "off" starts at the first step rather than the remembered level. */
    private fun step(by: Float) {
        val from = if (Booster.on) Booster.sound.boost else 0f
        Booster.change(Booster.sound.copy(boost = from + by))
        if (RuleGuard.stops(words, from + by)) return
        if (from + by > Booster.WARN_ABOVE_DB && !Booster.loudAllowed && Booster.maxBoost > Booster.WARN_ABOVE_DB) {
            Toast.makeText(this, words.say(R.string.open_for_more), Toast.LENGTH_SHORT).show()
        }
    }

    private fun refresh() {
        val manager = getSystemService(NotificationManager::class.java)
        floating.refresh()
        Motion.follow(this)
        KeptAlive.running(this, Booster.on)
        val new = listOf(
            Booster.on, Rules.waits, Booster.sound.boost, levelText(words), statusText(), Booster.bypassed, Theme.key(this),
            resources.configuration.uiMode, manager.areNotificationsEnabled(),
            Controls.changes, Booster.sound.copy(boost = 0f), Strain.now(this),
        )
        val stays = Booster.on || Rules.waits
        StartAgain.follow(this)
        if (stays && new == shown) return
        shown = new
        if (stays) {
            manager.notify(ID, notification())
        } else {
            stopping = true
            alive = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            // With an id, this is ignored if another start is already on its way.
            stopSelf(lastStartId)
        }
        BoosterWidget.refresh(this)
        LiveTile.refresh(this)
    }

    /** Any problem, or the output with the sleep timer. */
    private fun statusText(): String {
        val words = words
        val output = Booster.device ?: words.say(Booster.output.label)
        val minutes = Booster.timerMinutes
        val detailed = Controls.noteStyle == NoteStyle.DETAILED
        return when {
            Booster.problems.isNotEmpty() -> problemText(words)
            else -> listOfNotNull(
                if (minutes > 0) words.say(R.string.output_timer, output, minutes) else output,
                Rules.why(words)?.takeIf { minutes == 0 },
                QuickPresets.current(words).takeIf { detailed },
                words.say(R.string.clear_voices).takeIf { detailed && Booster.sound.clearVoices && Booster.sound.eqOn },
            ).joinToString(" · ")
        }
    }

    private fun notification(): Notification {
        val words = words
        fun screen(screen: Intent) = PendingIntent.getActivity(this, 0, screen, PendingIntent.FLAG_IMMUTABLE)
        val pause = pending(this, if (Booster.bypassed) RESUME else PAUSE)
        val tap = when (Controls.noteTap) {
            NoteTap.APP -> screen(Intent(this, HomeActivity::class.java))
            NoteTap.PANEL -> screen(PanelNowActivity.intent(this))
            NoteTap.PAUSE -> pause
        }
        val waiting = !Booster.on && Rules.waits
        val text = if (waiting) words.say(R.string.rules_waiting) else statusText()
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_boost)
            .setContentTitle(levelText(words))
            .setContentText(text)
            .setContentIntent(tap)
            .setColor(getColor(R.color.accent))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
        if (Controls.noteStyle != NoteStyle.COMPACT && !waiting) {
            val views = RemoteViews(packageName, R.layout.notification).apply {
                setTextViewText(R.id.note_title, levelText(words))
                setTextViewText(R.id.note_text, text)
                setInt(R.id.note_text, "setMaxLines", if (Controls.noteStyle == NoteStyle.DETAILED) 2 else 1)
                setOnClickPendingIntent(R.id.note_down, pending(this@BoosterService, DOWN))
                setOnClickPendingIntent(R.id.note_up, pending(this@BoosterService, UP))
            }
            builder.setCustomContentView(views).setCustomBigContentView(views).setStyle(Notification.DecoratedCustomViewStyle())
        }
        when (Controls.lockScreen) {
            LockScreen.ALL -> builder.setVisibility(Notification.VISIBILITY_PUBLIC)
            LockScreen.LESS -> builder.setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(
                Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_boost)
                    .setContentTitle(words.say(R.string.lock_on)).setShowWhen(false).build()
            )
            LockScreen.NOTHING -> builder.setVisibility(Notification.VISIBILITY_SECRET)
        }
        if (waiting) builder.addAction(Notification.Action.Builder(null as Icon?, words.say(R.string.turn_on), pending(this, RESUME)).build())
        else for (button in Controls.noteButtons) {
            val (label, action) = when (button) {
                NoteButton.PAUSE -> (if (Booster.bypassed) R.string.turn_on else R.string.turn_off) to pause
                NoteButton.STOP -> R.string.stop to TurnOff.pending(this, OFF)
                NoteButton.PRESET -> button.label to pending(this, PRESET)
                NoteButton.TIMER -> (if (Booster.timerMinutes == 0) R.string.timer_start else R.string.timer_more) to pending(this, TIMER)
                NoteButton.TOO_LOUD -> button.label to pending(this, TOO_LOUD)
                NoteButton.CANT_HEAR -> button.label to pending(this, CANT_HEAR)
            }
            builder.addAction(Notification.Action.Builder(null as Icon?, words.say(label), action).build())
        }
        return builder.build()
    }

    companion object {
        const val UP = "app.openbooster.UP"
        const val DOWN = "app.openbooster.DOWN"
        const val OFF = "app.openbooster.OFF"
        const val TOGGLE = "app.openbooster.TOGGLE"
        const val KEEP_ALIVE = "app.openbooster.KEEP_ALIVE"
        const val PAUSE = "app.openbooster.PAUSE"
        const val RESUME = "app.openbooster.RESUME"
        const val PRESET = "app.openbooster.PRESET"
        const val TIMER = "app.openbooster.TIMER"
        const val TOO_LOUD = "app.openbooster.TOO_LOUD"
        const val SOFTER = "app.openbooster.SOFTER"
        const val CANT_HEAR = "app.openbooster.CANT_HEAR"
        /** What the timer button starts with, and what it adds after that. The texts say the same. */
        private const val TIMER_MINUTES = 30
        private const val MORE_MINUTES = 10
        private const val CHANNEL = "boost"
        private const val ID = 1

        /** True while the service runs and isn't about to stop, so that it notices changes by itself. */
        private var alive = false

        /** Starts the service, if needed, after the booster was turned on. Turns it off again if that isn't possible. */
        fun keepAlive(c: Context) {
            if (alive) return
            try {
                send(c, KEEP_ALIVE)
            } catch (e: IllegalStateException) { // Android refuses this in the background, such as for a tap just before leaving.
                Log.w("OpenBooster", "Can't start in the background", e)
                Booster.turnOff()
            }
        }

        /** Starts the service, if needed, to wait for a rule that switches the booster on. */
        fun standBy(c: Context) {
            if (alive || Booster.on || !Rules.waits) return
            try {
                send(c, KEEP_ALIVE)
            } catch (e: IllegalStateException) { // The next time that the app is opened it works.
                Log.w("OpenBooster", "Can't wait in the background", e)
            }
        }

        fun send(c: Context, action: String) {
            c.startForegroundService(Intent(c, BoosterService::class.java).setAction(action))
        }

        fun pending(c: Context, action: String): PendingIntent = PendingIntent.getForegroundService(
            c, 0, Intent(c, BoosterService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE
        )

        fun problemText(c: Context) = Booster.problems.entries.joinToString("\n") { (kind, problem) ->
            c.say(problem.text, c.say(kind.label))
        }

        fun levelText(c: Context): String =
            if (Booster.bypassed) c.say(R.string.paused)
            else if (Booster.on) c.say(R.string.boost_level, Booster.sound.boost)
            else c.say(R.string.boost_off)
    }
}
