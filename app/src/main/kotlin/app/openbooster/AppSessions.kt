// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.audiofx.AudioEffect
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import java.util.concurrent.Executors

/**
 * Finds which app owns which audio session, so that each app can get effects of its own.
 *
 * Android gives this information to apps in two ways. Many music players announce their session.
 * For all others, it is in the audio system's status report, which needs the DUMP permission that
 * a user can grant only from a computer.
 */
class AppSessions(private val context: Context, private val onAnnounced: () -> Unit, private val onChange: () -> Unit) {
    /** Package name of each audio session that can be given effects. */
    var open = emptyMap<Int, String>()
        private set
    /** Packages that are playing now, as far as we can see. */
    var playing = emptyList<String>()
        private set

    /** Everything heard of so far, also while single apps are not boosted. */
    val known get() = open.ifEmpty { announced.toMap() }

    /** Whether another app said that its sound can have effects. Android may silence most of ours for the whole phone then. */
    val othersAnnounced get() = announced.values.any { it != context.packageName }

    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val reader = Executors.newSingleThreadExecutor()
    private val announced = linkedMapOf<Int, String>()
    private var own = 0
    private var started = false

    private val announcements = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            // Any app can send this, so don't trust what is in it.
            val (session, app) = try {
                intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0) to intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME)
            } catch (e: RuntimeException) { // Made to be unreadable.
                return
            }
            if (session <= 0 || (app != null && !believable(app, if (Build.VERSION.SDK_INT >= 34) sentFromUid else Process.INVALID_UID))) return
            // No app may take over or silence what another one announced, or push the others off the list.
            val owner = announced[session]
            if (app != null && owner != null && owner != app) return
            announced.remove(session)
            if (intent.action == AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION && app != null) {
                val its = announced.filterValues { it == app }.keys
                if (its.size >= MOST_EACH) announced.remove(its.first())
                announced[session] = app
            }
            while (announced.size > MOST) announced.remove(announced.keys.first())
            onAnnounced()
            refresh()
        }
    }

    /** Whether [app] exists and, where Android tells who sent the announcement, is the one that did. */
    private fun believable(app: String, sender: Int) = try {
        val uid = context.packageManager.getApplicationInfo(app, 0).uid
        sender == Process.INVALID_UID || sender == uid || sender < Process.FIRST_APPLICATION_UID
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    private val players = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) = refreshSoon()
    }

    private val refreshNow = Runnable { refresh() }

    /** Listens for announcements all the time, because players make them only once. */
    @SuppressLint("UnspecifiedRegisterReceiverFlag") // The flag exists only since Android 13.
    fun listen() {
        val filter = IntentFilter(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION).apply {
            addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        }
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(announcements, filter, Context.RECEIVER_EXPORTED)
        else context.registerReceiver(announcements, filter)
    }

    fun start() {
        if (started) return // From here on, the callback tells when to look again.
        started = true
        audio.registerAudioPlaybackCallback(players, handler)
        refreshSoon()
    }

    fun stop() {
        if (!started) return
        started = false
        audio.unregisterAudioPlaybackCallback(players)
        handler.removeCallbacks(refreshNow)
        open = emptyMap()
        playing = emptyList()
    }

    /** The session of our own test sound, or 0 when it stops. */
    fun setOwn(session: Int) {
        own = session
        refresh()
    }

    fun refreshSoon() {
        if (!started) return
        handler.removeCallbacks(refreshNow)
        handler.postDelayed(refreshNow, 60) // Starting a player causes several events at once.
    }

    private fun refresh() {
        if (!started) return
        if (!seesAll(context)) return show(announced, announced.values.distinct().filter { audio.isMusicActive })
        reader.execute {
            val found = try {
                read()
            } catch (e: Exception) { // Reflection, binder and file errors: all mean the same here.
                Log.w(TAG, "Can't read the audio report", e)
                null
            }
            handler.post {
                if (started && found == null) show(announced, emptyList())
                else if (started && found != null) show(
                    found.associate { it.session to it.app }, found.filter { it.playing }.map { it.app }.distinct(),
                )
            }
        }
    }

    private fun show(sessions: Map<Int, String>, nowPlaying: List<String>) {
        val new = if (own > 0) sessions + (own to context.packageName) else sessions
        val heard = nowPlaying.filter { it != context.packageName && !it.startsWith(NO_ICON) }
        if (new == open && heard == playing) return
        open = new.toMap()
        playing = heard
        onChange()
    }

    private class Player(val session: Int, val app: String, val playing: Boolean)

    private fun read(): List<Player> {
        val lines = report("audio").lines().mapNotNull { PLAYER.find(it) }.distinct()
        // Android 11 and older leave the session out here and list it in a second report.
        val byProcess = if (lines.any { SESSION in it.value }) emptyMap() else sessionsByProcess(report("media.audio_flinger"))
        return lines.flatMap { line ->
            val (uid, pid, state) = line.destructured
            val app = appOf(uid.toInt())
            val sessions = SESSION_ID.find(line.value)?.let { listOf(it.groupValues[1].toInt()) } ?: byProcess[pid.toInt()].orEmpty()
            if (app == null || state == "released") emptyList()
            else sessions.filter { it > 0 }.map { Player(it, app, state == "started") }
        }.sortedByDescending { it.playing }.distinctBy { it.session }.take(MOST)
    }

    /** Reads the table under "Global session refs:", whose columns differ between versions. */
    private fun sessionsByProcess(text: String): Map<Int, List<Int>> {
        val lines = text.substringAfter("Global session refs:", "").lines().drop(1)
        val columns = lines.firstOrNull()?.trim()?.split(SPACES).orEmpty()
        val (session, pid) = columns.indexOf("session") to columns.indexOf("pid")
        if (session < 0 || pid < 0) return emptyMap()
        return lines.drop(1).map { it.trim().split(SPACES) }
            .takeWhile { it.getOrNull(session)?.toIntOrNull() != null && it.getOrNull(pid)?.toIntOrNull() != null }
            .groupBy({ it[pid].toInt() }, { it[session].toInt() })
    }

    /** Null for system sounds. */
    private fun appOf(uid: Int): String? {
        if (uid == Process.myUid()) return null // Our test sound tells us itself.
        if (uid % USER_RANGE < Process.FIRST_APPLICATION_UID) return null
        // Asking about another profile isn't allowed, and would lose the whole report.
        if (uid / USER_RANGE != Process.myUid() / USER_RANGE) return WorkApps.of(context, uid) ?: "$NO_ICON$uid"
        val packages = context.packageManager.getPackagesForUid(uid).orEmpty()
        // Without an icon it can't be chosen, but it is still one of "all other apps".
        return packages.firstOrNull { context.packageManager.getLaunchIntentForPackage(it) != null } ?: "$NO_ICON$uid"
    }

    /** What "dumpsys" prints for one system service. */
    @SuppressLint("PrivateApi", "DiscouragedPrivateApi") // No public way exists; failure is handled.
    private fun report(service: String): String {
        val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
            .invoke(null, service) as IBinder
        val (from, to) = ParcelFileDescriptor.createPipe()
        return ParcelFileDescriptor.AutoCloseInputStream(from).use { input ->
            to.use { binder.dumpAsync(it.fileDescriptor, emptyArray()) }
            input.bufferedReader().readText()
        }
    }

    companion object {
        private const val TAG = "OpenBooster"
        /** Phones have room for only so many effects. */
        private const val MOST = 24
        /** Announced by one app at the same time. Players have one or two. */
        private const val MOST_EACH = 4
        private const val USER_RANGE = 100_000
        private const val NO_ICON = "uid:"
        private const val SESSION = "sessionId:"
        /** Android 9 writes "ID:7 -- type:… -- u/pid:1/2 -- state:started", newer ones a configuration. */
        private val PLAYER = Regex("""(?:AudioPlaybackConfiguration |\bID:\d+ ).*?u/pid:(\d+)/(\d+)[ -]+state:(\w+).*""")
        private val SESSION_ID = Regex("""sessionId:(\d+)""")
        private val SPACES = Regex("\\s+")

        /** Whether every app can be found, not just those that announce themselves. */
        fun seesAll(c: Context) = c.checkSelfPermission(Manifest.permission.DUMP) == PackageManager.PERMISSION_GRANTED

        fun command(c: Context) = "adb shell pm grant ${c.packageName} ${Manifest.permission.DUMP}"
    }
}
