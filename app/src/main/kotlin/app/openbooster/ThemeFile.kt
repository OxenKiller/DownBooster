// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.IOException
import org.json.JSONException
import org.json.JSONObject

/** The user's colors, and how dials and spectrum are drawn, as a small file to keep or give away. */
class ThemeFile private constructor(
    private val background: Background, private val accent: Int, private val colors: Map<Part, Int>,
    private val knob: KnobStyle?, private val spectrum: SpectrumStyle?,
) {
    fun use(c: Context) {
        Theme.adopt(c, background, accent, colors)
        knob?.let { Looks.knob = it }
        spectrum?.let { Looks.spectrum = it }
    }

    companion object {
        private const val FORMAT = "downbooster-theme"
        private const val MAX = 64_000

        fun make(c: Context): String {
            val theme = Theme.chosen(c)
            val colors = JSONObject()
            for (part in Part.entries) Theme.exact(c, part)?.let { colors.put(part.name, ColorDialog.hex(it)) }
            return JSONObject().put("format", FORMAT).put("version", 1).put("background", theme.background(c).name)
                .put("accent", theme.accent(c)).put("colors", colors).put("knob", Looks.knob.name).put("spectrum", Looks.spectrum.name).toString(2)
        }

        fun write(c: Context, file: Uri, text: String) =
            (c.contentResolver.openOutputStream(file, "wt") ?: throw IOException("No stream")).use { it.write(text.toByteArray()) }

        /** @throws JSONException when it isn't a theme that can be read by eye. Nothing has been changed then. */
        fun read(c: Context, file: Uri): ThemeFile {
            val bytes = ByteArray(MAX + 1)
            var size = 0
            (c.contentResolver.openInputStream(file) ?: throw IOException("No stream")).use { input ->
                while (size < bytes.size) {
                    val count = input.read(bytes, size, bytes.size - size)
                    if (count < 0) break
                    size += count
                }
            }
            if (size > MAX) throw IOException("Too large")
            return try {
                parse(c, bytes.decodeToString(0, size))
            } catch (e: StackOverflowError) {
                throw JSONException("Nested too deeply")
            }
        }

        private fun parse(c: Context, text: String): ThemeFile {
            val json = JSONObject(text)
            if (json.optString("format") != FORMAT || json.optInt("version") != 1) throw JSONException("Not a theme")
            // Colors taken from the wallpaper don't exist on every phone.
            val background = Background.valueOf(json.getString("background")).takeIf { it.available } ?: Background.BLACK
            val accent = json.getInt("accent").takeIf { it in Accent.PLAIN until (Accent.HUES + 1) * Accent.SHADES } ?: throw JSONException("Unknown accent")
            val saved = json.optJSONObject("colors") ?: JSONObject()
            val colors = Part.entries.filter { saved.has(it.name) }.associateWith {
                ColorDialog.parse(saved.getString(it.name)) ?: throw JSONException("Not a color")
            }
            if (!Theme.canBeRead(c, background, accent, colors)) throw JSONException("Colors that hide something")
            return ThemeFile(
                background, accent, colors,
                KnobStyle.entries.find { it.name == json.optString("knob") }, SpectrumStyle.entries.find { it.name == json.optString("spectrum") },
            )
        }

        /** A theme in the colors of a picture. The picture is only looked at, not kept. */
        fun from(c: Context, picture: Uri): ThemeFile {
            val small = ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, picture)) { decoder, info, _ ->
                val factor = SIDE / maxOf(info.size.width, info.size.height).toFloat()
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                if (factor < 1) decoder.setTargetSize((info.size.width * factor).toInt().coerceAtLeast(1), (info.size.height * factor).toInt().coerceAtLeast(1))
            }
            val (main, bright) = colorsOf(small)
            small.recycle()
            val hsv = FloatArray(3)
            Color.colorToHSV(main, hsv)
            val back = Color.HSVToColor(floatArrayOf(hsv[0], hsv[1].coerceAtMost(0.7f), 0.08f))
            Color.colorToHSV(bright, hsv)
            hsv[2] = hsv[2].coerceAtLeast(0.6f)
            // Lighter until it stands out from a card, which is a little lighter than the page.
            while (Colors.contrast(Color.HSVToColor(hsv), back) < 5.5 && (hsv[2] < 1f || hsv[1] > 0f)) {
                if (hsv[2] < 1f) hsv[2] = (hsv[2] + 0.05f).coerceAtMost(1f) else hsv[1] = (hsv[1] - 0.05f).coerceAtLeast(0f)
            }
            val accent = Color.HSVToColor(hsv)
            return ThemeFile(Background.BLACK, Accent.of(0), mapOf(Part.BACK to back, Part.ACCENT to accent), null, null)
        }

        /** The color there is most of, and the one that catches the eye most. */
        private fun colorsOf(picture: Bitmap): Pair<Int, Int> {
            val pixels = IntArray(picture.width * picture.height)
            picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
            val hsv = FloatArray(3)
            val all = Array(HUES) { Sum() }
            val vivid = Array(HUES) { Sum() }
            for (pixel in pixels) {
                if (Color.alpha(pixel) < 128) continue
                Color.colorToHSV(pixel, hsv)
                val hue = (hsv[0] / 360 * HUES).toInt().coerceIn(0, HUES - 1)
                all[hue].add(pixel, 0.05f + hsv[1])
                val eye = hsv[1] * hsv[2]
                vivid[hue].add(pixel, eye * eye * eye)
            }
            return all.maxBy { it.weight }.color to vivid.maxBy { it.weight }.color
        }

        private class Sum {
            var weight = 0f
                private set
            private var red = 0f
            private var green = 0f
            private var blue = 0f

            fun add(color: Int, by: Float) {
                weight += by
                red += Color.red(color) * by
                green += Color.green(color) * by
                blue += Color.blue(color) * by
            }

            val color get() = if (weight <= 0f) Color.GRAY else Color.rgb((red / weight).toInt(), (green / weight).toInt(), (blue / weight).toInt())
        }

        /** The longest side of the picture to look at, and in how many hues to sort it. */
        private const val SIDE = 96
        private const val HUES = 18
    }
}
