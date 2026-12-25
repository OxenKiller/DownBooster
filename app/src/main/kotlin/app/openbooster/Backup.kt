// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** All settings in one file that the user keeps. */
object Backup {
    private const val FORMAT = "downbooster-backup"
    private val NAME = Regex("[A-Za-z0-9_]{1,40}")

    /** Only true for this phone since it started, or a safety question that has to be asked again. */
    private val LEFT_OUT = Options.KEPT_BY_RESET + listOf("appEffectsSinceBoot", "loudAllowed", "mannerMuted") + RuleGuard.KEYS + "commandKey"

    fun make(c: Context): String {
        val files = JSONObject()
        for (name in File(c.dataDir, "shared_prefs").list().orEmpty().filter { it.endsWith(".xml") }.map { it.removeSuffix(".xml") }) {
            val saved = JSONObject()
            for ((key, value) in c.getSharedPreferences(name, Context.MODE_PRIVATE).all) {
                if (key in LEFT_OUT) continue
                val type = when (value) {
                    is Boolean -> "b"
                    is Int -> "i"
                    is Long -> "l"
                    is Float -> "f"
                    is String -> "s"
                    else -> continue
                }
                saved.put(key, type + value)
            }
            files.put(name, saved)
        }
        val content = files.toString()
        return JSONObject().put("format", FORMAT).put("version", 1).put("check", check(content)).put("content", content).toString(2)
    }

    /** @throws JSONException when it isn't a complete backup. Nothing has been changed then. */
    fun read(text: String): Map<String, Map<String, Any>> {
        try {
            val json = JSONObject(text)
            if (json.optString("format") != FORMAT || json.optInt("version") != 1) throw JSONException("Not a backup")
            val content = json.getString("content")
            if (check(content) != json.getString("check")) throw JSONException("Damaged")
            val files = JSONObject(content)
            return files.keys().asSequence().filter(NAME::matches).associateWith { name ->
                val saved = files.getJSONObject(name)
                saved.keys().asSequence().filter { it !in LEFT_OUT }.associateWith { value(saved.getString(it)) }
            }
        } catch (e: StackOverflowError) {
            throw JSONException("Nested too deeply")
        } catch (e: IllegalArgumentException) { // A number that isn't one.
            throw JSONException("Damaged")
        }
    }

    private fun value(text: String): Any {
        val rest = text.drop(1)
        return when (text.firstOrNull()) {
            'b' -> rest.toBooleanStrict()
            'i' -> rest.toInt()
            'l' -> rest.toLong()
            'f' -> rest.toFloat().also { require(it.isFinite()) }
            's' -> rest
            else -> throw JSONException("Unknown type")
        }
    }

    private fun check(content: String) =
        MessageDigest.getInstance("SHA-256").digest(content.toByteArray()).joinToString("") { "%02x".format(it) }

    /** Replaces every setting and starts the app again, switched off. */
    @SuppressLint("ApplySharedPref")
    fun restore(screen: Activity, files: Map<String, Map<String, Any>>) = Reset.now(screen) { c ->
        for ((name, saved) in files) c.getSharedPreferences(name, Context.MODE_PRIVATE).edit().apply {
            for ((key, value) in saved) when (value) {
                is Boolean -> putBoolean(key, value)
                is Int -> putInt(key, value)
                is Long -> putLong(key, value)
                is Float -> putFloat(key, value)
                is String -> putString(key, value)
            }
        }.commit()
    }
}
