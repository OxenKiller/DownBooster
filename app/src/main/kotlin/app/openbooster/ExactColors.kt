// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.content.res.loader.ResourcesLoader
import android.content.res.loader.ResourcesProvider
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.util.Log
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Gives the colors own_* of res/values/themes.xml any value while the app runs. Android has no simple
 * way for that, so this writes them as a small table of resources, which Android puts before ours.
 */
object ExactColors {
    private val ids = listOf(
        R.color.own_background, R.color.own_surface, R.color.own_track, R.color.own_line,
        R.color.own_text, R.color.own_text_dim, R.color.own_accent, R.color.own_on_accent,
    )
    private val loaders = mutableMapOf<Any, Pair<List<Int>, Any>>()

    /** [c] or a copy of it that has the [colors], in the order of [ids]. [place] keeps apart windows with other colors. */
    fun apply(c: Context, colors: List<Int>, place: Any): Context = try {
        if (Build.VERSION.SDK_INT >= 30) c.apply { resources.addLoaders(loader(colors, place)) } else Colored(c, oldResources(c, colors))
    } catch (e: ReflectiveOperationException) {
        c.also { Log.w("OpenBooster", "Exact colors refused", e) }
    } catch (e: IOException) {
        c.also { Log.w("OpenBooster", "Exact colors refused", e) }
    } catch (e: ErrnoException) {
        c.also { Log.w("OpenBooster", "Exact colors refused", e) }
    }

    @SuppressLint("NewApi") // Called on Android 11 and newer only.
    private fun loader(colors: List<Int>, place: Any): ResourcesLoader {
        val (old, kept) = loaders[place] ?: (emptyList<Int>() to ResourcesLoader())
        val loader = kept as ResourcesLoader
        if (old != colors) {
            val memory = Os.memfd_create("colors", 0)
            val provider = try {
                val bytes = table(colors)
                var done = 0
                while (done < bytes.size) done += Os.write(memory, bytes, done, bytes.size - done)
                ParcelFileDescriptor.dup(memory).use { ResourcesProvider.loadFromTable(it, null) }
            } finally {
                Os.close(memory)
            }
            loader.providers = listOf(provider)
            loaders[place] = colors to loader
        }
        return loader
    }

    /** Android 9 and 10 can only read tables from a package file, through calls that they leave open to apps. */
    @SuppressLint("DiscouragedPrivateApi", "PrivateApi", "SoonBlockedPrivateApi")
    private fun oldResources(c: Context, colors: List<Int>): Resources {
        val file = File(c.codeCacheDir, "colors-${colors.joinToString("") { "%08x".format(it) }.hashCode().toUInt()}.apk")
        if (!file.exists()) {
            c.codeCacheDir.listFiles { f -> f.name.startsWith("colors-") }?.forEach { it.delete() }
            val bytes = table(colors)
            val part = File(file.path + ".part")
            ZipOutputStream(part.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("resources.arsc").apply {
                    method = ZipEntry.STORED
                    size = bytes.size.toLong()
                    crc = CRC32().apply { update(bytes) }.value
                })
                zip.write(bytes)
                zip.closeEntry()
            }
            if (!part.renameTo(file)) throw IOException("Can't rename $part")
        }
        val assets = AssetManager::class.java.getDeclaredConstructor().newInstance()
        val add = AssetManager::class.java.getDeclaredMethod("addAssetPath", String::class.java)
        val app = c.applicationInfo
        for (path in listOf(app.sourceDir) + app.splitSourceDirs.orEmpty() + file.path) {
            if (add.invoke(assets, path) == 0) throw IOException("Can't add $path")
        }
        @Suppress("DEPRECATION")
        return Resources(assets, c.resources.displayMetrics, c.resources.configuration)
    }

    private class Colored(base: Context, private val own: Resources) : ContextWrapper(base) {
        private val look by lazy { own.newTheme() }
        override fun getResources() = own
        override fun getAssets(): AssetManager = own.assets
        override fun getTheme(): Resources.Theme = look
        override fun createConfigurationContext(change: Configuration) = this
    }

    /** The colors as a compiled resource table (the format of resources.arsc, all little-endian). */
    private fun table(colors: List<Int>): ByteArray {
        val type = ids[0] shr 16 and 0xFF
        val values = ids.zip(colors).associate { (id, color) -> (id and 0xFFFF) to color }
        val count = values.keys.max() + 1
        val types = strings(List(type) { if (it == type - 1) "color" else "none$it" })
        val keys = strings(values.keys.map { "own$it" })
        val specSize = 16 + 4 * count
        val headSize = 20 + CONFIG
        val typeSize = headSize + 4 * count + 16 * values.size
        val packSize = PACKAGE + types.size + keys.size + specSize + typeSize
        val empty = strings(emptyList())
        val total = 12 + empty.size + packSize
        return ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN).apply {
            chunk(0x0002, 12, total).putInt(1)
            put(empty)
            val pack = position()
            chunk(0x0200, PACKAGE, packSize).putInt(ids[0] ushr 24)
            "app.openbooster".forEach { putChar(it) }
            position(pack + 12 + 256)
            putInt(PACKAGE).putInt(0).putInt(PACKAGE + types.size).putInt(0).putInt(0)
            put(types).put(keys)
            chunk(0x0202, 16, specSize).putInt(type).putInt(count)
            repeat(count) { putInt(0) }
            chunk(0x0201, headSize, typeSize).putInt(type).putInt(count).putInt(headSize + 4 * count)
            val config = position()
            putInt(CONFIG)
            position(config + 24)
            putShort(28).putShort(0) // "For Android 9 and newer" beats our values, which are for all.
            position(config + CONFIG)
            var next = 0
            for (i in 0 until count) if (i in values) { putInt(next); next += 16 } else putInt(-1)
            var name = 0
            for (i in values.keys.sorted()) {
                putShort(8).putShort(0).putInt(name++)
                putShort(8).put(0).put(0x1c).putInt(values.getValue(i))
            }
        }.array()
    }

    private fun ByteBuffer.chunk(type: Int, head: Int, size: Int) = putShort(type.toShort()).putShort(head.toShort()).putInt(size)

    private fun strings(all: List<String>): ByteArray {
        val texts = all.map { it.toByteArray() }
        val start = 28 + 4 * all.size
        val size = (start + texts.sumOf { it.size + 3 } + 3) / 4 * 4
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply {
            chunk(0x0001, 28, size).putInt(all.size).putInt(0).putInt(0x100).putInt(if (all.isEmpty()) 0 else start).putInt(0)
            var at = 0
            for (t in texts) { putInt(at); at += t.size + 3 }
            for (t in texts) put(t.size.toByte()).put(t.size.toByte()).put(t).put(0)
        }.array()
    }

    private const val PACKAGE = 288
    private const val CONFIG = 64
}
