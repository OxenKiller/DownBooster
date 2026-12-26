// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONException
import org.json.JSONObject

/** All settings in one file that the user keeps. */
object Backup {
    private const val FORMAT = "downbooster-backup"
    private val NAME = Regex("[A-Za-z0-9_]{1,40}")
    private val APP = Regex("[A-Za-z0-9_.]{1,250}")
    private const val LONGEST_KEY = 300
    private const val MOST_KEYS = 5000
    private const val DEEPEST = 20
    /** Before the text of [small]. */
    private const val SMALL = "DownBooster1:"
    private const val MOST_UNPACKED = 2_000_000

    // Encryption with a password
    private const val ROUNDS = 300_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    /** Only true for this phone since it started, or a safety question that has to be asked again. */
    private val LEFT_OUT = Options.KEPT_BY_RESET + RuleGuard.KEYS + KeptAlive.ABOUT_THIS_PHONE +
        listOf("appEffectsSinceBoot", "loudAllowed", "mannerMuted", "commandKey", Booster.CONFIRMED)

    /**
     * What the app itself would save. Numbers beyond that could be far too loud or crash the app. A new
     * setting that isn't here has to survive any number.
     */
    private val LIMITS = mapOf(
        "maxBoost" to 5..30, "bassDb" to 6..24, "vibration" to 0..3, "boostStep" to 5..50, "volumeStep" to 1..5, "bands" to 0..31,
        "panelColor" to 0..7, "panelLight" to 0..2, "panelTexture" to 0..3, "panelSize" to 0..2, "panelSide" to 0..2, "eqSize" to 0..2,
        "ownAccent" to Accent.PLAIN..Accent.of(Accent.HUES, Accent.SHADES - 1), "size" to 0..2,
        "panelSeconds" to 0..60, "floatIdle" to 20..100, "widgetSolid" to 0..100,
    )

    fun limited(key: String?, value: Int) = LIMITS[key]?.let(value::coerceIn) ?: value

    /** Where the floating button is: "x" and "y", also for single apps. */
    private val PLACES = 0..20_000

    /** What can be restored by itself. */
    enum class Part(val label: Int) {
        SOUND(R.string.part_sound), PRESETS(R.string.part_presets), APPS(R.string.part_apps), LOOK(R.string.part_look), OTHER(R.string.part_other)
    }

    private val PRESET_KEYS = setOf("curves", CurveOrigin.KEY)
    private val SOUND_KEYS = setOf(
        "maxBoost", "engine", "memory", "bassDb", "bands", "slowRise", "fuller", "clearer", "restAfter", "devices", "soundForNew", "boostByVolume",
    )
    private val APP_KEYS = setOf("perApp", "boostOthers", "apps", "together")
    private val LOOK_KEYS = setOf(
        "slots", "buttons", "tabs", "sections", "eqParts", "boostBar", "playerBar", "eqBars", "eqSize", "openGroups", "dualSlider",
        "vibration", "vibes", "vibeEvents", "spectrum", "simple", "calm", "floating",
    )

    private fun part(file: String, key: String) = when {
        file == "scenes" -> Part.OTHER // Each has a sound saved like that of a device, which must stay with its name.
        file == "presets" -> Part.PRESETS
        file == "tools" -> Part.SOUND // The equalizer from before practising in 4.8, for each device. See [EndedPractice].
        key.startsWith("sound.") || key.startsWith("boost.") || key in SOUND_KEYS -> Part.SOUND
        key in PRESET_KEYS -> Part.PRESETS
        key in APP_KEYS -> Part.APPS
        file == "look" || file == "floating" || key.startsWith("panel") || key in LOOK_KEYS -> Part.LOOK
        else -> Part.OTHER
    }

    /** What a file holds. Some of it may have been [dropped], because no setting can have such a value. */
    class Found(val files: Map<String, Map<String, Any>>, val dropped: Int) {
        private val all get() = files.flatMap { (file, saved) -> saved.map { (key, value) -> Triple(file, key, value) } }
        val parts get() = Part.entries.filter { part -> all.any { (file, key) -> part(file, key) == part } }

        private fun entries(key: String) = try {
            JSONObject(all.firstOrNull { it.second == key }?.third as? String ?: "{}").length()
        } catch (e: JSONException) {
            0
        }

        /** What the user would recognize [part] by, as a number. */
        fun count(part: Part) = when (part) {
            Part.SOUND -> all.map { it.second }.filter { it.startsWith("sound.") || it.startsWith("boost.") }
                .map { it.substringAfter('.') }.toSet().minus(RuleDevices.NEW).size
            Part.PRESETS -> entries("curves")
            Part.APPS -> entries("apps")
            else -> all.count { (file, key) -> part(file, key) == part }
        }
    }

    /** With a [password], nobody can read or change the file without it. Slow then. */
    fun make(c: Context, password: String = ""): String {
        val files = JSONObject()
        for (name in savedFiles(c)) {
            if (name == Safety.FILE) continue
            val saved = JSONObject()
            for ((key, value) in c.saved(name).all) {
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
        val json = JSONObject().put("format", FORMAT).put("version", 1).put("check", check(content)).put("content", content)
        return (if (password.isEmpty()) json else lock(json.toString(), password)).toString(2)
    }

    /** The whole backup as a short text, for a QR code. */
    fun small(c: Context): String {
        val out = ByteArrayOutputStream()
        DeflaterOutputStream(out, Deflater(Deflater.BEST_COMPRESSION, true)).use { it.write(make(c).toByteArray()) }
        return SMALL + Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray())
    }

    /** The backup in a text from [small], or null when there is none. Cameras and messengers may add spaces and line breaks. */
    fun fromSmall(text: String): String? = try {
        val packed = Base64.getUrlDecoder().decode(text.filterNot(Char::isWhitespace).substringAfter(SMALL, ""))
        InflaterInputStream(packed.inputStream(), Inflater(true)).use { input ->
            val out = ByteArrayOutputStream()
            val part = ByteArray(8192)
            while (true) {
                val count = input.read(part)
                if (count < 0) break
                out.write(part, 0, count)
                if (out.size() > MOST_UNPACKED) return null // Made to fill the memory.
            }
            out.toString("UTF-8").ifEmpty { null }
        }
    } catch (e: IllegalArgumentException) {
        null
    } catch (e: IOException) {
        null
    }

    private fun parse(text: String) = try {
        JSONObject(text)
    } catch (e: StackOverflowError) { // Made with thousands of brackets inside each other.
        throw JSONException("Nested too deeply")
    }

    private fun lock(text: String, password: String): JSONObject {
        fun random(size: Int) = ByteArray(size).also(SecureRandom()::nextBytes)
        val salt = random(SALT_BYTES)
        val iv = random(IV_BYTES)
        val hidden = try {
            cipher(Cipher.ENCRYPT_MODE, password, salt, iv, ROUNDS).doFinal(text.toByteArray())
        } catch (e: GeneralSecurityException) {
            throw IOException("Can't encrypt", e)
        }
        val base64 = Base64.getEncoder()
        return JSONObject().put("format", FORMAT).put("version", 1).put("rounds", ROUNDS)
            .put("salt", base64.encodeToString(salt)).put("iv", base64.encodeToString(iv)).put("locked", base64.encodeToString(hidden))
    }

    private fun cipher(mode: Int, password: String, salt: ByteArray, iv: ByteArray, rounds: Int): Cipher {
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(password.toCharArray(), salt, rounds, 256)).encoded
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv)) }
    }

    /** Whether [text] needs a password first. */
    fun locked(text: String) = parse(text).run { optString("format") == FORMAT && has("locked") }

    /** The backup inside [text], or null when the password is wrong or somebody changed the file. Slow. */
    fun unlock(text: String, password: String): String? {
        val json = parse(text)
        fun bytes(key: String) = Base64.getDecoder().decode(json.getString(key))
        val rounds = json.getInt("rounds")
        val salt = bytes("salt")
        val iv = bytes("iv")
        // Other numbers would keep the phone busy for hours.
        if (rounds !in 1000..1_000_000 || salt.size !in 8..64 || iv.size != IV_BYTES) throw JSONException("Not from this app")
        return try {
            cipher(Cipher.DECRYPT_MODE, password, salt, iv, rounds).doFinal(bytes("locked")).decodeToString()
        } catch (e: AEADBadTagException) {
            null
        } catch (e: GeneralSecurityException) {
            throw IOException("Can't decrypt", e)
        }
    }

    /** @throws JSONException when it isn't a complete backup. Nothing has been changed then. */
    fun read(text: String): Found {
        val json = parse(text)
        if (json.optString("format") != FORMAT || json.optInt("version") != 1) throw JSONException("Not a backup")
        val content = json.getString("content")
        if (check(content) != json.getString("check")) throw JSONException("Damaged")
        val files = parse(content)
        var dropped = 0
        val found = files.keys().asSequence().filter { NAME.matches(it) && it != Safety.FILE && !it.startsWith(SafeStart.PREFIX) }.take(20).associateWith { name ->
            val saved = files.getJSONObject(name)
            if (saved.length() > MOST_KEYS) throw JSONException("Too many settings")
            val good = mutableMapOf<String, Any>()
            for (key in saved.keys()) {
                if (key in LEFT_OUT) continue
                val value = if (key.length <= LONGEST_KEY && plain(key)) usable(name, key, saved.getString(key)) else null
                if (value == null) dropped++ else good[key] = value
            }
            good.toMap()
        }
        return Found(found, dropped)
    }

    /** The value of a setting, or null when it can't be one. */
    private fun usable(file: String, key: String, text: String): Any? {
        val rest = text.drop(1)
        val value: Any? = when (text.firstOrNull()) {
            'b' -> rest.toBooleanStrictOrNull()
            'i' -> rest.toIntOrNull()
            'l' -> rest.toLongOrNull()
            'f' -> rest.toFloatOrNull()?.takeIf { it.isFinite() }
            's' -> rest.takeIf { plain(it) && shallow(it) }
            else -> null
        }
        return when {
            key in LIMITS -> (value as? Int)?.let { limited(key, it) }
            file == "floating" -> (value as? Int)?.coerceIn(PLACES)
            key.startsWith("boost.") -> (value as? Float)?.coerceIn(0f, Booster.WARN_ABOVE_DB)
            // These names become part of a command for the user to run.
            key == "together" -> (value as? String)?.split(",")?.filter(APP::matches)?.joinToString(",")
            else -> value
        }
    }

    /** Android can't read a file of settings back that has any other character in it, and would lose all of them. */
    private fun plain(text: String) =
        text.none { (it < ' ' && it !in "\n\t\r") || it == '\uFFFE' || it == '\uFFFF' } && text.toByteArray().decodeToString() == text

    /** Reading thousands of brackets inside each other would crash the app at every start. */
    private fun shallow(text: String): Boolean {
        var depth = 0
        return text.none {
            if (it == '{' || it == '[') depth++
            if (it == '}' || it == ']') depth--
            depth > DEEPEST
        }
    }

    private fun check(content: String) =
        MessageDigest.getInstance("SHA-256").digest(content.toByteArray()).joinToString("") { "%02x".format(it) }

    /**
     * Replaces the settings of these [parts] and starts the app again, switched off. Everything else stays.
     * @throws IOException when the settings until now can't be kept as a copy. Nothing has been changed then.
     */
    @SuppressLint("ApplySharedPref") // Must be on the storage before the process ends.
    fun restore(screen: Activity, found: Found, parts: Set<Part>) {
        Copies.make(screen, Copies.Why.RESTORE)
        val c = Reset.stop(screen)
        for (name in (savedFiles(c) + found.files.keys).distinct() - Safety.FILE) c.saved(name).run {
            edit().apply {
                all.keys.filter { it !in LEFT_OUT && part(name, it) in parts }.forEach(::remove)
                if (Part.SOUND in parts) remove("loudAllowed") // Asked again, as the sound may be a new one.
                for ((key, value) in found.files[name].orEmpty()) if (part(name, key) in parts) when (value) {
                    is Boolean -> putBoolean(key, value)
                    is Int -> putInt(key, value)
                    is Long -> putLong(key, value)
                    is Float -> putFloat(key, value)
                    is String -> putString(key, value)
                }
            }.commit()
        }
        SafeStart.forget(c)
        BoosterWidget.refresh(c)
        Reset.restart(screen)
    }
}
