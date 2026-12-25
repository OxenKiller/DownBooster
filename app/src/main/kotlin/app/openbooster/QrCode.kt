// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import kotlin.math.abs

/**
 * Turns text into a QR code (ISO/IEC 18004), as rows of dark and light squares. Only what a preset
 * needs: bytes, the lowest error correction, and at most [MOST_BYTES], so that a phone can still read it from a screen.
 */
object QrCode {
    private const val MAX_VERSION = 20
    const val MOST_BYTES = 858

    /** Error correction bytes for each block, and the number of blocks, for versions 1 to 20. */
    private val CHECKS = intArrayOf(7, 10, 15, 20, 26, 18, 20, 24, 30, 18, 20, 24, 26, 30, 22, 24, 28, 30, 28, 28)
    private val BLOCKS = intArrayOf(1, 1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 4, 6, 6, 6, 6, 7, 8)

    /** Null when [text] is too long. */
    fun of(text: String): Array<BooleanArray>? {
        val bytes = text.toByteArray()
        val version = (1..MAX_VERSION).find { 4 + lengthBits(it) + bytes.size * 8 <= dataBytes(it) * 8 } ?: return null
        val content = withChecks(content(bytes, version), version)
        // The rules want the one of eight patterns that scanners find easiest to read.
        return (0..7).map { Square(version, content, it) }.minBy { it.penalty() }.dark
    }

    private fun lengthBits(version: Int) = if (version < 10) 8 else 16

    /** Squares left for content once everything with a fixed place is drawn. */
    private fun contentBits(version: Int): Int {
        var bits = (16 * version + 128) * version + 64
        if (version >= 2) {
            val marks = version / 7 + 2
            bits -= (25 * marks - 10) * marks - 55
            if (version >= 7) bits -= 36
        }
        return bits
    }

    private fun dataBytes(version: Int) = contentBits(version) / 8 - CHECKS[version - 1] * BLOCKS[version - 1]

    private fun content(bytes: ByteArray, version: Int): IntArray {
        val out = IntArray(dataBytes(version))
        var at = 0
        fun put(value: Int, bits: Int) {
            for (i in bits - 1 downTo 0) {
                if (value shr i and 1 == 1) out[at / 8] = out[at / 8] or (0x80 shr at % 8)
                at++
            }
        }
        put(4, 4) // Bytes follow.
        put(bytes.size, lengthBits(version))
        for (b in bytes) put(b.toInt() and 0xFF, 8)
        // The end mark is four zeros, or fewer when there is no room, and then zeros up to a whole byte.
        val used = (minOf(at + 4, out.size * 8) + 7) / 8
        for (i in used until out.size) out[i] = if ((i - used) % 2 == 0) 0xEC else 0x11
        return out
    }

    private fun times(a: Int, b: Int): Int {
        var product = 0
        for (i in 7 downTo 0) {
            product = (product shl 1) xor ((product ushr 7) * 0x11D)
            if (b shr i and 1 == 1) product = product xor a
        }
        return product
    }

    /** Splits [data] into blocks, adds Reed-Solomon error correction to each, and mixes them. */
    private fun withChecks(data: IntArray, version: Int): IntArray {
        val count = BLOCKS[version - 1]
        val checks = CHECKS[version - 1]
        val total = contentBits(version) / 8
        val short = count - total % count // The later blocks hold one byte more.
        val shortSize = total / count - checks

        val divisor = IntArray(checks).also { it[checks - 1] = 1 }
        var root = 1
        repeat(checks) {
            for (i in divisor.indices) divisor[i] = times(divisor[i], root) xor (divisor.getOrNull(i + 1) ?: 0)
            root = times(root, 2)
        }
        var from = 0
        val blocks = List(count) { i ->
            val size = shortSize + if (i < short) 0 else 1
            data.copyOfRange(from, from + size).also { from += size }
        }
        val rests = blocks.map { block ->
            val rest = IntArray(checks)
            for (b in block) {
                val factor = b xor rest[0]
                rest.copyInto(rest, 0, 1)
                rest[checks - 1] = 0
                for (i in rest.indices) rest[i] = rest[i] xor times(divisor[i], factor)
            }
            rest
        }
        val mixed = ArrayList<Int>(total)
        for (i in 0..shortSize) for (block in blocks) block.getOrNull(i)?.let(mixed::add)
        for (i in 0 until checks) for (rest in rests) mixed += rest[i]
        return mixed.toIntArray()
    }

    private class Square(version: Int, content: IntArray, mask: Int) {
        val size = version * 4 + 17
        val dark = Array(size) { BooleanArray(size) }
        private val fixed = Array(size) { BooleanArray(size) }

        init {
            for (i in 0 until size) {
                fix(6, i, i % 2 == 0)
                fix(i, 6, i % 2 == 0)
            }
            for ((x, y) in listOf(3 to 3, size - 4 to 3, 3 to size - 4)) corner(x, y)
            if (version > 1) marks(version)
            if (version >= 7) {
                val bits = version shl 12 or remainder(version, 12, 0x1F25)
                for (i in 0..17) {
                    val dark = bits shr i and 1 == 1
                    fix(size - 11 + i % 3, i / 3, dark)
                    fix(i / 3, size - 11 + i % 3, dark)
                }
            }
            format(mask)
            fill(content, mask)
        }

        private fun fix(x: Int, y: Int, on: Boolean) {
            dark[y][x] = on
            fixed[y][x] = true
        }

        private fun corner(x: Int, y: Int) {
            for (dy in -4..4) for (dx in -4..4) {
                val ring = maxOf(abs(dx), abs(dy))
                if (x + dx in 0 until size && y + dy in 0 until size) fix(x + dx, y + dy, ring != 2 && ring != 4)
            }
        }

        private fun marks(version: Int) {
            val count = version / 7 + 2
            val step = (version * 8 + count * 3 + 5) / (count * 4 - 4) * 2
            val places = listOf(6) + List(count - 1) { size - 7 - it * step }.reversed()
            for (x in places) for (y in places) {
                if (x == 6 && y == 6 || x == 6 && y == size - 7 || x == size - 7 && y == 6) continue // A corner is there.
                for (dy in -2..2) for (dx in -2..2) fix(x + dx, y + dy, maxOf(abs(dx), abs(dy)) != 1)
            }
        }

        private fun remainder(value: Int, bits: Int, by: Int): Int {
            var rest = value
            repeat(bits) { rest = (rest shl 1) xor ((rest ushr bits - 1) * by) }
            return rest
        }

        private fun format(mask: Int) {
            val data = 1 shl 3 or mask // 1 stands for the lowest error correction.
            val bits = (data shl 10 or remainder(data, 10, 0x537)) xor 0x5412
            fun bit(i: Int) = bits shr i and 1 == 1
            for (i in 0..5) fix(8, i, bit(i))
            fix(8, 7, bit(6))
            fix(8, 8, bit(7))
            fix(7, 8, bit(8))
            for (i in 9..14) fix(14 - i, 8, bit(i))
            for (i in 0..7) fix(size - 1 - i, 8, bit(i))
            for (i in 8..14) fix(8, size - 15 + i, bit(i))
            fix(8, size - 8, true)
        }

        /** Two columns at a time from the right, up and down in turn. */
        private fun fill(content: IntArray, mask: Int) {
            var i = 0
            var right = size - 1
            var up = true
            while (right > 0) {
                if (right == 6) right--
                for (step in 0 until size) for (x in listOf(right, right - 1)) {
                    val y = if (up) size - 1 - step else step
                    if (fixed[y][x]) continue
                    val on = i < content.size * 8 && content[i / 8] shr (7 - i % 8) and 1 == 1
                    dark[y][x] = on != flips(mask, x, y)
                    i++
                }
                up = !up
                right -= 2
            }
        }

        private fun flips(mask: Int, x: Int, y: Int) = 0 == when (mask) {
            0 -> (x + y) % 2
            1 -> y % 2
            2 -> x % 3
            3 -> (x + y) % 3
            4 -> (x / 3 + y / 2) % 2
            5 -> x * y % 2 + x * y % 3
            6 -> (x * y % 2 + x * y % 3) % 2
            else -> ((x + y) % 2 + x * y % 3) % 2
        }

        fun penalty(): Int {
            var points = 0
            for (across in listOf(true, false)) for (line in 0 until size) {
                fun at(i: Int) = if (across) dark[line][i] else dark[i][line]
                var run = 0
                var recent = 0
                for (i in 0 until size) {
                    run = if (i > 0 && at(i) == at(i - 1)) run + 1 else 1
                    if (run == 5) points += 3 else if (run > 5) points++
                    recent = (recent shl 1 or if (at(i)) 1 else 0) and 0x7FF
                    if (i >= 10 && (recent == 0x5D0 || recent == 0x05D)) points += 40 // Looks like a corner.
                }
            }
            for (y in 1 until size) for (x in 1 until size) {
                val on = dark[y][x]
                if (dark[y - 1][x] == on && dark[y][x - 1] == on && dark[y - 1][x - 1] == on) points += 3
            }
            val percent = dark.sumOf { row -> row.count { it } } * 100 / (size * size)
            return points + abs(percent - 50) / 5 * 10
        }
    }
}
