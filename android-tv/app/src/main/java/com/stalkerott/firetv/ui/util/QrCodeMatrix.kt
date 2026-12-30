package com.stalkerott.firetv.ui.util

/**
 * Pure-Kotlin, zero-dependency ISO/IEC 18004 QR Code encoder (Byte mode, ECC Level L, Versions 1..25).
 * Supports payloads up to 1,273 UTF-8 bytes so diagnostic GitHub issue URLs render cleanly on TV.
 */
data class QrCodeMatrix(
    val version: Int,
    val size: Int,
    val maskPattern: Int,
    private val modules: BooleanArray
) {
    fun get(row: Int, col: Int): Boolean {
        if (row !in 0 until size || col !in 0 until size) return false
        return modules[row * size + col]
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is QrCodeMatrix) return false
        return version == other.version &&
            size == other.size &&
            maskPattern == other.maskPattern &&
            modules.contentEquals(other.modules)
    }

    override fun hashCode(): Int {
        var result = version
        result = 31 * result + size
        result = 31 * result + maskPattern
        result = 31 * result + modules.contentHashCode()
        return result
    }

    companion object {
        const val MAX_VERSION = 25
        const val MAX_BYTE_CAPACITY = 1273

        private const val ECC_L_FORMAT_BITS = 0b01
        private const val FORMAT_MASK = 0x5412
        private const val FORMAT_GEN = 0x537
        private const val VERSION_GEN = 0x1F25
        private const val GF_PRIM = 0x11D

        private data class VersionSpec(
            val version: Int,
            val ecPerBlock: Int,
            val g1Blocks: Int,
            val g1Data: Int,
            val g2Blocks: Int,
            val g2Data: Int,
            val alignCenters: IntArray
        ) {
            val totalDataCodewords: Int get() = g1Blocks * g1Data + g2Blocks * g2Data
            val totalBlocks: Int get() = g1Blocks + g2Blocks
            val charCountBits: Int get() = if (version <= 9) 8 else 16
            val maxBytePayload: Int get() = (totalDataCodewords * 8 - (4 + charCountBits)) / 8
        }

        private val SPECS = arrayOf(
            VersionSpec(1, 7, 1, 19, 0, 0, intArrayOf()),
            VersionSpec(2, 10, 1, 34, 0, 0, intArrayOf(6, 18)),
            VersionSpec(3, 15, 1, 55, 0, 0, intArrayOf(6, 22)),
            VersionSpec(4, 20, 1, 80, 0, 0, intArrayOf(6, 26)),
            VersionSpec(5, 26, 1, 108, 0, 0, intArrayOf(6, 30)),
            VersionSpec(6, 18, 2, 68, 0, 0, intArrayOf(6, 34)),
            VersionSpec(7, 20, 2, 78, 0, 0, intArrayOf(6, 22, 38)),
            VersionSpec(8, 24, 2, 97, 0, 0, intArrayOf(6, 24, 42)),
            VersionSpec(9, 30, 2, 116, 0, 0, intArrayOf(6, 26, 46)),
            VersionSpec(10, 18, 2, 68, 2, 69, intArrayOf(6, 28, 50)),
            VersionSpec(11, 20, 4, 81, 0, 0, intArrayOf(6, 30, 54)),
            VersionSpec(12, 24, 2, 92, 2, 93, intArrayOf(6, 32, 58)),
            VersionSpec(13, 26, 4, 107, 0, 0, intArrayOf(6, 34, 62)),
            VersionSpec(14, 30, 3, 115, 1, 116, intArrayOf(6, 26, 46, 66)),
            VersionSpec(15, 22, 5, 87, 1, 88, intArrayOf(6, 26, 48, 70)),
            VersionSpec(16, 24, 5, 98, 1, 99, intArrayOf(6, 26, 50, 74)),
            VersionSpec(17, 28, 1, 107, 5, 108, intArrayOf(6, 30, 54, 78)),
            VersionSpec(18, 30, 5, 120, 1, 121, intArrayOf(6, 30, 56, 82)),
            VersionSpec(19, 28, 3, 113, 4, 114, intArrayOf(6, 30, 58, 86)),
            VersionSpec(20, 28, 3, 107, 5, 108, intArrayOf(6, 34, 62, 90)),
            VersionSpec(21, 28, 4, 116, 4, 117, intArrayOf(6, 28, 50, 72, 94)),
            VersionSpec(22, 28, 2, 111, 7, 112, intArrayOf(6, 26, 50, 74, 98)),
            VersionSpec(23, 30, 4, 121, 5, 122, intArrayOf(6, 30, 54, 78, 102)),
            VersionSpec(24, 30, 6, 117, 4, 118, intArrayOf(6, 28, 54, 80, 106)),
            VersionSpec(25, 26, 8, 106, 4, 107, intArrayOf(6, 32, 58, 84, 110))
        )

        fun encode(text: String): QrCodeMatrix {
            val payload = text.toByteArray(Charsets.UTF_8)
            require(payload.isNotEmpty()) { "QR payload must not be empty" }
            val spec = SPECS.firstOrNull { payload.size <= it.maxBytePayload }
                ?: throw IllegalArgumentException(
                    "Payload too large for QR Version 1..$MAX_VERSION ECC-L: ${payload.size} bytes (max $MAX_BYTE_CAPACITY)"
                )

            val size = 4 * spec.version + 17
            val dataCodewords = encodeByteModeCodewords(payload, spec)
            val interleaved = addEccAndInterleave(dataCodewords, spec)

            val baseModules = BooleanArray(size * size)
            val isFunction = BooleanArray(size * size)

            drawFunctionPatterns(baseModules, isFunction, spec, size)
            drawCodewords(baseModules, isFunction, size, interleaved)

            var bestMask = 0
            var bestPenalty = Int.MAX_VALUE
            var bestModules = BooleanArray(size * size)

            for (mask in 0..7) {
                val candidate = baseModules.copyOf()
                applyMask(candidate, isFunction, size, mask)
                drawFormatBits(candidate, isFunction, size, mask)
                val penalty = computePenalty(candidate, size)
                if (penalty < bestPenalty) {
                    bestPenalty = penalty
                    bestMask = mask
                    bestModules = candidate
                }
            }

            return QrCodeMatrix(
                version = spec.version,
                size = size,
                maskPattern = bestMask,
                modules = bestModules
            )
        }

        private fun encodeByteModeCodewords(payload: ByteArray, spec: VersionSpec): ByteArray {
            val capacityBits = spec.totalDataCodewords * 8
            val bits = BooleanArray(capacityBits)
            var bitIdx = 0

            fun appendBits(value: Int, count: Int) {
                for (i in (count - 1) downTo 0) {
                    bits[bitIdx++] = ((value ushr i) and 1) == 1
                }
            }

            // Byte mode indicator (0100)
            appendBits(0b0100, 4)
            // Character count indicator (8 bits for V1..9, 16 bits for V10..25)
            appendBits(payload.size, spec.charCountBits)
            // Raw UTF-8 payload bytes
            for (b in payload) {
                appendBits(b.toInt() and 0xFF, 8)
            }
            // Terminator (up to 4 zero bits)
            val terminatorBits = minOf(4, capacityBits - bitIdx)
            bitIdx += terminatorBits
            // Pad to byte boundary
            while (bitIdx % 8 != 0) {
                bitIdx++
            }

            val out = ByteArray(spec.totalDataCodewords)
            val byteCount = bitIdx / 8
            for (i in 0 until byteCount) {
                var v = 0
                for (b in 0 until 8) {
                    v = (v shl 1) or if (bits[i * 8 + b]) 1 else 0
                }
                out[i] = v.toByte()
            }

            var padIdx = 0
            for (i in byteCount until spec.totalDataCodewords) {
                out[i] = if (padIdx % 2 == 0) 0xEC.toByte() else 0x11.toByte()
                padIdx++
            }
            return out
        }

        private fun addEccAndInterleave(data: ByteArray, spec: VersionSpec): ByteArray {
            val generator = reedSolomonGenerator(spec.ecPerBlock)
            val dataBlocks = ArrayList<ByteArray>(spec.totalBlocks)
            val ecBlocks = ArrayList<ByteArray>(spec.totalBlocks)

            var offset = 0
            for (i in 0 until spec.g1Blocks) {
                val block = data.copyOfRange(offset, offset + spec.g1Data)
                offset += spec.g1Data
                dataBlocks.add(block)
                ecBlocks.add(reedSolomonRemainder(block, generator))
            }
            for (i in 0 until spec.g2Blocks) {
                val block = data.copyOfRange(offset, offset + spec.g2Data)
                offset += spec.g2Data
                dataBlocks.add(block)
                ecBlocks.add(reedSolomonRemainder(block, generator))
            }

            val totalBytes = spec.totalDataCodewords + spec.totalBlocks * spec.ecPerBlock
            val result = ByteArray(totalBytes)
            var outIdx = 0

            val maxDataLen = maxOf(spec.g1Data, spec.g2Data)
            for (i in 0 until maxDataLen) {
                for (block in dataBlocks) {
                    if (i < block.size) {
                        result[outIdx++] = block[i]
                    }
                }
            }
            for (i in 0 until spec.ecPerBlock) {
                for (ec in ecBlocks) {
                    result[outIdx++] = ec[i]
                }
            }
            return result
        }

        private fun gfMultiply(x: Int, y: Int): Int {
            var a = x and 0xFF
            var b = y and 0xFF
            var result = 0
            repeat(8) {
                if ((b and 1) != 0) result = result xor a
                val carry = (a and 0x80) != 0
                a = (a shl 1) and 0xFF
                if (carry) a = a xor (GF_PRIM and 0xFF)
                b = b ushr 1
            }
            return result
        }

        private fun reedSolomonGenerator(degree: Int): IntArray {
            val coeffs = IntArray(degree)
            coeffs[degree - 1] = 1
            var root = 1
            for (i in 0 until degree) {
                for (j in 0 until degree) {
                    coeffs[j] = gfMultiply(coeffs[j], root)
                    if (j + 1 < degree) {
                        coeffs[j] = coeffs[j] xor coeffs[j + 1]
                    }
                }
                root = gfMultiply(root, 0x02)
            }
            return coeffs
        }

        private fun reedSolomonRemainder(data: ByteArray, generator: IntArray): ByteArray {
            val result = IntArray(generator.size)
            for (b in data) {
                val factor = (b.toInt() and 0xFF) xor result[0]
                System.arraycopy(result, 1, result, 0, result.size - 1)
                result[result.size - 1] = 0
                for (j in generator.indices) {
                    result[j] = result[j] xor gfMultiply(generator[j], factor)
                }
            }
            return ByteArray(result.size) { result[it].toByte() }
        }

        private fun setFunctionModule(
            modules: BooleanArray,
            isFunction: BooleanArray,
            size: Int,
            row: Int,
            col: Int,
            dark: Boolean
        ) {
            val idx = row * size + col
            modules[idx] = dark
            isFunction[idx] = true
        }

        private fun drawFunctionPatterns(
            modules: BooleanArray,
            isFunction: BooleanArray,
            spec: VersionSpec,
            size: Int
        ) {
            // Timing patterns
            for (i in 0 until size) {
                setFunctionModule(modules, isFunction, size, 6, i, i % 2 == 0)
                setFunctionModule(modules, isFunction, size, i, 6, i % 2 == 0)
            }

            // Three finder patterns + 1-module white separators
            drawFinderPattern(modules, isFunction, size, 3, 3)
            drawFinderPattern(modules, isFunction, size, 3, size - 4)
            drawFinderPattern(modules, isFunction, size, size - 4, 3)

            // Alignment patterns (skip corners overlapping the 3 finder patterns)
            val centers = spec.alignCenters
            if (centers.isNotEmpty()) {
                val last = centers.last()
                for (r in centers) {
                    for (c in centers) {
                        val overlapsFinder =
                            (r == 6 && c == 6) ||
                                (r == 6 && c == last) ||
                                (r == last && c == 6)
                        if (!overlapsFinder) {
                            drawAlignmentPattern(modules, isFunction, size, r, c)
                        }
                    }
                }
            }

            // Reserve format info + always-dark module before codeword placement
            drawFormatBits(modules, isFunction, size, 0)

            // Version info (Versions 7+)
            if (spec.version >= 7) {
                drawVersionBits(modules, isFunction, size, spec.version)
            }
        }

        private fun drawFinderPattern(
            modules: BooleanArray,
            isFunction: BooleanArray,
            size: Int,
            centerRow: Int,
            centerCol: Int
        ) {
            for (dr in -4..4) {
                for (dc in -4..4) {
                    val r = centerRow + dr
                    val c = centerCol + dc
                    if (r in 0 until size && c in 0 until size) {
                        val dist = maxOf(kotlin.math.abs(dr), kotlin.math.abs(dc))
                        val dark = dist != 2 && dist != 4
                        setFunctionModule(modules, isFunction, size, r, c, dark)
                    }
                }
            }
        }

        private fun drawAlignmentPattern(
            modules: BooleanArray,
            isFunction: BooleanArray,
            size: Int,
            centerRow: Int,
            centerCol: Int
        ) {
            for (dr in -2..2) {
                for (dc in -2..2) {
                    val dist = maxOf(kotlin.math.abs(dr), kotlin.math.abs(dc))
                    setFunctionModule(
                        modules,
                        isFunction,
                        size,
                        centerRow + dr,
                        centerCol + dc,
                        dist != 1
                    )
                }
            }
        }

        private fun computeFormatBits(mask: Int): Int {
            val data = (ECC_L_FORMAT_BITS shl 3) or (mask and 0x7)
            var rem = data
            repeat(10) {
                rem = (rem shl 1) xor ((rem ushr 9) * FORMAT_GEN)
            }
            return ((data shl 10) or rem) xor FORMAT_MASK
        }

        private fun drawFormatBits(
            modules: BooleanArray,
            isFunction: BooleanArray,
            size: Int,
            mask: Int
        ) {
            val bits = computeFormatBits(mask)

            // First copy around top-left finder
            for (i in 0..5) {
                setFunctionModule(modules, isFunction, size, i, 8, ((bits ushr i) and 1) == 1)
            }
            setFunctionModule(modules, isFunction, size, 7, 8, ((bits ushr 6) and 1) == 1)
            setFunctionModule(modules, isFunction, size, 8, 8, ((bits ushr 7) and 1) == 1)
            setFunctionModule(modules, isFunction, size, 8, 7, ((bits ushr 8) and 1) == 1)
            for (i in 9..14) {
                setFunctionModule(modules, isFunction, size, 8, 14 - i, ((bits ushr i) and 1) == 1)
            }

            // Second copy near top-right & bottom-left finders + always-dark module
            for (i in 0..7) {
                setFunctionModule(modules, isFunction, size, 8, size - 1 - i, ((bits ushr i) and 1) == 1)
            }
            for (i in 8..14) {
                setFunctionModule(modules, isFunction, size, size - 15 + i, 8, ((bits ushr i) and 1) == 1)
            }
            setFunctionModule(modules, isFunction, size, size - 8, 8, true)
        }

        private fun drawVersionBits(
            modules: BooleanArray,
            isFunction: BooleanArray,
            size: Int,
            version: Int
        ) {
            var rem = version
            repeat(12) {
                rem = (rem shl 1) xor ((rem ushr 11) * VERSION_GEN)
            }
            val bits = (version shl 12) or rem
            for (i in 0 until 18) {
                val bit = ((bits ushr i) and 1) == 1
                val a = size - 11 + (i % 3)
                val b = i / 3
                setFunctionModule(modules, isFunction, size, b, a, bit)
                setFunctionModule(modules, isFunction, size, a, b, bit)
            }
        }

        private fun drawCodewords(
            modules: BooleanArray,
            isFunction: BooleanArray,
            size: Int,
            data: ByteArray
        ) {
            var bitIdx = 0
            val totalBits = data.size * 8
            var upward = true
            var rightCol = size - 1

            while (rightCol >= 1) {
                if (rightCol == 6) rightCol = 5
                for (step in 0 until size) {
                    val row = if (upward) size - 1 - step else step
                    for (j in 0..1) {
                        val col = rightCol - j
                        val idx = row * size + col
                        if (!isFunction[idx]) {
                            val dark = if (bitIdx < totalBits) {
                                (((data[bitIdx ushr 3].toInt() and 0xFF) ushr (7 - (bitIdx and 7))) and 1) == 1
                            } else {
                                false
                            }
                            modules[idx] = dark
                            bitIdx++
                        }
                    }
                }
                upward = !upward
                rightCol -= 2
            }
        }

        private fun applyMask(
            modules: BooleanArray,
            isFunction: BooleanArray,
            size: Int,
            mask: Int
        ) {
            for (r in 0 until size) {
                for (c in 0 until size) {
                    val idx = r * size + c
                    if (isFunction[idx]) continue
                    val invert = when (mask) {
                        0 -> (r + c) % 2 == 0
                        1 -> r % 2 == 0
                        2 -> c % 3 == 0
                        3 -> (r + c) % 3 == 0
                        4 -> ((r / 2) + (c / 3)) % 2 == 0
                        5 -> (r * c) % 2 + (r * c) % 3 == 0
                        6 -> ((r * c) % 2 + (r * c) % 3) % 2 == 0
                        7 -> ((r + c) % 2 + (r * c) % 3) % 2 == 0
                        else -> false
                    }
                    if (invert) {
                        modules[idx] = !modules[idx]
                    }
                }
            }
        }

        private fun computePenalty(modules: BooleanArray, size: Int): Int {
            var penalty = 0

            // Rule 1: adjacent modules in row/col of same color (run >= 5)
            for (r in 0 until size) {
                var runColor = modules[r * size]
                var runLen = 1
                for (c in 1 until size) {
                    val color = modules[r * size + c]
                    if (color == runColor) {
                        runLen++
                    } else {
                        if (runLen >= 5) penalty += 3 + (runLen - 5)
                        runColor = color
                        runLen = 1
                    }
                }
                if (runLen >= 5) penalty += 3 + (runLen - 5)
            }
            for (c in 0 until size) {
                var runColor = modules[c]
                var runLen = 1
                for (r in 1 until size) {
                    val color = modules[r * size + c]
                    if (color == runColor) {
                        runLen++
                    } else {
                        if (runLen >= 5) penalty += 3 + (runLen - 5)
                        runColor = color
                        runLen = 1
                    }
                }
                if (runLen >= 5) penalty += 3 + (runLen - 5)
            }

            // Rule 2: 2x2 blocks of same color
            for (r in 0 until size - 1) {
                for (c in 0 until size - 1) {
                    val m = modules[r * size + c]
                    if (m == modules[r * size + c + 1] &&
                        m == modules[(r + 1) * size + c] &&
                        m == modules[(r + 1) * size + c + 1]
                    ) {
                        penalty += 3
                    }
                }
            }

            // Rule 3: finder-like 1:1:3:1:1 patterns with 4 light modules on either side
            for (r in 0 until size) {
                val base = r * size
                for (c in 0..size - 11) {
                    if (matchesFinderLikeHorizontal(modules, base + c)) {
                        penalty += 40
                    }
                }
            }
            for (c in 0 until size) {
                for (r in 0..size - 11) {
                    if (matchesFinderLikeVertical(modules, size, r, c)) {
                        penalty += 40
                    }
                }
            }

            // Rule 4: dark/light balance
            var darkCount = 0
            for (m in modules) {
                if (m) darkCount++
            }
            val total = size * size
            val k = kotlin.math.abs(darkCount * 20 - total * 10) / total
            penalty += k * 10

            return penalty
        }

        private fun matchesFinderLikeHorizontal(m: BooleanArray, i: Int): Boolean {
            // 10111010000 or 00001011101
            val pat1 = m[i] && !m[i + 1] && m[i + 2] && m[i + 3] && m[i + 4] && !m[i + 5] && m[i + 6] &&
                !m[i + 7] && !m[i + 8] && !m[i + 9] && !m[i + 10]
            if (pat1) return true
            return !m[i] && !m[i + 1] && !m[i + 2] && !m[i + 3] && m[i + 4] && !m[i + 5] && m[i + 6] &&
                m[i + 7] && m[i + 8] && !m[i + 9] && m[i + 10]
        }

        private fun matchesFinderLikeVertical(m: BooleanArray, size: Int, r: Int, c: Int): Boolean {
            val m0 = m[r * size + c]
            val m1 = m[(r + 1) * size + c]
            val m2 = m[(r + 2) * size + c]
            val m3 = m[(r + 3) * size + c]
            val m4 = m[(r + 4) * size + c]
            val m5 = m[(r + 5) * size + c]
            val m6 = m[(r + 6) * size + c]
            val m7 = m[(r + 7) * size + c]
            val m8 = m[(r + 8) * size + c]
            val m9 = m[(r + 9) * size + c]
            val m10 = m[(r + 10) * size + c]
            val pat1 = m0 && !m1 && m2 && m3 && m4 && !m5 && m6 && !m7 && !m8 && !m9 && !m10
            if (pat1) return true
            return !m0 && !m1 && !m2 && !m3 && m4 && !m5 && m6 && m7 && m8 && !m9 && m10
        }
    }
}
