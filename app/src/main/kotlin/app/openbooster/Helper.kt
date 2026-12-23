// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import rikka.shizuku.Shizuku
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Runs in Shizuku's process, with the rights of a computer connected by USB. It accepts no
 * commands, only the few actions in IHelper.
 */
class HelperService : IHelper.Stub() {
    override fun destroy() = exitProcess(0)

    override fun seeApps(self: String) = valid(self) && run("pm", "grant", self, Manifest.permission.DUMP) != null

    override fun focus(app: String): String {
        val text = if (valid(app)) run("cmd", "appops", "get", app, FOCUS).orEmpty() else ""
        // An untouched app has no entry of its own, only "Default mode: ...".
        val mode = Regex("$FOCUS: (\\w+)").find(text) ?: Regex("Default mode: (\\w+)").find(text)
        return mode?.groupValues?.get(1)?.takeIf { it in Together.MODES } ?: Together.USUAL
    }

    override fun setFocus(app: String, mode: String) =
        valid(app) && mode in Together.MODES && run("cmd", "appops", "set", app, FOCUS, mode) != null

    private fun valid(app: String) = app.matches(Regex("[A-Za-z0-9_.]+"))

    /** What the command printed, or null when it failed. */
    private fun run(vararg command: String): String? = try {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        process.outputStream.close()
        val text = process.inputStream.bufferedReader().readText()
        text.takeIf { process.waitFor(5, TimeUnit.SECONDS) && process.exitValue() == 0 }
    } catch (e: IOException) {
        null
    }

    private companion object {
        const val FOCUS = "TAKE_AUDIO_FOCUS"
    }
}

/** Shizuku, when the user has it. Everything works without it as well. */
object Helper {
    private const val ASK = 7
    private val handler = Handler(Looper.getMainLooper())

    /** Whether Shizuku is installed and running. */
    val available get() = try {
        Shizuku.pingBinder() && !Shizuku.isPreV11()
    } catch (e: RuntimeException) {
        false
    }

    /** Runs [work] off the main thread with Shizuku, asking the user first if needed; [done] gets null on failure. */
    fun <T : Any> use(c: Context, work: (IHelper) -> T, done: (T?) -> Unit) {
        try {
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) return connect(c, work, done)
            val listener = object : Shizuku.OnRequestPermissionResultListener {
                override fun onRequestPermissionResult(code: Int, result: Int) {
                    if (code != ASK) return
                    Shizuku.removeRequestPermissionResultListener(this)
                    if (result == PackageManager.PERMISSION_GRANTED) connect(c, work, done) else done(null)
                }
            }
            Shizuku.addRequestPermissionResultListener(listener, handler)
            Shizuku.requestPermission(ASK)
        } catch (e: RuntimeException) { // Shizuku stopped just now.
            Log.w("OpenBooster", "Shizuku not usable", e)
            done(null)
        }
    }

    private fun <T : Any> connect(c: Context, work: (IHelper) -> T, done: (T?) -> Unit) {
        val args = Shizuku.UserServiceArgs(ComponentName(c.packageName, HelperService::class.java.name))
            .daemon(false).processNameSuffix("helper").version(1)
        var finished = false
        val connection = object : ServiceConnection {
            fun finish(result: T?) {
                if (finished) return
                finished = true
                handler.removeCallbacksAndMessages(this)
                try {
                    Shizuku.unbindUserService(args, this, true) // Never keep it running.
                } catch (e: RuntimeException) {
                    Log.w("OpenBooster", "Shizuku already gone", e)
                }
                done(result)
            }

            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                thread {
                    val result = try {
                        work(IHelper.Stub.asInterface(binder))
                    } catch (e: Exception) { // Remote and runtime errors mean the same here.
                        Log.w("OpenBooster", "Shizuku failed", e)
                        null
                    }
                    handler.post { finish(result) }
                }
            }

            override fun onServiceDisconnected(name: ComponentName) = finish(null)
        }
        try {
            Shizuku.bindUserService(args, connection)
            handler.postAtTime({ connection.finish(null) }, connection, android.os.SystemClock.uptimeMillis() + 15_000)
        } catch (e: RuntimeException) {
            Log.w("OpenBooster", "Shizuku refused", e)
            connection.finish(null)
        }
    }
}
